<script setup lang="ts">
// The first 20 seconds: what the fast energy store is, and an estimated start plan.
import { PLAN, energySplit, startPlan } from '~/lib/roeihaal/start.js'
import type { Side } from '~/lib/roeihaal/start.js'
import { ENERGY_COLOURS } from '~/lib/roeihaal/start-draw.js'

const props = defineProps<{ config: { boat: string; mass: number; rate: number; lengths: number[]; side: Side } }>()
const strings = useStrings().roeistart
const s = strings.sprint

const seconds = ref(PLAN.seconds.initial)
const power = defineModel<number>('power', { required: true })
const ratio = ref(PLAN.ratio.initial)
const settle = ref(PLAN.settle.initial)

const compute = () => ({
  input: { seconds: seconds.value, power: power.value, settle: settle.value, mass: props.config.mass },
  plan: startPlan({ ...props.config, seconds: seconds.value, power: power.value, ratio: ratio.value, settle: settle.value })
})
// Many simulations per change: wait until a slider rests, so that dragging stays smooth.
const result = shallowRef(compute())
let timer: ReturnType<typeof setTimeout> | undefined
watch([() => props.config, seconds, power, ratio, settle], () => {
  clearTimeout(timer)
  timer = setTimeout(() => { result.value = compute() }, 150)
})
onBeforeUnmount(() => clearTimeout(timer))

const decimal = (v: number, digits = 1) => v.toFixed(digits).replace('.', ',')
const kj = (j: number) => decimal(j / 1000)
const plan = computed(() => result.value.plan)
const advice = computed(() => s.advice(result.value.input.seconds, plan.value.hardStrokes, decimal(plan.value.hardSeconds)))
const settled = computed(() => s.settled(result.value.input.settle, decimal(plan.value.settledSeconds), Math.round(plan.value.settledWatts)))
const used = computed(() => {
  const p = plan.value
  return s.used(kj(p.extra), s.bands[p.band], kj(p.budget.mid), kj(p.budget.low), kj(p.budget.high), result.value.input.mass)
})
const meter = computed(() => {
  const p = plan.value, scale = Math.max(p.extra, p.budget.high) * 1.05, at = (j: number) => `${(j / scale) * 100}%`
  return { fill: at(p.extra), from: at(p.budget.low), width: at(p.budget.high - p.budget.low), label: s.meter(kj(p.extra), kj(p.budget.low), kj(p.budget.high)) }
})
// The hint can lie outside the slider: taking it over keeps it within.
const take = () => {
  seconds.value = Math.min(PLAN.seconds.max, Math.max(PLAN.seconds.min, Math.round(plan.value.fits.mid!.hardSeconds)))
}
const top = computed(() => Math.max(...plan.value.strokes.map((x) => x.watts)))
const energy = computed(() => energySplit(plan.value.strokes, result.value.input.power, result.value.input.mass))
const rows = computed(() => plan.value.strokes.map((x, i) => {
  const e = energy.value[i]!, width = (v: number) => `${(v / top.value) * 100}%`
  return { n: x.n, time: `${decimal(x.time)} s`, watts: Math.round(x.watts), aerobic: width(e.aerobic), fast: width(e.fast), lactate: width(e.lactate) }
}))
const line = computed(() => (result.value.input.power / top.value) * 100)
</script>
<template>
  <section aria-labelledby="h-sprint">
    <h2 id="h-sprint">{{ s.title }}</h2>
    <p>{{ s.store }} <a href="#bron-7">[7]</a> {{ s.empty }} <a href="#bron-8">[8]</a></p>
    <p>{{ s.acid }} <a href="#bron-12">[12]</a></p>
    <p>{{ s.use }} {{ s.elite }} <a href="#bron-10">[10]</a></p>
    <p>{{ s.budget }} {{ s.pacing }} <a href="#bron-11">[11]</a></p>

    <h3>{{ s.planTitle }}</h3>
    <p>{{ s.inputs }}</p>
    <div class="inputs">
      <label><span>{{ s.seconds }} <b>{{ s.secondsValue(seconds) }}</b></span>
        <input v-model.number="seconds" type="range" :min="PLAN.seconds.min" :max="PLAN.seconds.max" :step="PLAN.seconds.step" :aria-label="s.seconds" :aria-valuetext="s.secondsValue(seconds)" /></label>
      <label><span>{{ s.power }} <b>{{ power }} W</b></span>
        <input v-model.number="power" type="range" :min="PLAN.power.min" :max="PLAN.power.max" :step="PLAN.power.step" :aria-label="s.power" :aria-valuetext="`${power} W`" /></label>
      <label><span>{{ s.ratio }} <b>{{ s.ratioValue(decimal(ratio, 2), Math.round(power * ratio)) }}</b></span>
        <input v-model.number="ratio" type="range" :min="PLAN.ratio.min" :max="PLAN.ratio.max" :step="PLAN.ratio.step" :aria-label="s.ratio" :aria-valuetext="s.ratioValue(decimal(ratio, 2), Math.round(power * ratio))" /></label>
      <label><span>{{ s.settle }} <b>{{ s.strokes(settle) }}</b></span>
        <input v-model.number="settle" type="range" :min="PLAN.settle.min" :max="PLAN.settle.max" :step="PLAN.settle.step" :aria-label="s.settle" :aria-valuetext="s.strokes(settle)" /></label>
    </div>
    <div class="outcome" data-testid="plan" aria-live="polite">
      <p class="advice">{{ advice }}</p>
      <p>{{ settled }}</p>
      <p data-testid="plan-store">{{ used }}<template v-if="plan.band === 'above'"> {{ s.above }}</template></p>
      <div class="meter" role="img" :aria-label="meter.label">
        <span class="fill" :style="{ width: meter.fill }" />
        <span class="store" :style="{ left: meter.from, width: meter.width }" />
      </div>
      <p class="small">{{ s.meterLegend }} {{ s.lactate }} <a href="#bron-7">[7]</a></p>
      <p data-testid="plan-hint">{{ plan.fits.mid ? s.hint(decimal(plan.fits.mid.hardSeconds), plan.fits.mid.hardStrokes) : s.hintNone }}
        <button v-if="plan.fits.mid" type="button" class="take" @click="take">{{ s.take }}</button></p>
    </div>
    <p>{{ s.women }} <a href="#bron-9">[9]</a></p>
    <div class="table-wrap">
      <table data-testid="plan-table">
        <caption>{{ s.caption(result.input.power) }}</caption>
        <thead><tr><th v-for="h in s.head" :key="h" scope="col">{{ h }}</th></tr></thead>
        <tbody>
          <tr v-for="r in rows" :key="r.n">
            <td>{{ r.n }}</td>
            <td>{{ r.time }}</td>
            <td class="watts"><span class="value">{{ r.watts }} W</span>
              <span class="track" aria-hidden="true"><span class="bar" :style="{ width: r.aerobic, background: ENERGY_COLOURS.aerobic }" /><span class="bar" :style="{ width: r.fast, background: ENERGY_COLOURS.fast }" /><span class="bar lactate" :style="{ width: r.lactate, backgroundColor: ENERGY_COLOURS.lactate }" /><span class="race" :style="{ left: `${line}%` }" /></span></td>
          </tr>
        </tbody>
      </table>
    </div>
    <p>{{ strings.energy.planSettings }}</p>
    <RoeihaalEnergy :energy="energy" :race-power="result.input.power" test-id="energy-plan" />
    <p>{{ s.standstill }}</p>
  </section>
