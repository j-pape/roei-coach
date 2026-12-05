<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { GT_ALL_POINTS, GT_POINT_SETS, type GtFrame, type GtPointName, type GtPointSet } from '../analysis'
import { SEATS, type Seat } from './seat'
import { t } from '../i18n'
import { download, fmtTime } from './format'
import {
  analysing,
  annotations,
  buildGtDocument,
  currentFrameIndex,
  currentTime,
  frames,
  gtActive,
  gtDeleteFrame,
  gtDraft,
  gtFrames,
  gtLoadFrame,
  gtMeta,
  gtNextJoint,
  gtPlace,
  gtPointSet,
  gtPoints,
  gtSaveFrame,
  gtSeat,
  gtSide,
  gtSkip,
  gtTag,
  gtUndo,
  gtUnsure,
  gtZoom,
  importGt,
  refMarks,
  roi,
  seek,
  seekRefEvent,
  setGtPointSet,
  setSeat,
  videoEl,
  videoInfo,
} from './store'

const canvas = ref<HTMLCanvasElement | null>(null)
const message = ref('')
const fileInput = ref<HTMLInputElement | null>(null)
let raf = 0
const CANVAS_W = 640

/** Eén kleur per punt, in alle reeksen gelijk (de bootpunten: dol groen-geel, voetenbord wit). */
const COLORS: Record<GtPointName, string> = {
  foot: '#f472b6', ankle: '#fb923c', knee: '#facc15', hip: '#4ade80', shoulder: '#22d3ee', elbow: '#818cf8', wrist: '#e879f9',
  oarlock: '#a3e635', footboard: '#f5f5f4',
}

/** Bronvenster (genormaliseerd, volledig frame): het ROI van dit frame, of het startkader, of het hele beeld; daarna ingezoomd. */
const win = computed(() => {
  const idx = currentFrameIndex.value
  const base = (idx >= 0 ? frames.value[idx]?.rois?.[0] : undefined) ?? roi.value ?? { x: 0, y: 0, w: 1, h: 1 }
  const w = base.w / gtZoom.value
  const h = base.h / gtZoom.value
  const cx = base.x + base.w / 2
  const cy = base.y + base.h / 2
  return { x: Math.min(1 - w, Math.max(0, cx - w / 2)), y: Math.min(1 - h, Math.max(0, cy - h / 2)), w, h }
})
const aspect = computed(() => (win.value.w * (videoInfo.width || 16)) / (win.value.h * (videoInfo.height || 9)))
const canvasH = computed(() => Math.round(CANVAS_W / aspect.value))

function toCanvas(p: { x: number; y: number }): [number, number] {
  const w = win.value
  return [((p.x - w.x) / w.w) * CANVAS_W, ((p.y - w.y) / w.h) * canvasH.value]
}

function draw() {
  raf = requestAnimationFrame(draw)
  const c = canvas.value
  const v = videoEl.value
  if (!c || !v || !gtActive.value || videoInfo.width === 0) return
  c.width = CANVAS_W
  c.height = canvasH.value
  const ctx = c.getContext('2d')!
  const w = win.value
  ctx.imageSmoothingQuality = 'high'
  ctx.drawImage(v, w.x * videoInfo.width, w.y * videoInfo.height, w.w * videoInfo.width, w.h * videoInfo.height, 0, 0, c.width, c.height)
  const dot = (p: { x: number; y: number; unsure?: boolean }, name: GtPointName, i: number, faint: boolean) => {
    const [x, y] = toCanvas(p)
    ctx.globalAlpha = faint ? 0.45 : 1
    ctx.fillStyle = COLORS[name]
    ctx.strokeStyle = p.unsure ? '#ef4444' : '#000'
    ctx.lineWidth = 2
    ctx.beginPath()
    ctx.arc(x, y, p.unsure ? 6 : 5, 0, Math.PI * 2)
    ctx.fill()
    ctx.stroke()
    ctx.fillStyle = '#fff'
    ctx.font = '12px sans-serif'
    ctx.fillText(`${i + 1}${p.unsure ? '?' : ''}`, x + 8, y - 6)
    ctx.globalAlpha = 1
  }
  // opgeslagen frame op deze tijd (vaag), daarna het concept
  const saved = gtFrames.value.find((f) => Math.abs(f.timeSec - currentTime.value) < 0.02)
  if (saved && gtDraft.value.length === 0) GT_ALL_POINTS.forEach((j, i) => saved.joints[j] && dot(saved.joints[j]!, j, i, true))
  gtDraft.value.forEach((p, i) => p && dot(p, gtPoints.value[i]!, i, false))
}

