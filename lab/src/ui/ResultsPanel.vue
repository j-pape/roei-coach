<script setup lang="ts">
import { computed } from 'vue'
import { t } from '../i18n'
import { fmt } from './format'
import { seek, strokes, trackInfo } from './store'

const avgSpm = computed(() => {
  const s = strokes.value.strokes
  if (s.length === 0) return 0
  return s.reduce((a, b) => a + b.spm, 0) / s.length
})
</script>

<template>
  <section class="panel" data-testid="results">
    <h2>{{ t.info.title }}</h2>
    <p v-if="!trackInfo" class="muted">{{ t.info.none }}</p>
    <dl v-else class="info">
      <dt>{{ t.info.side }}</dt>
      <dd>
        {{ trackInfo.side === 'left' ? t.info.sideLeft : t.info.sideRight }}
        <span class="muted">({{ t.info.visibility(fmt(trackInfo.sideScores.left), fmt(trackInfo.sideScores.right)) }})</span>
      </dd>
      <dt>{{ t.info.direction }}</dt>
      <dd>
        {{ trackInfo.direction === 1 ? t.info.dirRight : t.info.dirLeft }}
        <span class="muted">({{ t.info.confidence(fmt(trackInfo.directionConfidence)) }})</span>
      </dd>
    </dl>

    <h2>{{ t.strokes.title }}</h2>
    <p v-if="strokes.strokes.length === 0" class="muted">{{ t.strokes.empty }}</p>
    <template v-else>
      <p>{{ t.strokes.summary(strokes.strokes.length, fmt(avgSpm, 1)) }}</p>
      <div class="scroll">
        <table data-testid="stroke-table">
          <thead>
            <tr>
              <th>{{ t.strokes.colNr }}</th><th>{{ t.strokes.colCatch }}</th><th>{{ t.strokes.colFinish }}</th>
              <th>{{ t.strokes.colDuration }}</th><th>{{ t.strokes.colDrive }}</th><th>{{ t.strokes.colRecovery }}</th>
              <th>{{ t.strokes.colSpm }}</th><th>{{ t.strokes.colRolling }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="s in strokes.strokes" :key="s.index" class="click" @click="seek(s.catchTimeSec)">
              <td>{{ s.index + 1 }}</td>
              <td>{{ fmt(s.catchTimeSec, 2) }}</td>
              <td>{{ fmt(s.finishTimeSec, 2) }}</td>
              <td>{{ fmt(s.durationSec, 2) }}</td>
              <td>{{ fmt(s.driveDurationSec, 2) }}</td>
              <td>{{ fmt(s.recoveryDurationSec, 2) }}</td>
              <td>{{ fmt(s.spm, 1) }}</td>
              <td>{{ fmt(s.rollingSpm, 1) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
  </section>
</template>

<style scoped>
.info { display: grid; grid-template-columns: auto 1fr; gap: 2px 12px; margin: 0 0 8px; }
.info dt { color: var(--muted); }
.info dd { margin: 0; }
.scroll { max-height: 280px; overflow: auto; }
tr.click { cursor: pointer; }
</style>
