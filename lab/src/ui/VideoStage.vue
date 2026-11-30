<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { Side } from '../analysis'
import { t } from '../i18n'
import { fmtTime } from './format'
import { drawOverlay } from './overlay'
import {
  analysing,
  analysisFps,
  annotations,
  refTimes,
  currentFrameIndex,
  currentTime,
  docVideo,
  durationSec,
  frames,
  legsAt,
  onVideoMetadata,
  overlay,
  params,
  playing,
  roi,
  roiDrawing,
  footTap,
  footTapping,
  seek,
  stepFrames,
  strokes,
  togglePlay,
  trackFrames,
  trackInfo,
  videoEl,
  videoInfo,
  videoUrl,
} from './store'

const video = ref<HTMLVideoElement | null>(null)
const canvas = ref<HTMLCanvasElement | null>(null)
let raf = 0

const aspect = computed(() => {
  const w = videoInfo.width || docVideo.value?.width || 16
  const h = videoInfo.height || docVideo.value?.height || 9
  return `${w} / ${h}`
})

function tick() {
  const v = video.value
  if (v && !v.paused) currentTime.value = v.currentTime
  raf = requestAnimationFrame(tick)
}

function cssVar(name: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || '#888'
}

function redraw() {
  const c = canvas.value
  if (!c) return
  const w = videoInfo.width || docVideo.value?.width || 0
  const h = videoInfo.height || docVideo.value?.height || 0
  if (c.width !== w) c.width = w
  if (c.height !== h) c.height = h
  const ctx = c.getContext('2d')
  if (!ctx || w === 0) return
  const idx = currentFrameIndex.value
  const person = idx >= 0 ? (frames.value[idx]?.persons[0] ?? null) : null
  const pose = person ? (overlay.raw ? person.raw : person.smoothed) : null
  const primary: Side = trackInfo.value?.side ?? 'left'
  const shown = frames.value[idx]?.rois?.[0] ?? roi.value
  const sides: Side[] = overlay.both ? ['left', 'right'] : [primary]
  drawOverlay(ctx, pose, {
    width: w,
    height: h,
    sides,
    primarySide: primary,
    minVisibility: params.signals.minVisibility,
    hideLow: overlay.hideLow,
    legs: overlay.legs === 'constrained' ? legsAt(idx) : null,
    thickness: overlay.thickness,
    displayScale: Math.min(c.clientWidth / w || 1, c.clientHeight / h || 1) || 1,
    roi: shown ?? null,
    colors: {
      line: cssVar('--overlay-line'),
      secondary: cssVar('--overlay-secondary'),
      point: cssVar('--overlay-point'),
      low: cssVar('--overlay-low'),
      hand: cssVar('--overlay-hand'),
    },
  })
  // getikt bootpunt (voetenbord of boeg): klein cirkeltje met kruis; tijdens afspelen op de gevolgde plek
  if (footTap.value) {
    const t = idx >= 0 ? frames.value[idx]?.tap : undefined
    const x = footTap.value.x * w + (t ? t.tx : 0)
    const y = footTap.value.y * h + (t ? t.ty : 0)
    const r = Math.max(4, h / 120)
    ctx.save()
    ctx.strokeStyle = '#00e5ff'
    ctx.lineWidth = Math.max(1.5, h / 400)
    ctx.beginPath(); ctx.arc(x, y, r, 0, 2 * Math.PI); ctx.moveTo(x - 1.8 * r, y); ctx.lineTo(x + 1.8 * r, y); ctx.moveTo(x, y - 1.8 * r); ctx.lineTo(x, y + 1.8 * r); ctx.stroke()
    ctx.restore()
  }
}

watch(
  [currentFrameIndex, frames, () => overlay.both, () => overlay.raw, () => overlay.hideLow, () => overlay.thickness, () => overlay.legs, () => params.signals.minVisibility, trackInfo, videoInfo, roi, footTap],
  redraw,
  { flush: 'post', deep: false },
)

