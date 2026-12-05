<script setup lang="ts">
// Speler met skeletlaag. Twee gebruiken: het beginbeeld kiezen en op de roeier tikken (`picking`), en het resultaat afspelen (met `frames`).
// De video komt uit een object-URL van het lokale bestand; er wordt niets geladen van buiten de pagina.
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { DEFAULT_ROI_PARAMS, wideWindow, type Frame, type LegModel, type Roi, type Side } from '@lab/analysis'
import { drawOverlay } from '@lab/ui/overlay'
import { frameIndexAt, fmtTime } from '~/lib/analyse/frames'

const props = defineProps<{
  src: string
  frames?: Frame[]
  legs?: LegModel | null
  side?: Side
  /** Richting van de roeier (+1/-1) uit de analyse; nodig voor het volgvenster. */
  direction?: 1 | -1
  picking?: boolean
  /** Startkader (genormaliseerd) en getikte punten, getekend in de kiesstand. */
  roi?: Roi | null
  tap?: { x: number; y: number } | null
  footTap?: { x: number; y: number } | null
  /** Volgende tik is het voetenbord in plaats van de roeier. */
  pickingFoot?: boolean
  /** Alleen bij het kiezen: tijdstip van het getoonde beeld (v-model). */
  modelValue?: number
  /** Resultaatstand: aanwezig = ruime knoppen en tijdbalk voor afspelen. */
  playable?: boolean
}>()
const emit = defineEmits<{
  (e: 'meta', w: number, h: number, duration: number): void
  (e: 'error'): void
  (e: 'pick', x: number, y: number): void
  (e: 'update:modelValue', t: number): void
}>()
const t = useStrings().analyse

const video = ref<HTMLVideoElement | null>(null)
const canvas = ref<HTMLCanvasElement | null>(null)
const viewport = ref<HTMLElement | null>(null)
const vw = ref(16)
const vh = ref(9)
const duration = ref(0)
const now = ref(0)
const playing = ref(false)
let raf = 0
let lastKey = ''

const followMode = ref(true)
const insetCanvas = ref<HTMLCanvasElement | null>(null)
/** Volgvenster (genormaliseerd) op de huidige tijd: zelfde regel als followWindow in de app (wideWindow, lineair tussen twee analysebeelden). */
const win = ref<Roi | null>(null)
const following = computed(() => !!props.playable && followMode.value && !!props.frames?.length && !!win.value)
const aspect = computed(() => (following.value ? `${win.value!.w * vw.value} / ${win.value!.h * vh.value}` : `${vw.value} / ${vh.value}`))
const stageStyle = computed(() => {
  const w = win.value
  if (!following.value || !w) return {}
  return { inset: 'auto', width: `${100 / w.w}%`, height: `${100 / w.h}%`, left: `${(-w.x / w.w) * 100}%`, top: `${(-w.y / w.h) * 100}%` }
})

function followWindow(t: number): Roi | null {
  const fr = props.frames
  if (!fr || !fr.length) return null
  if (t < fr[0]!.timeSec) t = fr[0]!.timeSec // vóór het beginbeeld: het venster van het eerste beeld (stabiele lay-out)
  let lo = 0, hi = fr.length - 1
  while (lo < hi) { const mid = (lo + hi + 1) >> 1; if (fr[mid]!.timeSec <= t) lo = mid; else hi = mid - 1 }
  const wide = (r: Roi) => wideWindow(r, DEFAULT_ROI_PARAMS.roiWidthTorsos, props.direction ?? 1, vw.value, vh.value)
  const r0 = fr[lo]!.rois?.[0]
  if (!r0) return null
  const w0 = wide(r0)
  const next = fr[lo + 1]
  const r1 = next?.rois?.[0]
  if (!next || !r1) return w0
  const f = Math.min(1, Math.max(0, (t - fr[lo]!.timeSec) / (next.timeSec - fr[lo]!.timeSec || 1)))
  const w1 = wide(r1)
  return { x: w0.x + (w1.x - w0.x) * f, y: w0.y + (w1.y - w0.y) * f, w: w0.w + (w1.w - w0.w) * f, h: w0.h + (w1.h - w0.h) * f }
}