function onClick(e: MouseEvent) {
  const c = canvas.value!
  const r = c.getBoundingClientRect()
  const w = win.value
  const fx = (e.clientX - r.left) / r.width
  const fy = (e.clientY - r.top) / r.height
  if (e.shiftKey) gtUnsure.value = true
  gtPlace(w.x + fx * w.w, w.y + fy * w.h)
}

onMounted(() => {
  raf = requestAnimationFrame(draw)
})
onBeforeUnmount(() => cancelAnimationFrame(raf))

const nextName = computed(() => {
  const j = gtNextJoint.value
  return j ? t.gt.next(t.gt.joints[j], gtDraft.value.length + 1, gtPoints.value.length) : gtPointSet.value === 'joints' ? t.gt.allPlaced : t.gt.allPlacedSet
})
const refSource = computed(() => (refMarks.value.source === 'autosave' ? t.gt.refSourceAutosave : t.gt.refSourceFile))
const hasRef = computed(() => refMarks.value.source !== 'none')
const seatLabel = (s: string) => t.gt.seats[s] ?? s
const sorted = computed(() => gtFrames.value)

function doExport() {
  const out = buildGtDocument()
  download(out.name, out.text)
  message.value = t.gt.exported(out.name)
}
async function onImport(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  input.value = ''
  if (!f) return
  try {
    importGt(await f.text())
    message.value = t.gt.imported(f.name)
  } catch (err) {
    message.value = t.gt.error(err instanceof Error ? err.message : String(err))
  }
}
const tagLabel = (f: GtFrame) => t.gt.tags[f.tag]
</script>

