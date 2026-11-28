<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { Side } from '../analysis'
import { t } from '../i18n'
import { fmtTime } from './format'
import { drawOverlay } from './overlay'
import {
  analysisFps,
  annotations,
  currentFrameIndex,
  currentTime,
  docVideo,
  durationSec,
  frames,
  onVideoMetadata,
  overlay,
  params,
  playing,
  seek,
  stepFrames,
  strokes,
  togglePlay,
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
  const sides: Side[] = overlay.both ? ['left', 'right'] : [primary]
  drawOverlay(ctx, pose, {
    width: w,
    height: h,
    sides,
    primarySide: primary,
    minVisibility: params.signals.minVisibility,
    hideLow: overlay.hideLow,
    colors: {
      line: cssVar('--overlay-line'),
      secondary: cssVar('--overlay-secondary'),
      point: cssVar('--overlay-point'),
      low: cssVar('--overlay-low'),
      hand: cssVar('--overlay-hand'),
    },
  })
}

watch(
  [currentFrameIndex, frames, () => overlay.both, () => overlay.raw, () => overlay.hideLow, () => params.signals.minVisibility, trackInfo, videoInfo],
  redraw,
  { flush: 'post', deep: false },
)

function onMeta() {
  const v = video.value!
  onVideoMetadata(v.videoWidth, v.videoHeight, v.duration)
  redraw()
}

onMounted(() => {
  videoEl.value = video.value
  raf = requestAnimationFrame(tick)
})
onBeforeUnmount(() => {
  cancelAnimationFrame(raf)
  videoEl.value = null
})

const hasFrame = computed(() => currentFrameIndex.value >= 0)
const personPresent = computed(
  () => hasFrame.value && (frames.value[currentFrameIndex.value]?.persons.length ?? 0) > 0,
)

const pct = (tt: number) => (durationSec.value > 0 ? `${(tt / durationSec.value) * 100}%` : '0%')
const ticks = computed(() => [
  ...strokes.value.catches.map((e) => ({ k: 'dc', time: e.timeSec })),
  ...strokes.value.finishes.map((e) => ({ k: 'df', time: e.timeSec })),
  ...annotations.value.map((a) => ({ k: a.type === 'catch' ? 'rc' : 'rf', time: a.timeSec })),
])
const onScrub = (e: Event) => seek(Number((e.target as HTMLInputElement).value))
</script>

<template>
  <section class="stage" data-testid="stage">
    <div class="viewport" :style="{ aspectRatio: aspect }">
      <video
        v-if="videoUrl"
        ref="video"
        :src="videoUrl"
        muted
        playsinline
        preload="auto"
        data-testid="video"
        @loadedmetadata="onMeta"
        @seeked="currentTime = video!.currentTime"
        @play="playing = true"
        @pause="playing = false"
        @ended="playing = false"
      />
      <p v-else-if="docVideo" class="placeholder">{{ t.player.videoMissing }}</p>
      <canvas ref="canvas" class="overlay" data-testid="overlay" />
      <p v-if="videoUrl && hasFrame && !personPresent" class="badge" data-testid="no-person">
        {{ t.player.noPerson }}
      </p>
    </div>

    <div class="controls">
      <button type="button" :title="t.player.stepBack" :aria-label="t.player.stepBack" @click="stepFrames(-1)">⏮</button>
      <button type="button" :title="playing ? t.player.pause : t.player.play" :aria-label="playing ? t.player.pause : t.player.play" @click="togglePlay">
        {{ playing ? '⏸' : '▶' }}
      </button>
      <button type="button" :title="t.player.stepForward" :aria-label="t.player.stepForward" @click="stepFrames(1)">⏭</button>
      <span class="time" data-testid="time">{{ t.player.timeLabel(fmtTime(currentTime), fmtTime(durationSec)) }}</span>
      <span class="frame">
        {{ hasFrame ? t.player.frameLabel(currentFrameIndex + 1, frames.length) : t.player.noAnalysis }}
      </span>
      <span class="fps">{{ analysisFps }} fps</span>
    </div>

    <div class="timeline">
      <input
        type="range"
        min="0"
        :max="durationSec || 0"
        :step="1 / analysisFps"
        :value="currentTime"
        :aria-label="t.player.scrubber"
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
.tick.dc { background: var(--c-catch); height: 50%; }
.tick.df { background: var(--c-finish); height: 50%; }
.tick.rc { background: var(--c-catch); top: 50%; height: 50%; width: 3px; }
.tick.rf { background: var(--c-finish); top: 50%; height: 50%; width: 3px; }
</style>