function onMeta() {
  const v = video.value!
  onVideoMetadata(v.videoWidth, v.videoHeight, v.duration)
  redraw()
}

function attachVideo() {
  videoEl.value = video.value
  if (video.value) trackFrames(video.value)
}
watch(videoUrl, () => nextTick(() => { if (video.value && videoEl.value !== video.value) attachVideo() }))
onMounted(() => {
  window.addEventListener('resize', redraw)
  attachVideo()
  raf = requestAnimationFrame(tick)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', redraw)
  cancelAnimationFrame(raf)
  videoEl.value = null
})

// ROI tekenen: slepen over de weergave; coördinaten relatief aan de video (viewport heeft de beeldverhouding van de video)
const drag = ref<{ x0: number; y0: number; x: number; y: number } | null>(null)
const viewport = ref<HTMLElement | null>(null)
function rel(e: PointerEvent): { x: number; y: number } {
  const r = viewport.value!.getBoundingClientRect()
  const cw = r.width
  const ch = r.height
  // video is object-fit: contain binnen de viewport
  const va = (videoInfo.width || docVideo.value?.width || 16) / (videoInfo.height || docVideo.value?.height || 9)
  const vwid = Math.min(cw, ch * va)
  const vhei = vwid / va
  const ox = (cw - vwid) / 2
  const oy = (ch - vhei) / 2
  return {
    x: Math.min(1, Math.max(0, (e.clientX - r.left - ox) / vwid)),
    y: Math.min(1, Math.max(0, (e.clientY - r.top - oy) / vhei)),
  }
}
function onDown(e: PointerEvent) {
  if (footTapping.value) {
    footTap.value = rel(e)
    footTapping.value = false
    return
  }
  if (!roiDrawing.value) return
  const p = rel(e)
  drag.value = { x0: p.x, y0: p.y, x: p.x, y: p.y }
  viewport.value!.setPointerCapture(e.pointerId)
}
function onMove(e: PointerEvent) {
  if (!drag.value) return
  const p = rel(e)
  drag.value.x = p.x
  drag.value.y = p.y
}
function onUp() {
  const d = drag.value
  drag.value = null
  if (!d) return
  const w = Math.abs(d.x - d.x0)
  const h = Math.abs(d.y - d.y0)
  if (w > 0.01 && h > 0.01) roi.value = { x: Math.min(d.x, d.x0), y: Math.min(d.y, d.y0), w, h }
  roiDrawing.value = false
}
const dragRect = computed(() => {
  const d = drag.value
  if (!d) return null
  return { left: Math.min(d.x, d.x0), top: Math.min(d.y, d.y0), w: Math.abs(d.x - d.x0), h: Math.abs(d.y - d.y0) }
})

const hasFrame = computed(() => currentFrameIndex.value >= 0)
const personPresent = computed(
  () => hasFrame.value && (frames.value[currentFrameIndex.value]?.persons.length ?? 0) > 0,
)

const pct = (tt: number) => (durationSec.value > 0 ? `${(tt / durationSec.value) * 100}%` : '0%')
const ticks = computed(() => [
  ...refTimes.value.map((tt) => ({ k: 'sl', time: tt })),
  ...strokes.value.catches.map((e) => ({ k: 'dc', time: e.timeSec })),
  ...strokes.value.finishes.map((e) => ({ k: 'df', time: e.timeSec })),
  ...annotations.value.map((a) => ({ k: a.type === 'catch' ? 'rc' : 'rf', time: a.timeSec })),
])
const onScrub = (e: Event) => seek(Number((e.target as HTMLInputElement).value))
</script>