function drawInset() {
  const c = insetCanvas.value, v = video.value, o = canvas.value
  if (!c || !v || !o || !following.value) return
  const iw = c.width, ih = c.height
  const ctx = c.getContext('2d')
  if (!ctx) return
  ctx.drawImage(v, 0, 0, iw, ih)
  if (o.width > 0) ctx.drawImage(o, 0, 0, iw, ih)
}

function onMeta() {
  const v = video.value!
  vw.value = v.videoWidth
  vh.value = v.videoHeight
  duration.value = v.duration
  emit('meta', v.videoWidth, v.videoHeight, v.duration)
  if (props.modelValue && props.modelValue > 0) v.currentTime = props.modelValue
  lastKey = ''
}

function seek(sec: number) {
  const v = video.value
  if (!v) return
  v.currentTime = Math.min(Math.max(0, sec), duration.value || sec)
  now.value = v.currentTime
  if (props.picking) emit('update:modelValue', v.currentTime)
}
function toggle() {
  const v = video.value
  if (!v) return
  if (v.paused) void v.play()
  else v.pause()
}
defineExpose({ seek, pause: () => video.value?.pause() })

const COLORS = { line: '#22d3ee', secondary: '#a3e635', point: '#ffffff', low: '#9ca3af', hand: '#facc15' }

function cross(ctx: CanvasRenderingContext2D, x: number, y: number, color: string) {
  const r = Math.max(5, vh.value / 110)
  ctx.save()
  ctx.strokeStyle = color
  ctx.lineWidth = Math.max(2, vh.value / 350)
  ctx.beginPath()
  ctx.arc(x, y, r, 0, 2 * Math.PI)
  ctx.moveTo(x - 1.9 * r, y); ctx.lineTo(x + 1.9 * r, y)
  ctx.moveTo(x, y - 1.9 * r); ctx.lineTo(x, y + 1.9 * r)
  ctx.stroke()
  ctx.restore()
}

function redraw() {
  const c = canvas.value
  const v = video.value
  if (!c || !v) return
  const w = vw.value, h = vh.value
  const idx = props.frames && props.frames.length ? frameIndexAt(props.frames, v.currentTime) : -1
  const key = [idx, w, h, props.tap?.x, props.tap?.y, props.footTap?.x, props.footTap?.y, props.roi?.x, c.clientWidth].join('|')
  if (key === lastKey) return
  lastKey = key
  if (c.width !== w) c.width = w
  if (c.height !== h) c.height = h
  const ctx = c.getContext('2d')
  if (!ctx) return
  const frame = idx >= 0 ? props.frames![idx] : undefined
  const pose = frame?.persons[0]?.smoothed ?? null
  const primary: Side = props.side ?? 'left'
  const knee = idx >= 0 ? props.legs?.knee[idx] : null
  const foot = idx >= 0 ? props.legs?.foot[idx] : null
  const conf = idx >= 0 ? (props.legs?.footConfidence[idx] ?? 1) : 1
  drawOverlay(ctx, pose, {
    width: w, height: h, sides: [primary], primarySide: primary, minVisibility: 0.5, hideLow: false,
    legs: knee && foot ? { knee: { x: knee.x / w, y: knee.y / h }, foot: { x: foot.x / w, y: foot.y / h }, uncertain: conf < 0.3 } : null,
    simple: true,
    thickness: 'normal',
    displayScale: Math.min(c.clientWidth / w || 1, c.clientHeight / h || 1) || 1,
    roi: frame?.rois?.[0] ?? (props.picking ? (props.roi ?? null) : null),
    colors: COLORS,
  })
  if (props.picking) {
    if (props.tap) cross(ctx, props.tap.x * w, props.tap.y * h, '#facc15')
    if (props.footTap) cross(ctx, props.footTap.x * w, props.footTap.y * h, '#00e5ff')
  }
}

function loop() {
  const v = video.value
  if (v) {
    now.value = v.currentTime
    if (props.playable) win.value = followWindow(v.currentTime) ?? win.value
    redraw()
    drawInset()
  }
  raf = requestAnimationFrame(loop)
}
onMounted(() => { raf = requestAnimationFrame(loop) })
onBeforeUnmount(() => cancelAnimationFrame(raf))
watch(() => [props.tap, props.footTap, props.roi, props.frames], () => { lastKey = '' })

