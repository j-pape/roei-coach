<script setup lang="ts">
// Minimale weergave van drone-resultaten (fase 5b): laad een JSON uit `node eval/drone-run.mjs` en toon riemhoeken (Kleshnev: 0 = loodrecht,
// negatief = naar de boeg) en catch/finish/arc per riem. Alleen voor het lab; de echte app-flow staat in docs/fase-5b-drone.md.
import { computed, ref } from 'vue'
import { anglePath, oarRows, type DroneJson } from '../drone/summary'
import { DRONE_HEADING_LABEL, DRONE_HELP_NL } from '../drone/precheck'

const data = ref<DroneJson | null>(null)
const error = ref('')
const W = 560, H = 160
const COL = ['#e03131', '#1c7ed6', '#2f9e44', '#f08c00', '#9c36b5', '#0ca678', '#e8590c', '#495057']

async function onFile(e: Event) {
  const f = (e.target as HTMLInputElement).files?.[0]
  if (!f) return
  try {
    const j = JSON.parse(await f.text())
    if (!Array.isArray(j.oars) || typeof j.fps !== 'number') throw new Error('geen drone-resultaat')
    data.value = j; error.value = ''
  } catch (err) { error.value = String(err instanceof Error ? err.message : err) }
}
const rows = computed(() => (data.value ? oarRows(data.value) : []))
const paths = computed(() => (data.value ? data.value.oars.map((o) => anglePath(o.angleDeg, W, H)) : []))
const f0 = (x: number | null) => (x === null ? '-' : '≈' + x.toFixed(0) + '°')
const level = computed(() => data.value?.precheck?.level ?? 'onzeker')
</script>

<template>
  <section class="panel" data-testid="drone-panel">
    <h2>Bovenaanzicht (drone)</h2>
    <label class="file">Resultaat laden (JSON): <input type="file" accept="application/json,.json" @change="onFile" data-testid="drone-json" /></label>
    <p v-if="error" class="msg err">{{ error }}</p>
    <details><summary>Opnamehandleiding (bovenaanzicht, experimenteel)</summary><ul><li v-for="h in DRONE_HELP_NL" :key="h">{{ h }}</li></ul></details>
    <template v-if="data && level === 'ploeg'"><p class="msg" data-testid="drone-crew">{{ data.precheck?.reasons[0] }}</p></template>
    <template v-else-if="data && level === 'onzeker'">
      <p class="msg err" data-testid="drone-uncertain">Onzeker: de hoeken worden niet getoond.</p>
      <ul><li v-for="r in data.precheck?.reasons ?? ['geen voorcontrole in dit bestand']" :key="r">{{ r }}</li></ul>
    </template>
    <template v-else-if="data">
      <p>Slagfrequentie: <strong>{{ data.spm === null ? 'onzeker' : data.spm.toFixed(1) + ' spm' }}</strong>
        </p>
      <p v-if="data.heading">{{ DRONE_HEADING_LABEL }}: sd {{ data.heading.sdDeg.toFixed(1) }}° (bereik {{ data.heading.p2pDeg.toFixed(0) }}°)</p>
      <svg :viewBox="`0 0 ${W} ${H}`" width="100%" role="img" aria-label="Riemhoek over de tijd">
        <line x1="0" :x2="W" :y1="H / 2" :y2="H / 2" stroke="#aaa" stroke-dasharray="3 3" />
        <path v-for="(p, i) in paths" :key="i" :d="p" fill="none" :stroke="COL[i % COL.length]" stroke-width="1.5" />
      </svg>
      <table>
        <thead><tr><th>Plaats</th><th>Kant</th><th>Halen</th><th>Catch</th><th>Finish</th><th>Boog</th></tr></thead>
        <tbody>
          <tr v-for="r in rows" :key="r.seat + r.sideLabel">
            <td>{{ r.seat }}</td><td>{{ r.sideLabel }}</td><td>{{ r.strokes }}</td><td>{{ f0(r.catchDeg) }}</td><td>{{ f0(r.finishDeg) }}</td><td>{{ f0(r.arcDeg) }}</td>
          </tr>
        </tbody>
      </table>
    </template>
  </section>
</template>
