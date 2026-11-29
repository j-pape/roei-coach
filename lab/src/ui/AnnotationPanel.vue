<script setup lang="ts">
import { computed } from 'vue'
import { t } from '../i18n'
import { fmt, fmtTime } from './format'
import {
  addAnnotation,
  annotations,
  canUndo,
  clearAnnotations,
  clearSaved,
  comparison,
  currentTime,
  removeAnnotation,
  seek,
  undoAnnotation,
} from './store'

const counts = computed(() => ({
  c: annotations.value.filter((a) => a.type === 'catch').length,
  f: annotations.value.filter((a) => a.type === 'finish').length,
}))
const cmp = computed(() => comparison.value)
const ms = (v: number | null) => (v === null ? t.compare.notAvailable : fmt(v, 0))
</script>

<template>
  <section class="panel" data-testid="annotations">
    <h2>{{ t.annotations.title }}</h2>
    <div class="actions">
      <button type="button" data-testid="mark-catch" @click="addAnnotation('catch', currentTime)">{{ t.annotations.markCatch }}</button>
      <button type="button" data-testid="mark-finish" @click="addAnnotation('finish', currentTime)">{{ t.annotations.markFinish }}</button>
      <button type="button" :disabled="!canUndo" @click="undoAnnotation">{{ t.annotations.undo }}</button>
      <button type="button" :disabled="annotations.length === 0" @click="clearAnnotations">{{ t.annotations.clearAll }}</button>
      <button type="button" data-testid="clear-saved" @click="clearSaved">{{ t.annotations.clearSaved }}</button>
    </div>
    <p class="muted small">{{ t.annotations.autosaveNote }}</p>
    <p v-if="annotations.length === 0" class="muted">{{ t.annotations.empty }}</p>
    <template v-else>
      <p>{{ t.annotations.count(counts.c, counts.f) }}</p>
      <ul class="list" data-testid="annotation-list">
        <li v-for="(a, i) in annotations" :key="i">
          <button type="button" class="link" @click="seek(a.timeSec)">
            <span :class="['dot', a.type]" /> {{ a.type === 'catch' ? t.annotations.catch : t.annotations.finish }} {{ fmtTime(a.timeSec) }}
          </button>
          <button type="button" class="x" :aria-label="t.annotations.remove" @click="removeAnnotation(a)">×</button>
        </li>
      </ul>
    </template>

    <h2>{{ t.compare.title }}</h2>
    <p v-if="annotations.length === 0" class="muted">{{ t.compare.empty }}</p>
    <template v-else>
      <p v-if="cmp.matches.length > 0" data-testid="compare-summary">
        {{ t.compare.meanCatch(ms(cmp.meanAbsDiffMs.catch)) }}<br />
        {{ t.compare.meanFinish(ms(cmp.meanAbsDiffMs.finish)) }}<br />
        {{ t.compare.spmError(cmp.meanAbsSpmError === null ? t.compare.notAvailable : fmt(cmp.meanAbsSpmError, 2)) }}
      </p>
      <p v-if="cmp.missedReference.length > 0">{{ t.compare.missed(cmp.missedReference.length) }}</p>
      <p v-if="cmp.extraDetectedCount > 0" class="muted">{{ t.compare.extra(cmp.extraDetectedCount) }}</p>
      <div class="scroll" v-if="cmp.matches.length > 0">
        <table>
          <thead>
            <tr><th>{{ t.compare.colType }}</th><th>{{ t.compare.colReference }}</th><th>{{ t.compare.colDetected }}</th><th>{{ t.compare.colDiff }}</th></tr>
          </thead>
          <tbody>
            <tr v-for="(m, i) in cmp.matches" :key="i">
              <td>{{ m.type === 'catch' ? t.annotations.catch : t.annotations.finish }}</td>
              <td>{{ fmt(m.referenceTimeSec, 3) }}</td>
              <td>{{ fmt(m.detectedTimeSec, 3) }}</td>
              <td>{{ fmt(m.diffMs, 0) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <template v-if="cmp.spm.length > 0">
        <h3>{{ t.compare.spmTitle }}</h3>
        <div class="scroll">
          <table>
            <thead>
              <tr><th>{{ t.compare.colReference }}</th><th>{{ t.compare.colRefSpm }}</th><th>{{ t.compare.colDetSpm }}</th><th>{{ t.compare.colSpmErr }}</th></tr>
            </thead>
            <tbody>
              <tr v-for="(s, i) in cmp.spm" :key="i">
                <td>{{ fmt(s.referenceCatchTimeSec, 2) }}</td>
                <td>{{ fmt(s.referenceSpm, 1) }}</td>
                <td>{{ fmt(s.detectedSpm, 1) }}</td>
                <td>{{ fmt(s.error, 2) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </template>
  </section>
</template>

<style scoped>
.actions { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 8px; }
.list { list-style: none; padding: 0; margin: 0; max-height: 200px; overflow: auto; }
.list li { display: flex; align-items: center; gap: 4px; }
.link { background: none; border: none; padding: 2px 4px; color: inherit; cursor: pointer; text-align: left; }
.x { border: none; background: none; cursor: pointer; color: var(--muted); font-size: 1.1rem; }
.dot { display: inline-block; width: 10px; height: 10px; border-radius: 50%; }
.dot.catch { background: var(--c-catch); }
.dot.finish { background: var(--c-finish); }
.scroll { max-height: 240px; overflow: auto; }
h3 { font-size: 0.95rem; margin: 8px 0 4px; }
</style>