<template>
  <section class="panel" data-testid="gt-panel">
    <h2>{{ t.gt.title }}</h2>
    <p class="muted small">{{ t.gt.hint }}</p>
    <div class="row">
      <label>{{ t.gt.seat }}
        <select :value="gtSeat" :disabled="analysing" data-testid="gt-seat" @change="setSeat(($event.target as HTMLSelectElement).value as Seat)">
          <option v-for="s in SEATS" :key="s" :value="s">{{ seatLabel(s) }}</option>
        </select>
      </label>
    </div>
    <p v-if="gtSeat !== 'slag'" class="small seatnote" data-testid="gt-seat-note">{{ t.gt.seatNote(seatLabel(gtSeat)) }}</p>
    <div v-if="gtSeat !== 'slag'" class="row" data-testid="gt-ref">
      <span class="small">
        <strong>{{ t.gt.refTitle }}</strong><br />
        {{ hasRef ? t.gt.refCount(refMarks.catches.length, refMarks.finishes.length, refSource) : t.gt.refNone }}
      </span>
      <button type="button" :disabled="!hasRef" data-testid="ref-prev" @click="seekRefEvent(-1)">{{ t.gt.refPrev }}</button>
      <button type="button" :disabled="!hasRef" data-testid="ref-next" @click="seekRefEvent(1)">{{ t.gt.refNext }}</button>
    </div>
    <details class="keys" data-testid="gt-keys" open>
      <summary>{{ t.gt.keysTitle }}</summary>
      <ul class="small"><li v-for="k in t.gt.keys" :key="k">{{ k }}</li></ul>
    </details>
    <div class="row">
      <button type="button" :class="{ primary: gtActive }" data-testid="gt-toggle" @click="gtActive = !gtActive">
        {{ gtActive ? t.gt.toggleOff : t.gt.toggle }}
      </button>
      <label>{{ t.gt.side }}
        <select v-model="gtSide">
          <option value="left">{{ t.gt.sideLeft }}</option>
          <option value="right">{{ t.gt.sideRight }}</option>
        </select>
      </label>
      <label>{{ t.gt.source }}
        <select v-model="gtMeta.source">
          <option value="coach">{{ t.gt.sourceCoach }}</option>
          <option value="developer">{{ t.gt.sourceDeveloper }}</option>
        </select>
      </label>
      <label>{{ t.gt.annotator }} <input v-model="gtMeta.annotator" type="text" /></label>
    </div>
    <div class="row">
      <label class="wide">{{ t.gt.eventsConfidence }} <input v-model="gtMeta.eventsConfidence" type="text" /></label>
      <label class="wide">{{ t.gt.note }} <input v-model="gtMeta.note" type="text" /></label>
    </div>

    <template v-if="gtActive">
      <div class="row">
        <label>{{ t.gt.pointSet }}
          <select :value="gtPointSet" data-testid="gt-pointset" @change="setGtPointSet(($event.target as HTMLSelectElement).value as GtPointSet)">
            <option v-for="k in Object.keys(GT_POINT_SETS)" :key="k" :value="k">{{ t.gt.pointSets[k as GtPointSet] }}</option>
          </select>
        </label>
        <label>{{ t.gt.tag }}
          <select v-model="gtTag" data-testid="gt-tag">
            <option v-for="(label, k) in t.gt.tags" :key="k" :value="k">{{ label }}</option>
          </select>
        </label>
        <button type="button" :title="t.gt.zoomOut" @click="gtZoom = Math.max(1, gtZoom / 1.25)">−</button>
        <button type="button" :title="t.gt.zoomIn" @click="gtZoom = Math.min(6, gtZoom * 1.25)">+</button>
        <span class="muted">×{{ gtZoom.toFixed(1) }}</span>
        <span class="time">{{ fmtTime(currentTime) }}</span>
      </div>
      <p class="next" data-testid="gt-next">{{ nextName }} <span v-if="gtUnsure" class="warn-inline">{{ t.gt.unsureOn }}</span></p>
      <canvas
        ref="canvas"
        class="gtcanvas"
        :width="CANVAS_W"
        :height="canvasH"
        :aria-label="t.gt.canvasLabel"
        data-testid="gt-canvas"
        @click="onClick"
      />
      <div class="row">
        <button type="button" data-testid="gt-unsure" @click="gtUnsure = !gtUnsure">{{ t.gt.unsure }}</button>
        <button type="button" data-testid="gt-skip" :disabled="!gtNextJoint" @click="gtSkip">{{ t.gt.skip }}</button>
        <button type="button" data-testid="gt-undo" :disabled="gtDraft.length === 0" @click="gtUndo">{{ t.gt.undo }}</button>
        <button type="button" class="primary" data-testid="gt-save" :disabled="gtDraft.length === 0" @click="gtSaveFrame">{{ t.gt.save }}</button>
        <button type="button" @click="gtLoadFrame">{{ t.gt.reload }}</button>
        <button type="button" @click="gtDeleteFrame()">{{ t.gt.deleteFrame }}</button>
      </div>
    </template>

    <p class="small" data-testid="gt-count">{{ gtFrames.length ? t.gt.frames(gtFrames.length) : t.gt.framesEmpty }}</p>
    <ul v-if="sorted.length" class="frames">
      <li v-for="f in sorted" :key="f.timeSec">
        <button type="button" class="link" @click="seek(f.timeSec)">{{ fmtTime(f.timeSec) }} · {{ tagLabel(f) }}</button>
        <span class="muted small">{{ Object.keys(f.joints).length }}/{{ GT_ALL_POINTS.length }}</span>
      </li>
    </ul>
    <div class="row">
      <button type="button" data-testid="gt-export" :disabled="gtFrames.length === 0 && annotations.length === 0" @click="doExport">{{ t.gt.export }}</button>
      <button type="button" @click="fileInput?.click()">{{ t.gt.import }}</button>
      <input ref="fileInput" type="file" accept="application/json,.json" hidden data-testid="gt-input" @change="onImport" />
    </div>
    <p v-if="message" class="small" role="status" data-testid="gt-message">{{ message }}</p>
  </section>
</template>

<style scoped>
.row { display: flex; flex-wrap: wrap; gap: 8px; align-items: flex-end; margin: 6px 0; }
label { display: flex; flex-direction: column; gap: 2px; font-size: 0.9rem; }
label.wide { flex: 1 1 220px; }
input[type='text'] { font: inherit; color: inherit; background: var(--surface); border: 1px solid var(--border); border-radius: 6px; padding: 5px 8px; }
.gtcanvas { width: 100%; max-width: 900px; cursor: crosshair; border-radius: 6px; background: #000; display: block; }
.next { font-weight: 600; margin: 6px 0; }
.warn-inline { color: var(--error); font-weight: 400; }
.frames { list-style: none; padding: 0; margin: 4px 0; max-height: 160px; overflow: auto; display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 2px 8px; }
.frames li { display: flex; gap: 6px; align-items: center; }
.link { background: none; border: none; padding: 2px 4px; color: inherit; cursor: pointer; text-align: left; }
.small { font-size: 0.85rem; }
.seatnote { margin: 4px 0; }
.keys ul { margin: 4px 0; padding-left: 20px; }
.time { font-variant-numeric: tabular-nums; }
</style>
