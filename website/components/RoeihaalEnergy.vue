<script setup lang="ts">
// Legend of the energy colours, the estimate note and the percentages per stroke as text.
import { ENERGY_COLOURS } from '~/lib/roeihaal/start-draw.js'
import type { Energy } from '~/lib/roeihaal/start.js'

const props = defineProps<{ energy: Energy[]; racePower: number; testId: string }>()
const s = useStrings().roeistart.energy
const names = ['aerobic', 'fast', 'lactate'] as const
const rows = computed(() => props.energy.map((e) => {
  const total = e.aerobic + e.fast + e.lactate || 1
  return [...names.map((n) => `${Math.round((e[n] / total) * 100)}%`), `${Math.round(e.left * 100)}%`]
}))
</script>
<template>
  <div class="energy" :data-testid="testId">
    <ul class="legend">
      <li v-for="n in names" :key="n"><span class="swatch" :class="n" :style="{ backgroundColor: ENERGY_COLOURS[n] }" aria-hidden="true" />{{ s.parts[n] }}</li>
    </ul>
    <p>{{ s.estimate(racePower) }}</p>
    <details>
      <summary>{{ s.summary }}</summary>
      <div class="table-wrap">
        <table>
          <thead><tr><th v-for="h in s.head" :key="h" scope="col">{{ h }}</th></tr></thead>
          <tbody><tr v-for="(r, i) in rows" :key="i"><td>{{ i + 1 }}</td><td v-for="(c, j) in r" :key="j">{{ c }}</td></tr></tbody>
        </table>
      </div>
    </details>
  </div>
</template>
<style scoped>
.energy { margin-bottom: 1rem; }
.legend { display: flex; flex-wrap: wrap; gap: 0.25rem 1.25rem; list-style: none; margin: 0 0 0.4rem; padding: 0; font-size: 0.95rem; }
.legend li { display: flex; align-items: center; gap: 0.4rem; margin: 0; }
.swatch { width: 1.1rem; height: 1.1rem; border-radius: 3px; }
.swatch.lactate { background-image: repeating-linear-gradient(45deg, transparent 0 3px, #fff 3px 4.5px); }
p { max-width: 68ch; margin-bottom: 0.25rem; font-size: 0.95rem; color: var(--muted); }
summary { min-height: 44px; display: flex; align-items: center; cursor: pointer; font-weight: 600; color: var(--accent); }
summary::before { content: '▸'; margin-right: 0.4rem; }
details[open] summary::before { content: '▾'; }
table { max-width: 34rem; margin: 0; font-variant-numeric: tabular-nums; }
th, td { padding: 0.25rem 0.6rem; }
th { font-size: 0.9rem; }
@media (max-width: 600px) {
  th, td { font-size: 0.8rem; padding: 0.2rem 0.25rem; }
}
</style>
