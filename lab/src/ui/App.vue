<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { t } from '../i18n'
import AnnotationPanel from './AnnotationPanel.vue'
import GtPanel from './GtPanel.vue'
import SegmentPanel from './SegmentPanel.vue'
import Charts from './Charts.vue'
import ResultsPanel from './ResultsPanel.vue'
import SettingsPanel from './SettingsPanel.vue'
import DronePanel from './DronePanel.vue'
import VideoStage from './VideoStage.vue'
import { download } from './format'
import {
  addAnnotation,
  buildExport,
  currentTime,
  hasAnalysis,
  importDocument,
  importErrorMessage,
  loadVideoFile,
  notices,
  restoredNotice,
  removeAnnotationsAt,
  seekRefEvent,
  stepFrames,
  togglePlay,
  undoAnnotation,
  analysing,
  gtActive,
  gtDeleteFrame,
  gtDraft,
  gtSaveFrame,
  gtSkip,
  gtUndo,
  gtUnsure,
  gtZoom,
  videoUrl,
  docVideo,
} from './store'

const dragging = ref(false)
const message = ref('')
const messageIsError = ref(false)
const videoInput = ref<HTMLInputElement | null>(null)
const jsonInput = ref<HTMLInputElement | null>(null)

function say(text: string, error = false) {
  message.value = text
  messageIsError.value = error
}

async function handleFile(file: File) {
  const isJson = file.name.toLowerCase().endsWith('.json') || file.type === 'application/json'
  if (isJson) {
    try {
      importDocument(await file.text(), file.name)
      say(t.io.imported(file.name))
    } catch (e) {
      say(importErrorMessage(e), true)
    }
  } else if (file.type.startsWith('video/') || /\.(mp4|m4v|mov|webm|mkv)$/i.test(file.name)) {
    loadVideoFile(file)
    say('')
  } else {
    say(t.drop.unsupported, true)
  }
}

function onPick(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  if (f) void handleFile(f)
  input.value = ''
}

function onDrop(e: DragEvent) {
  dragging.value = false
  const f = e.dataTransfer?.files?.[0]
  if (f) void handleFile(f)
}

function doExport() {
  const out = buildExport()
  if (!out) return say(t.io.needAnalysis, true)
  download(out.name, out.text)
  say(t.io.exported(out.name))
}

function onKey(e: KeyboardEvent) {
  const el = e.target as HTMLElement | null
  const tag = el?.tagName
  if (tag === 'SELECT' || tag === 'TEXTAREA') return
  if (tag === 'INPUT' && (el as HTMLInputElement).type !== 'range') return
  if (e.metaKey || e.altKey) return
  const key = e.key
  // Tijdens de analyse krijgt de zichtbare video geen frames gedecodeerd (decoder is bezet): afspelen/stappen uit.
  if (analysing.value && (key === 'ArrowLeft' || key === 'ArrowRight' || key === ' ')) {
    e.preventDefault()
    return
  }
  if (gtActive.value) {
    if (key === 'Enter') return gtSaveFrame()
    if (key === 'u' || key === 'U') return void (gtUnsure.value = !gtUnsure.value)
    if (key === 'n' || key === 'N') return gtSkip()
    if (key === '+' || key === '=') return void (gtZoom.value = Math.min(6, gtZoom.value * 1.25))
    if (key === '-') return void (gtZoom.value = Math.max(1, gtZoom.value / 1.25))
    if ((key === 'Backspace' || (e.ctrlKey && key.toLowerCase() === 'z')) && gtDraft.value.length > 0) {
      e.preventDefault()
      return gtUndo()
    }
    if (key === 'Delete' && e.shiftKey) return gtDeleteFrame()
  }
  if (e.ctrlKey && key.toLowerCase() === 'z') {
    e.preventDefault()
    return undoAnnotation()
  }
  if (e.ctrlKey) return
  switch (key) {
    case 'ArrowLeft':
      e.preventDefault()
      return stepFrames(e.shiftKey ? -10 : -1)
    case 'ArrowRight':
      e.preventDefault()
      return stepFrames(e.shiftKey ? 10 : 1)
    case ' ':
      if (tag === 'BUTTON') return
      e.preventDefault()
      return togglePlay()
    case ',':
      e.preventDefault()
      return seekRefEvent(-1)
    case '.':
      e.preventDefault()
      return seekRefEvent(1)
    case 'c':
    case 'C':
      return addAnnotation('catch', currentTime.value)
    case 'f':
    case 'F':
      return addAnnotation('finish', currentTime.value)
    case 'Delete':
    case 'Backspace':
      e.preventDefault()
      return removeAnnotationsAt(currentTime.value)
  }
}

