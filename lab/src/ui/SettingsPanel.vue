<script setup lang="ts">
import { t } from '../i18n'
import {
  analysisFps,
  clearRange,
  rangeEnd,
  rangeStart,
  roi,
  roiDrawing,
  footTap,
  footTapping,
  roiFollow,
  roiLongSide,
  runningMode,
  setRangeEnd,
  setRangeStart,
  timing,
  cameraView,
  cancelAnalysis,
  delegate,
  minConfidence,
  hasAnalysis,
  modelName,
  hullEnabled,
  overlay,
  params,
  progress,
  resetParams,
  runAnalysis,
  status,
  statusMessage,
  videoUrl,
} from './store'
import { computed } from 'vue'
import { fmt, fmtTime } from './format'

const busy = computed(() => status.value === 'loadingModel' || status.value === 'running')
const pct = computed(() => (progress.total > 0 ? Math.round((progress.done / progress.total) * 100) : 0))
</script>

<template>
  <section class="panel" data-testid="settings">
    <h2>{{ t.analysis.title }}</h2>
    <div class="grid">
      <label>{{ t.analysis.model }}
        <select v-model="modelName" :disabled="busy" data-testid="model">
          <option value="full">{{ t.analysis.modelFull }}</option>
          <option value="heavy">{{ t.analysis.modelHeavy }}</option>
        </select>
      </label>
      <label>{{ t.analysis.fps }}
        <input v-model.number="analysisFps" type="number" min="1" max="60" step="1" :disabled="busy" data-testid="fps" />
      </label>
      <label>{{ t.analysis.cameraView }}
        <select v-model="cameraView" data-testid="camera-view">
          <option value="side">{{ t.analysis.cameraSide }}</option>
          <option value="top">{{ t.analysis.cameraTop }}</option>
        </select>
      </label>
      <label>{{ t.analysis.delegate }}
        <select v-model="delegate" :disabled="busy" data-testid="delegate">
          <option value="CPU">{{ t.analysis.delegateCpu }}</option>
          <option value="GPU">{{ t.analysis.delegateGpu }}</option>
        </select>
      </label>
    </div>
    <fieldset>
      <legend>{{ t.roi.title }}</legend>
      <p class="muted small">{{ t.roi.hint }}</p>
      <div class="actions">
        <button type="button" :class="{ primary: roiDrawing }" :disabled="!videoUrl || busy" data-testid="roi-draw" @click="roiDrawing = !roiDrawing">
          {{ roiDrawing ? t.roi.drawing : t.roi.draw }}
        </button>
        <button type="button" :disabled="!roi || busy" data-testid="roi-clear" @click="roi = null">{{ t.roi.clear }}</button>
      </div>
      <p class="small" data-testid="roi-info">
        {{ roi ? t.roi.set(fmt(roi.x, 3), fmt(roi.y, 3), fmt(roi.w, 3), fmt(roi.h, 3)) : t.roi.none }}
      </p>
      <p class="muted small">{{ t.roi.footHint }}</p>
      <div class="actions">
        <button type="button" :class="{ primary: footTapping }" :disabled="!videoUrl || busy" data-testid="foot-tap" @click="footTapping = !footTapping">
          {{ footTapping ? t.roi.footTapping : t.roi.footTap }}
        </button>
        <button type="button" :disabled="!footTap || busy" data-testid="foot-clear" @click="footTap = null">{{ t.roi.footClear }}</button>
      </div>
      <p class="small" data-testid="foot-info">{{ footTap ? t.roi.footSet(fmt(footTap.x, 3), fmt(footTap.y, 3)) : t.roi.footNone }}</p>
      <label class="check"><input v-model="roiFollow" type="checkbox" :disabled="busy" /> {{ t.roi.follow }}</label>
      <label>{{ t.roi.longSide }} <input v-model.number="roiLongSide" type="number" min="128" max="1024" step="64" :disabled="busy" /></label>
    </fieldset>

    <fieldset>
      <legend>{{ t.range.title }}</legend>
      <div class="actions">
        <button type="button" :disabled="!videoUrl || busy" data-testid="range-start" @click="setRangeStart">{{ t.range.start }}</button>
        <button type="button" :disabled="!videoUrl || busy" data-testid="range-end" @click="setRangeEnd">{{ t.range.end }}</button>
        <button type="button" :disabled="rangeStart === null && rangeEnd === null" @click="clearRange">{{ t.range.clear }}</button>
      </div>
      <p class="small" data-testid="range-info">
        {{ rangeStart !== null || rangeEnd !== null ? t.range.value(fmtTime(rangeStart ?? 0), rangeEnd === null ? '…' : fmtTime(rangeEnd)) : t.range.whole }}
      </p>
    </fieldset>

    <div class="actions">
      <button v-if="!busy" type="button" class="primary" :disabled="!videoUrl" data-testid="run" @click="runAnalysis">
        {{ hasAnalysis ? t.analysis.rerun : t.analysis.run }}
      </button>
      <button v-else type="button" data-testid="cancel" @click="cancelAnalysis">{{ t.analysis.cancel }}</button>
    </div>
    <progress v-if="busy" :value="pct" max="100" data-testid="progress" />
    <p class="status" role="status" data-testid="status" :data-state="status">{{ statusMessage }}</p>
    <p v-if="timing" class="muted small" data-testid="timing">
      {{ t.timing.summary(timing.frames, timing.withMediaTime, timing.duplicates, fmt(timing.maxAbsDriftSec * 1000, 1)) }}
    </p>
    <p v-if="hasAnalysis" class="muted small">{{ t.analysis.reusedNote }}</p>

    <details>
      <summary>{{ t.settings.title }}</summary>
      <fieldset>
        <legend>{{ t.settings.overlay }}</legend>
        <label class="check"><input v-model="overlay.both" type="checkbox" /> {{ t.settings.showBoth }}</label>
        <label class="check"><input v-model="overlay.raw" type="checkbox" /> {{ t.settings.showRaw }}</label>
        <label class="check"><input v-model="overlay.hideLow" type="checkbox" /> {{ t.settings.hideLow }}</label>
        <label>{{ t.settings.legs }}
          <select v-model="overlay.legs" data-testid="legs-mode">
            <option value="constrained">{{ t.settings.legsConstrained }}</option>
            <option value="detected">{{ t.settings.legsDetected }}</option>
          </select>
        </label>
        <label>{{ t.settings.framing }}
          <select v-model="overlay.framing" data-testid="framing">
            <option value="rower">{{ t.settings.framingRower }}</option>
            <option value="wide">{{ t.settings.framingWide }}</option>
          </select>
        </label>
        <label>{{ t.settings.inset }}
          <select v-model="overlay.inset" data-testid="inset-pos">
            <option value="bottom-left">{{ t.settings.insetLeft }}</option>
            <option value="bottom-right">{{ t.settings.insetRight }}</option>
            <option value="off">{{ t.settings.insetOff }}</option>
          </select>
        </label>
        <label>{{ t.settings.thickness }}
          <select v-model="overlay.thickness" data-testid="thickness">
            <option value="fine">{{ t.settings.thicknessFine }}</option>
            <option value="normal">{{ t.settings.thicknessNormal }}</option>
            <option value="thick">{{ t.settings.thicknessThick }}</option>
          </select>
        </label>
      </fieldset>
      <fieldset>
        <label>{{ t.settings.minConfidence }} <input v-model.number="minConfidence" type="number" min="0.05" max="0.95" step="0.05" :disabled="busy" data-testid="min-confidence" /></label>
        <label>{{ t.settings.runningMode }}
          <select v-model="runningMode" :disabled="busy" data-testid="running-mode">
            <option value="VIDEO">{{ t.settings.modeVideo }}</option>
            <option value="IMAGE">{{ t.settings.modeImage }}</option>
          </select>
        </label>
      </fieldset>
      <fieldset>
        <legend>{{ t.settings.smoothing }}</legend>
        <label>{{ t.settings.minCutoff }} <input v-model.number="params.smoothing.minCutoffHz" type="number" min="0.05" step="0.1" /></label>
        <label>{{ t.settings.beta }} <input v-model.number="params.smoothing.beta" type="number" min="0" step="1" /></label>
        <label>{{ t.settings.dCutoff }} <input v-model.number="params.smoothing.dCutoffHz" type="number" min="0.05" step="0.1" /></label>
      </fieldset>
      <fieldset>
        <legend>{{ t.settings.signals }}</legend>
        <label>{{ t.settings.minVisibility }} <input v-model.number="params.signals.minVisibility" type="number" min="0" max="1" step="0.05" /></label>
        <label>{{ t.settings.side }}
          <select v-model="params.signals.side">
            <option value="auto">{{ t.settings.sideAuto }}</option>
            <option value="left">{{ t.settings.sideLeft }}</option>
            <option value="right">{{ t.settings.sideRight }}</option>
          </select>
        </label>
      </fieldset>
      <fieldset>
        <legend>{{ t.settings.boat }}</legend>
        <label class="check"><input v-model="hullEnabled" type="checkbox" data-testid="hull-enabled" /> {{ t.settings.hullEnabled }}</label>
        <label>{{ t.settings.boatSigma }} <input v-model.number="params.boat.smoothingSigmaSec" type="number" min="0" max="2" step="0.05" data-testid="boat-sigma" /></label>
      </fieldset>
      <fieldset>
        <legend>{{ t.settings.strokes }}</legend>
        <label>{{ t.settings.method }}
          <select v-model="params.strokes.method" data-testid="stroke-method">
            <option value="hand">{{ t.settings.methodHand }}</option>
            <option value="cycle">{{ t.settings.methodCycle }}</option>
          </select>
        </label>
        <label>{{ t.settings.catchOffset }} <input v-model.number="params.strokes.cycle.catchOffsetSec" type="number" step="0.01" /></label>
        <label>{{ t.settings.sigma }} <input v-model.number="params.strokes.smoothingSigmaSec" type="number" min="0" step="0.01" /></label>
        <label>{{ t.settings.prominenceFraction }} <input v-model.number="params.strokes.prominenceFraction" type="number" min="0.05" max="0.9" step="0.05" /></label>
        <label>{{ t.settings.minProminence }} <input v-model.number="params.strokes.minProminence" type="number" min="0" step="0.05" /></label>
        <label>{{ t.settings.minStroke }} <input v-model.number="params.strokes.minStrokeSec" type="number" min="0.2" step="0.1" /></label>
        <label>{{ t.settings.maxStroke }} <input v-model.number="params.strokes.maxStrokeSec" type="number" min="1" step="0.5" /></label>
        <label>{{ t.settings.rolling }} <input v-model.number="params.strokes.rollingStrokes" type="number" min="1" max="10" step="1" /></label>
      </fieldset>
      <button type="button" @click="resetParams">{{ t.settings.reset }}</button>
    </details>
  </section>
</template>

<style scoped>
.grid { display: grid; gap: 8px; }
label { display: flex; flex-direction: column; gap: 2px; font-size: 0.9rem; }
label.check { flex-direction: row; align-items: center; gap: 6px; }
fieldset { border: 1px solid var(--border); border-radius: 6px; margin: 8px 0; display: grid; gap: 6px; }
.actions { margin: 8px 0; }
progress { width: 100%; }
.status { margin: 4px 0; min-height: 1.4em; }
.small { font-size: 0.8rem; }
</style>