// Tik op het beeld: de video staat met object-fit: contain in de viewport, dus de beeldmaat uitrekenen.
function onPointer(e: PointerEvent) {
  if (!props.picking || !viewport.value) return
  const r = viewport.value.getBoundingClientRect()
  const va = vw.value / vh.value
  const dw = Math.min(r.width, r.height * va)
  const dh = dw / va
  const ox = (r.width - dw) / 2, oy = (r.height - dh) / 2
  const x = (e.clientX - r.left - ox) / dw
  const y = (e.clientY - r.top - oy) / dh
  if (x < 0 || x > 1 || y < 0 || y > 1) return
  emit('pick', x, y)
}
function onScrub(e: Event) { seek(Number((e.target as HTMLInputElement).value)) }
</script>

<template>
  <div class="player">
    <div
      ref="viewport"
      class="viewport"
      :class="{ picking, foot: pickingFoot, following }"
      :style="{ aspectRatio: aspect }"
      data-testid="viewport"
      @pointerdown="onPointer"
    >
      <div class="stage" :style="stageStyle">
      <video
        ref="video"
        :src="src"
        muted
        playsinline
        preload="auto"
        data-testid="video"
        @loadedmetadata="onMeta"
        @error="emit('error')"
        @play="playing = true"
        @pause="playing = false"
        @ended="playing = false"
      />
      <canvas ref="canvas" class="overlay" data-testid="overlay" />
      </div>
      <div v-if="following" class="inset" :style="{ aspectRatio: `${vw} / ${vh}` }" data-testid="inset" aria-hidden="true">
        <canvas ref="insetCanvas" :width="480" :height="Math.round((480 * vh) / vw)" />
      </div>
    </div>
    <div class="controls">
      <button v-if="playable" type="button" class="pbtn" data-testid="play" @click="toggle">{{ playing ? t.pause : t.play }}</button>
      <button v-if="playable && frames?.length" type="button" class="vbtn" data-testid="follow-toggle" :aria-pressed="followMode" @click="followMode = !followMode">{{ followMode ? t.viewFollow : t.viewWhole }}</button>
      <input
        type="range"
        min="0"
        :max="duration || 0"
        step="0.0333"
        :value="now"
        :aria-label="t.scrubber"
        data-testid="scrubber"
        @input="onScrub"
      />
      <span class="time" data-testid="time">{{ fmtTime(now) }} / {{ fmtTime(duration) }}</span>
    </div>
  </div>
</template>

<style scoped>
.player { display: flex; flex-direction: column; gap: 0.5rem; }
.viewport { position: relative; width: 100%; max-height: 70vh; margin: 0 auto; background: #000; border-radius: 10px; overflow: hidden; }
.stage { position: absolute; inset: 0; }
.stage video, .stage .overlay { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: contain; }
.viewport.following { max-height: none; }
.inset { position: absolute; left: 6px; bottom: 6px; width: 30%; border: 2px solid #fff; border-radius: 6px; overflow: hidden; background: #000; box-shadow: 0 2px 8px rgba(0,0,0,.5); }
.inset canvas { display: block; width: 100%; height: 100%; }
.vbtn { background: var(--surface); color: var(--navy); border: 2px solid var(--navy); border-radius: 999px; padding: 0.35rem 1rem; font: inherit; font-weight: 600; cursor: pointer; }
.overlay { pointer-events: none; }
.viewport.picking { cursor: crosshair; touch-action: manipulation; }
.viewport.picking.foot { cursor: cell; }
.controls { display: flex; align-items: center; gap: 0.75rem; flex-wrap: wrap; }
.controls input[type='range'] { flex: 1 1 12rem; min-width: 8rem; }
.time { font-variant-numeric: tabular-nums; color: var(--muted); font-size: 0.95rem; }
.pbtn { background: var(--accent); color: var(--accent-ink); border: 0; border-radius: 999px; padding: 0.45rem 1.1rem; font: inherit; font-weight: 600; cursor: pointer; }
</style>