onMounted(() => window.addEventListener('keydown', onKey))
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <div
    class="app"
    :class="{ dragging }"
    @dragover.prevent="dragging = true"
    @dragleave.self="dragging = false"
    @drop.prevent="onDrop"
  >
    <header>
      <div>
        <h1>{{ t.appTitle }}</h1>
        <p class="muted">{{ t.appSubtitle }}</p>
      </div>
      <div class="io">
        <button type="button" @click="videoInput?.click()" data-testid="choose-video">{{ t.drop.chooseVideo }}</button>
        <button type="button" @click="jsonInput?.click()" data-testid="choose-json">{{ t.io.import }}</button>
        <button type="button" :disabled="!hasAnalysis" @click="doExport" data-testid="export">{{ t.io.export }}</button>
        <input ref="videoInput" type="file" accept="video/*" hidden data-testid="video-input" @change="onPick" />
        <input ref="jsonInput" type="file" accept="application/json,.json" hidden data-testid="json-input" @change="onPick" />
      </div>
    </header>

    <p v-if="message" :class="['msg', { err: messageIsError }]" role="status" data-testid="message">{{ message }}</p>
    <p v-if="restoredNotice" class="msg" role="status" data-testid="restored-notice">{{ restoredNotice }}</p>
    <p v-for="(n, i) in notices" :key="i" class="warn" role="status">{{ n }}</p>

    <div v-if="!videoUrl && !docVideo" class="dropzone" data-testid="dropzone">
      <strong>{{ t.drop.title }}</strong>
      <span class="muted">{{ t.drop.hint }}</span>
    </div>

    <main v-else class="layout">
      <div class="left">
        <VideoStage />
        <GtPanel />
        <Charts />
        <SegmentPanel />
      </div>
      <aside class="right">
        <SettingsPanel />
        <ResultsPanel />
        <DronePanel />
        <AnnotationPanel />
        <section class="panel">
          <h2>{{ t.shortcuts.title }}</h2>
          <dl class="keys">
            <template v-for="[k, d] in t.shortcuts.items" :key="k">
              <dt><kbd>{{ k }}</kbd></dt>
              <dd>{{ d }}</dd>
            </template>
          </dl>
        </section>
      </aside>
    </main>
    <footer class="muted">{{ t.privacy }}</footer>
  </div>
</template>

<style scoped>
.app { max-width: 1500px; margin: 0 auto; padding: 16px; }
.app.dragging { outline: 3px dashed var(--accent); outline-offset: -8px; }
header { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; margin-bottom: 12px; }
.io { display: flex; gap: 8px; flex-wrap: wrap; }
.dropzone { display: flex; flex-direction: column; align-items: center; gap: 6px; padding: 64px 16px; border: 2px dashed var(--border); border-radius: 12px; text-align: center; }
.layout { display: grid; grid-template-columns: minmax(0, 1fr) 380px; gap: 16px; align-items: start; }
.left { min-width: 0; display: flex; flex-direction: column; gap: 12px; }
.msg { padding: 6px 10px; border-radius: 6px; background: var(--surface); border: 1px solid var(--border); }
.msg.err { color: var(--error); border-color: var(--error); }
.warn { padding: 6px 10px; border-radius: 6px; background: var(--warn-bg); color: var(--warn-text); }
.keys { display: grid; grid-template-columns: auto 1fr; gap: 4px 12px; margin: 0; }
.keys dd { margin: 0; }
kbd { background: var(--bg); border: 1px solid var(--border); border-bottom-width: 2px; border-radius: 4px; padding: 0 6px; font-size: 0.85rem; }
footer { margin-top: 16px; font-size: 0.85rem; }
@media (max-width: 1000px) { .layout { grid-template-columns: minmax(0, 1fr); } }
</style>