<template>
  <section class="stage" data-testid="stage">
    <div
      ref="viewport"
      class="viewport"
      :class="{ drawing: roiDrawing || footTapping }"
      :style="{ aspectRatio: aspect }"
      data-testid="viewport"
      @pointerdown="onDown"
      @pointermove="onMove"
      @pointerup="onUp"
    >
      <video
        v-if="videoUrl"
        ref="video"
        :src="videoUrl"
        muted
        playsinline
        preload="auto"
        data-testid="video"
        @loadedmetadata="onMeta"
        @play="playing = true"
        @pause="playing = false"
        @ended="playing = false"
      />
      <p v-else-if="docVideo" class="placeholder">{{ t.player.videoMissing }}</p>
      <canvas ref="canvas" class="overlay" data-testid="overlay" />
      <div v-if="dragRect" class="dragbox" :style="{ left: dragRect.left * 100 + '%', top: dragRect.top * 100 + '%', width: dragRect.w * 100 + '%', height: dragRect.h * 100 + '%' }" />
      <p v-if="videoUrl && hasFrame && !personPresent" class="badge" data-testid="no-person">
        {{ t.player.noPerson }}
      </p>
    </div>

    <div class="controls">
      <button type="button" :title="t.player.stepBack" :aria-label="t.player.stepBack" data-testid="step-back" :disabled="analysing" @click="stepFrames(-1)">⏮</button>
      <button type="button" :title="playing ? t.player.pause : t.player.play" :aria-label="playing ? t.player.pause : t.player.play" data-testid="play" :disabled="analysing" @click="togglePlay">
        {{ playing ? '⏸' : '▶' }}
      </button>
      <button type="button" :title="t.player.stepForward" :aria-label="t.player.stepForward" data-testid="step-forward" :disabled="analysing" @click="stepFrames(1)">⏭</button>
      <span class="time" data-testid="time">{{ t.player.timeLabel(fmtTime(currentTime), fmtTime(durationSec)) }}</span>
      <span class="frame">
        {{ hasFrame ? t.player.frameLabel(currentFrameIndex + 1, frames.length) : t.player.noAnalysis }}
      </span>
      <span class="fps">{{ analysisFps }} fps</span>
    </div>

    <p v-if="analysing" class="muted small" role="status" data-testid="analysing-note">{{ t.player.disabledWhileAnalysing }}</p>
    <div class="timeline">
      <input
        type="range"
        min="0"
        :max="durationSec || 0"
        :step="1 / analysisFps"
        :value="currentTime"
        :aria-label="t.player.scrubber"
        :disabled="analysing"
        @input="onScrub"
      />
      <div class="ticks" :aria-label="t.player.markersLabel">
        <i v-for="(tk, i) in ticks" :key="i" :class="['tick', tk.k]" :style="{ left: pct(tk.time) }" />
      </div>
    </div>
  </section>
</template>

<style scoped>
.stage { display: flex; flex-direction: column; gap: 8px; }
.viewport { position: relative; width: 100%; background: #000; border-radius: 8px; overflow: hidden; max-height: 62vh; margin: 0 auto; }
.viewport video, .viewport .overlay { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: contain; }
.overlay { pointer-events: none; }
.viewport.drawing { cursor: crosshair; touch-action: none; }
.dragbox { position: absolute; border: 2px dashed #facc15; pointer-events: none; }
.placeholder { position: absolute; inset: 0; display: grid; place-items: center; color: #ccc; margin: 0; padding: 16px; text-align: center; }
.badge { position: absolute; top: 8px; left: 8px; margin: 0; padding: 2px 8px; border-radius: 4px; background: rgba(0, 0, 0, 0.65); color: #fff; font-size: 0.85rem; }
.controls { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.controls button { min-width: 40px; }
.time { font-variant-numeric: tabular-nums; }
.frame, .fps { color: var(--muted); font-size: 0.85rem; }
.timeline { position: relative; }
.timeline input { width: 100%; margin: 0; }
.ticks { position: relative; height: 16px; }
.tick { position: absolute; top: 0; width: 2px; height: 100%; transform: translateX(-1px); }
.tick.sl { background: var(--muted); opacity: 0.8; width: 1px; transform: none; }
.tick.dc { background: var(--c-catch); height: 50%; }
.tick.df { background: var(--c-finish); height: 50%; }
.tick.rc { background: var(--c-catch); top: 50%; height: 50%; width: 3px; }
.tick.rf { background: var(--c-finish); top: 50%; height: 50%; width: 3px; }
</style>
