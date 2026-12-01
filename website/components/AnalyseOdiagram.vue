<script setup lang="ts">
// O-diagram (gemiddelde van de gekozen halen): snelheid van handvat, benen, rug en armen tegen de positie van het handvat in de haal.
// Drive boven de nul, recover eronder (zie docs/analyse-algoritmes.md hoofdstuk 16). Data: ODiagram uit lab/src/analysis/strokeMetrics.ts.
import { computed } from 'vue'
import type { ODiagram } from '@lab/analysis'

const props = defineProps<{ od: ODiagram }>()
const t = useStrings().analyse

const W = 720, H = 360
const pad = { l: 52, r: 16, t: 16, b: 44 }
const COLORS = { handle: '#12202e', legs: '#2563eb', trunk: '#e07b00', arms: '#d62728' } as const
const KEYS = ['handle', 'legs', 'trunk', 'arms'] as const
const LABEL = computed(() => ({ handle: t.odHandle, legs: t.shares.legs, trunk: t.shares.trunk, arms: t.shares.arms }))

const range = computed(() => {
  let lo = -0.5, hi = 0.5
  for (const part of [props.od.drive, props.od.recovery]) for (const k of KEYS) for (const v of part[k]) if (v !== null && v !== undefined) { lo = Math.min(lo, v); hi = Math.max(hi, v) }
  const m = (hi - lo) * 0.06
  return { lo: lo - m, hi: hi + m }
})
const x = (i: number, n: number) => pad.l + ((W - pad.l - pad.r) * i) / Math.max(1, n - 1)
const y = (v: number) => pad.t + ((range.value.hi - v) / (range.value.hi - range.value.lo)) * (H - pad.t - pad.b)

function path(curve: (number | null)[]): string {
  let d = ''
  let pen = false
  curve.forEach((v, i) => {
    if (v === null || v === undefined) { pen = false; return }
    d += `${pen ? 'L' : 'M'}${x(i, curve.length).toFixed(1)},${y(v).toFixed(1)}`
    pen = true
  })
  return d
}
const lines = computed(() => KEYS.flatMap((k) => [
  { id: `d-${k}`, d: path(props.od.drive[k]), color: COLORS[k], width: k === 'handle' ? 2.6 : 1.8, dash: undefined as string | undefined },
  { id: `r-${k}`, d: path(props.od.recovery[k]), color: COLORS[k], width: k === 'handle' ? 2.6 : 1.8, dash: '5 3' as string | undefined }
]))
const yTicks = computed(() => {
  const step = 0.5
  const out: number[] = []
  for (let v = Math.ceil(range.value.lo / step) * step; v <= range.value.hi; v += step) out.push(Math.round(v * 10) / 10)
  return out
})
const xTicks = [0, 25, 50, 75, 100]
const n = computed(() => props.od.drive.handle.length)
</script>

<template>
  <figure class="od">
    <svg :viewBox="`0 0 ${W} ${H}`" role="img" :aria-label="t.odAlt" data-testid="odiagram">
      <rect :x="pad.l" :y="pad.t" :width="W - pad.l - pad.r" :height="H - pad.t - pad.b" fill="none" stroke="var(--line)" />
      <g class="grid">
        <template v-for="v in yTicks" :key="v">
          <line :x1="pad.l" :x2="W - pad.r" :y1="y(v)" :y2="y(v)" :stroke="v === 0 ? '#6b7a89' : 'var(--line)'" :stroke-width="v === 0 ? 1.4 : 1" />
          <text :x="pad.l - 8" :y="y(v) + 4" text-anchor="end" class="tick">{{ String(v).replace('.', ',') }}</text>
        </template>
        <template v-for="p in xTicks" :key="p">
          <line :x1="x(p, n)" :x2="x(p, n)" :y1="pad.t" :y2="H - pad.b" stroke="var(--line)" stroke-dasharray="2 4" />
          <text :x="x(p, n)" :y="H - pad.b + 18" text-anchor="middle" class="tick">{{ p }}%</text>
        </template>
      </g>
      <path v-for="l in lines" :key="l.id" :d="l.d" fill="none" :stroke="l.color" :stroke-width="l.width" :stroke-dasharray="l.dash" stroke-linejoin="round" />
      <text :x="pad.l + 6" :y="y(range.hi) + 14" class="lab">{{ t.odDrive }}</text>
      <text :x="pad.l + 6" :y="y(range.lo) - 6" class="lab">{{ t.odRecover }}</text>
      <text :x="pad.l" :y="H - 6" class="lab">{{ t.odCatch }}</text>
      <text :x="W - pad.r" :y="H - 6" text-anchor="end" class="lab">{{ t.odFinish }}</text>
      <text :x="(W + pad.l) / 2" :y="H - 6" text-anchor="middle" class="lab">{{ t.odAxisX }}</text>
      <text :transform="`translate(13 ${(H - pad.b + pad.t) / 2}) rotate(-90)`" text-anchor="middle" class="lab">{{ t.odAxisY }}</text>
    </svg>
    <ul class="legend">
      <li v-for="k in KEYS" :key="k"><i :style="{ background: COLORS[k] }" />{{ LABEL[k] }}</li>
      <li class="muted">{{ t.odDrive }}: lijn &nbsp; {{ t.odRecover }}: gestippeld</li>
    </ul>
  </figure>
</template>

<style scoped>
.od { margin: 0; }
svg { width: 100%; height: auto; background: var(--surface); border: 1px solid var(--line); border-radius: 10px; display: block; }
.tick { font-size: 12px; fill: var(--muted); }
.lab { font-size: 12.5px; fill: var(--text); }
.legend { display: flex; flex-wrap: wrap; gap: 0.3rem 1.2rem; list-style: none; padding: 0; margin: 0.6rem 0 0; font-size: 0.95rem; }
.legend li { display: flex; align-items: center; gap: 0.4rem; }
.legend i { width: 1.4rem; height: 0.28rem; border-radius: 2px; display: inline-block; }
.muted { color: var(--muted); }
</style>