</template>
<style scoped>
section { padding: 1.5rem 0 0.5rem; }
p { max-width: 68ch; }
h3 { margin-top: 1rem; }
.inputs { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 17rem), 1fr)); gap: 0.25rem 1rem; margin-bottom: 0.75rem; }
.inputs label { display: grid; min-width: 0; align-content: space-between; font-size: 0.95rem; color: var(--muted); }
.inputs b { color: var(--text); }
input { width: 100%; min-height: 44px; margin: 0; accent-color: var(--accent); }
.outcome { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); padding: 0.8rem 1rem 0; margin-bottom: 1rem; }
.advice { font-weight: 700; font-size: 1.15rem; color: var(--navy); }
.small { font-size: 0.9rem; color: var(--muted); }
.meter { position: relative; height: 1.2rem; max-width: 34rem; margin-bottom: 0.6rem; border: 1px solid var(--line); background: var(--bg); }
.fill { position: absolute; inset: 0 auto 0 0; background: var(--accent); }
.store { position: absolute; top: -0.25rem; bottom: -0.25rem; border: 2px solid var(--text); background: repeating-linear-gradient(45deg, transparent 0 4px, rgba(18, 32, 46, 0.35) 4px 6px); }
.take { font: inherit; font-size: 0.95rem; font-weight: 600; min-height: 44px; padding: 0 0.9rem; border: 2px solid var(--accent); border-radius: 8px; background: var(--surface); color: var(--text); cursor: pointer; }
table { max-width: 34rem; margin: 0 0 1rem; font-variant-numeric: tabular-nums; }
caption { text-align: left; margin-bottom: 0.4rem; }
th, td { padding: 0.25rem 0.6rem; }
td { white-space: nowrap; }
.watts { width: 100%; }
.value { display: inline-block; min-width: 3.8rem; }
.track { position: relative; display: inline-flex; vertical-align: middle; width: calc(100% - 4.2rem); height: 0.9rem; }
.bar { display: block; height: 100%; box-shadow: inset -1px 0 #fff; }
.lactate { background-image: repeating-linear-gradient(45deg, transparent 0 3px, #fff 3px 4.5px); }
.race { position: absolute; top: -0.2rem; bottom: -0.2rem; border-left: 3px solid var(--text); }
@media (max-width: 600px) {
  th, td { font-size: 0.85rem; padding: 0.2rem 0.3rem; }
}
</style>
