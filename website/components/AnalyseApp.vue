<script setup lang="ts">
// De interactieve analyse (alleen in de browser, zie <ClientOnly> in pages/analyse.vue).
// Stappen: bestand kiezen -> beeld kiezen en op de roeier tikken -> bereik -> analyse met voortgang en annuleren -> resultaten.
// De video wordt nooit verstuurd: een object-URL leest het lokale bestand, het model en de WASM komen van deze site zelf.
import { computed, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import type { RunResult } from '~/lib/analyse/engine'
import { ANALYSIS_FPS, LONG_VIDEO_SEC, fmt, fmtDuration, fmtTime, initialRoiAt } from '~/lib/analyse/frames'

const t = useStrings().analyse

type Phase = 'checking' | 'unsupported' | 'idle' | 'picking' | 'running' | 'done'
const phase = ref<Phase>('checking')
const unsupported = ref<string[]>([])
type Engine = typeof import('~/lib/analyse/engine')
const engine = shallowRef<Engine | null>(null)

// ---- bestand en metadata ----
const fileName = ref('')
const videoUrl = ref('')
const meta = ref({ w: 0, h: 0, duration: 0 })
const message = ref('')
const messageError = ref(false)
const dragging = ref(false)
const input = ref<HTMLInputElement | null>(null)

// ---- keuzes ----
const startSec = ref(0)
const tap = ref<{ x: number; y: number } | null>(null)
const footTap = ref<{ x: number; y: number } | null>(null)
const pickingFoot = ref(false)
const range = ref<'whole' | '30' | '60'>('whole')
const cpuOnly = ref(false)

// ---- voortgang en resultaat ----
const sub = ref<'loadingModel' | 'running' | 'computing'>('loadingModel')
// Bevestiging voor het zware model (31 MB): er wordt niets gedownload voordat de bezoeker hier op "Analyse starten" klikt.
const confirming = ref(false)
const modelFrac = ref(0)
const progress = ref({ done: 0, total: 0 })
const eta = ref('')
const error = ref('')
const result = ref<RunResult | null>(null)
let abort: AbortController | null = null
let t0 = 0

const endSec = computed(() => {
  const d = meta.value.duration
  if (range.value === 'whole') return d
  return Math.min(d, startSec.value + Number(range.value))
})
const frameCount = computed(() => Math.max(0, Math.floor((endSec.value - startSec.value) * ANALYSIS_FPS)))
const isLong = computed(() => endSec.value - startSec.value > LONG_VIDEO_SEC)
const roi = computed(() => (tap.value && meta.value.w ? initialRoiAt(tap.value.x, tap.value.y, meta.value.w, meta.value.h) : null))
// Richtwaarde voor de verwachte tijd vooraf: gemeten 2,7 beelden/s voor 1080p op alleen de CPU in een container (een snellere computer of de GPU haalt meer); de echte snelheid volgt tijdens de analyse.
// Schatting in beelden per seconde op een gewone computer. Was 4 met het full-model; het heavy-model (sinds 0.7.2) is in de pose-stap ca. 2,6x trager, dus 2.
const ASSUMED_FPS = 2

function checkSupport(): string[] {
  const out: string[] = []
  if (typeof WebAssembly !== 'object') out.push(t.unsupported.wasm)
  try {
    const c = document.createElement('canvas')
    if (!c.getContext('webgl2') && !c.getContext('webgl')) out.push(t.unsupported.webgl)
  } catch {
    out.push(t.unsupported.webgl)
  }
  if (typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') out.push(t.unsupported.video)
  return out
}

onMounted(async () => {
  unsupported.value = checkSupport()
  if (unsupported.value.length) {
    phase.value = 'unsupported'
    return
  }
  phase.value = 'idle'
  try {
    engine.value = await import('~/lib/analyse/engine')
  } catch (e) {
    unsupported.value = [t.error(e instanceof Error ? e.message : String(e))]
    phase.value = 'unsupported'
  }
})
onBeforeUnmount(() => {
  abort?.abort()
  if (videoUrl.value) URL.revokeObjectURL(videoUrl.value)
})

function say(text: string, isError = false) {
  message.value = text
  messageError.value = isError
}

function loadFile(file: File) {
  if (!(file.type.startsWith('video/') || /\.(mp4|m4v|mov|webm|mkv)$/i.test(file.name))) return say(t.notVideo, true)
  if (videoUrl.value) URL.revokeObjectURL(videoUrl.value)
  say('')
  fileName.value = file.name
  videoUrl.value = URL.createObjectURL(file)
  meta.value = { w: 0, h: 0, duration: 0 }
  tap.value = null
  footTap.value = null
  pickingFoot.value = false
  startSec.value = 0
  result.value = null
  error.value = ''
  phase.value = 'picking'
}
function onPick(e: Event) {
  const el = e.target as HTMLInputElement
  const file = el.files?.[0]
  if (file) loadFile(file)
  el.value = ''
}
function onDrop(e: DragEvent) {
  dragging.value = false
  const file = e.dataTransfer?.files?.[0]
  if (file) loadFile(file)
}
function onMeta(w: number, h: number, d: number) {
  meta.value = { w, h, duration: d }
  range.value = d > LONG_VIDEO_SEC ? '60' : 'whole'
}
function onCannotPlay() {
  if (phase.value === 'picking') {
    say(t.cannotPlay, true)
    phase.value = 'idle'
  }
}
function onTap(x: number, y: number) {
  if (pickingFoot.value) {
    footTap.value = { x, y }
    pickingFoot.value = false
  } else {
    tap.value = { x, y }
  }
}

function askStart() { if (tap.value && meta.value.w) confirming.value = true }
async function start() {
  confirming.value = false
  modelFrac.value = 0
  const eng = engine.value
  if (!eng || !tap.value || !meta.value.w) return
  abort = new AbortController()
  phase.value = 'running'
  sub.value = 'loadingModel'
  progress.value = { done: 0, total: frameCount.value }
  eta.value = ''
  error.value = ''
  say('')
  t0 = 0
  try {
    result.value = await eng.runAnalysis({
      videoUrl: videoUrl.value,
      tap: tap.value,
      footTap: footTap.value,
      videoWidth: meta.value.w,
      videoHeight: meta.value.h,
      startSec: startSec.value,
      endSec: endSec.value,
      cpuOnly: cpuOnly.value,
      signal: abort.signal,
      onModelProgress: (f) => { modelFrac.value = f },
      onPhase: (p) => { sub.value = p; if (p === 'running') t0 = performance.now() },
      onProgress: (done, total) => {
        progress.value = { done, total }
        const el = (performance.now() - t0) / 1000
        if (done >= 10 && el > 2) eta.value = t.eta(fmtDuration(((total - done) * el) / done))
      }
    })
    phase.value = 'done'
  } catch (e) {
    if (e instanceof eng.AnalysisAborted) {
      say(t.cancelled)
      phase.value = 'picking'
    } else {
      error.value = e instanceof Error ? e.message : String(e)
      phase.value = 'picking'
    }
  } finally {
    abort = null
  }
}
function cancel() { abort?.abort() }
function again() { result.value = null; phase.value = 'picking' }
function other() { result.value = null; phase.value = 'idle'; if (videoUrl.value) URL.revokeObjectURL(videoUrl.value); videoUrl.value = '' }

const pct = computed(() => (progress.value.total ? Math.round((100 * progress.value.done) / progress.value.total) : 0))
const phaseText = computed(() => (sub.value === 'loadingModel' ? (modelFrac.value > 0 && modelFrac.value < 1 ? t.phaseDownloading(Math.round(modelFrac.value * 100), '31') : t.phaseLoading) : sub.value === 'computing' ? t.phaseComputing : t.phaseRunning(progress.value.done, progress.value.total)))
const estimateText = computed(() => t.estimate(frameCount.value, fmtDuration(frameCount.value / ASSUMED_FPS)))
</script>

<template>
  <div class="app" data-testid="analyse-app" :data-phase="phase">
    <p v-if="phase === 'checking'" class="note">{{ t.loading }}</p>

    <div v-else-if="phase === 'unsupported'" class="unsupported" role="alert" data-testid="unsupported">
      <h2>{{ t.unsupportedTitle }}</h2>
      <p v-for="m in unsupported" :key="m">{{ m }}</p>
    </div>

    <template v-else>
      <p v-if="message" class="msg" :class="{ err: messageError }" role="status" data-testid="message">{{ message }}</p>

      <div
        v-if="phase === 'idle'"
        class="drop"
        :class="{ over: dragging }"
        data-testid="dropzone"
        @dragover.prevent="dragging = true"
        @dragleave="dragging = false"
        @drop.prevent="onDrop"
      >
        <button type="button" class="btn" data-testid="choose-video" @click="input?.click()">{{ t.chooseVideo }}</button>
        <span class="note">{{ t.dropHint }}</span>
      </div>
      <input ref="input" type="file" accept="video/*" hidden data-testid="video-input" @change="onPick" />

      <section v-if="phase === 'picking'" class="step" data-testid="step-pick">
        <h2>{{ t.stepPick }}</h2>
        <p class="note">{{ fileName }}<template v-if="meta.w">: {{ fmtDuration(meta.duration) }}, {{ meta.w }} x {{ meta.h }} pixels</template></p>
        <p>{{ t.pickHint }}</p>
        <AnalysePlayer
          v-model="startSec"
          :src="videoUrl"
          picking
          :picking-foot="pickingFoot"
          :roi="roi"
          :tap="tap"
          :foot-tap="footTap"
          @meta="onMeta"
          @error="onCannotPlay"
          @pick="onTap"
        />
        <p class="status" data-testid="tap-status">{{ pickingFoot ? t.footPicking : tap ? t.tapMarked : t.tapNeeded }}</p>

        <details class="foot">
          <summary>{{ t.footTitle }}</summary>
          <p class="note">{{ t.footHint }}</p>
          <p class="btn-row">
            <button type="button" class="sbtn" :disabled="!tap" data-testid="foot-pick" @click="pickingFoot = true">{{ t.footButton }}</button>
            <button v-if="footTap" type="button" class="sbtn" @click="footTap = null">{{ t.footClear }}</button>
          </p>
        </details>

        <h2>{{ t.stepRange }}</h2>
        <fieldset class="range" data-testid="range">
          <label><input v-model="range" type="radio" value="whole" /> {{ t.rangeWhole(fmtDuration(Math.max(0, meta.duration - startSec))) }}</label>
          <label><input v-model="range" type="radio" value="30" /> {{ t.range30 }}</label>
          <label><input v-model="range" type="radio" value="60" /> {{ t.range60 }}</label>
        </fieldset>
        <p class="note">{{ t.rangeFrom(fmtTime(startSec)) }} {{ estimateText }}</p>
        <p v-if="isLong" class="msg warn" role="status" data-testid="long-warning">{{ t.longWarning(fmtDuration(endSec - startSec)) }}</p>

        <details class="foot">
          <summary>{{ t.advancedTitle }}</summary>
          <label class="check"><input v-model="cpuOnly" type="checkbox" data-testid="cpu-only" /> {{ t.cpuOnly }}</label>
        </details>

        <p v-if="error" class="msg err" role="alert" data-testid="error">{{ t.error(error) }} {{ t.errorHint }}</p>
        <div v-if="confirming" class="msg warn" role="alertdialog" aria-labelledby="model-notice-title" data-testid="model-notice">
          <h3 id="model-notice-title">{{ t.modelNoticeTitle }}</h3>
          <p>{{ t.modelNotice }}</p>
          <p class="btn-row">
            <button type="button" class="btn" data-testid="confirm-start" @click="start">{{ t.start }}</button>
            <button type="button" class="sbtn" data-testid="confirm-cancel" @click="confirming = false">{{ t.cancel }}</button>
          </p>
        </div>
        <p v-else class="btn-row">
          <button type="button" class="btn" :disabled="!tap || !meta.w" data-testid="start" @click="askStart">{{ t.start }}</button>
          <button type="button" class="sbtn" @click="other">{{ t.chooseOther }}</button>
        </p>
      </section>

      <section v-if="phase === 'running'" class="step" data-testid="step-running">
        <h2>{{ phaseText }}</h2>
        <progress :value="pct" max="100" :aria-label="phaseText" data-testid="progress" />
        <p class="note" data-testid="eta">{{ pct }}% <template v-if="eta">· {{ eta }}</template></p>
        <p class="note">{{ t.runningNote }}</p>
        <p class="btn-row"><button type="button" class="sbtn" data-testid="cancel" @click="cancel">{{ t.cancel }}</button></p>
      </section>

      <section v-if="phase === 'done' && result" class="step">
        <p v-if="result.delegate === 'CPU' && !cpuOnly" class="note">{{ t.gpuFallback }}</p>
        <AnalyseResults :result="result" :video-url="videoUrl" :file-name="fileName" />
        <p class="btn-row">
          <button type="button" class="sbtn" data-testid="again" @click="again">{{ t.again }}</button>
          <button type="button" class="sbtn" data-testid="other" @click="other">{{ t.newVideo }}</button>
        </p>
      </section>
    </template>
  </div>
</template>

<style scoped>
.app { display: flex; flex-direction: column; gap: 1rem; }
.drop { border: 2px dashed #8aa3bd; border-radius: var(--radius); padding: 2.5rem 1rem; display: flex; flex-direction: column; align-items: center; gap: 0.6rem; background: var(--surface); text-align: center; }
.drop.over { border-color: var(--accent); background: #e3f1ff; }
.btn { cursor: pointer; font: inherit; font-weight: 600; }
.btn:disabled { background: #dbe3ec; color: #2f3d4b; cursor: not-allowed; }
.sbtn { background: var(--surface); color: var(--navy); border: 2px solid var(--navy); border-radius: 999px; padding: 0.55rem 1.2rem; font: inherit; font-weight: 600; cursor: pointer; }
.sbtn:disabled { opacity: 0.5; cursor: not-allowed; }
.step h2 { margin-top: 1.4rem; }
.step h2:first-child { margin-top: 0; }
.msg { padding: 0.7rem 1rem; border-radius: 10px; background: var(--surface); border: 1px solid var(--line); margin: 0; }
.msg.err { border-color: #b3261e; background: #fdeceb; }
.msg.warn { background: var(--warn-bg); color: var(--warn-ink); border-color: #c98a00; }
.unsupported { background: var(--warn-bg); color: var(--warn-ink); border: 1px solid #c98a00; border-radius: var(--radius); padding: 1rem 1.2rem; }
.unsupported h2 { color: inherit; font-size: 1.2rem; }
.status { font-weight: 600; color: var(--navy); margin: 0.3rem 0 0; }
.foot { margin: 0.6rem 0; }
.foot summary { cursor: pointer; font-weight: 600; color: var(--navy); }
.range { border: 0; padding: 0; margin: 0 0 0.5rem; display: flex; flex-direction: column; gap: 0.4rem; }
.check { display: flex; gap: 0.5rem; align-items: flex-start; margin-top: 0.5rem; }
progress { width: 100%; height: 1.2rem; accent-color: var(--accent); }
.note { font-size: 0.95rem; color: var(--muted); margin: 0; }
.btn-row { display: flex; flex-wrap: wrap; gap: 0.8rem; margin: 0.8rem 0 0; }
</style>
