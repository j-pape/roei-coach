<script setup lang="ts">
import { t } from '../i18n'
import {
  analysisFps,
  cameraView,
  cancelAnalysis,
  delegate,
  hasAnalysis,
  modelName,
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
    <div class="actions">
      <button v-if="!busy" type="button" class="primary" :disabled="!videoUrl" data-testid="run" @click="runAnalysis">
        {{ hasAnalysis ? t.analysis.rerun : t.analysis.run }}
      </button>
      <button v-else type="button" data-testid="cancel" @click="cancelAnalysis">{{ t.analysis.cancel }}</button>
    </div>
    <progress v-if="busy" :value="pct" max="100" data-testid="progress" />
    <p class="status" role="status" data-testid="status" :data-state="status">{{ statusMessage }}</p>
    <p v-if="hasAnalysis" class="muted small">{{ t.analysis.reusedNote }}</p>

    <details>
      <summary>{{ t.settings.title }}</summary>
      <fieldset>
        <legend>{{ t.settings.overlay }}</legend>
        <label class="check"><input v-model="overlay.both" type="checkbox" /> {{ t.settings.showBoth }}</label>
        <label class="check"><input v-model="overlay.raw" type="checkbox" /> {{ t.settings.showRaw }}</label>
        <label class="check"><input v-model="overlay.hideLow" type="checkbox" /> {{ t.settings.hideLow }}</label>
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
        <legend>{{ t.settings.strokes }}</legend>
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
