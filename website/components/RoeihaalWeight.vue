<script setup lang="ts">
// Light or heavy rower: the chosen start for several rower weights.
import { POWER_SCALES, weightRows } from '~/lib/roeihaal/start.js'
import type { ScaleId, WeightRow } from '~/lib/roeihaal/start.js'

const props = defineProps<{ config: Parameters<typeof weightRows>[0]; power: number }>()
const s = useStrings().roeistart.weight

const scale = ref<ScaleId>('between')
const compute = () => ({
  scale: scale.value,
  rows: weightRows(props.config, props.power, POWER_SCALES.find((x) => x.id === scale.value)!.exponent)
})
// Five simulations per change: wait until a slider rests, so that dragging stays smooth.
const table = shallowRef(compute())
let timer: ReturnType<typeof setTimeout> | undefined
watch([() => props.config, () => props.power, scale], () => {
  clearTimeout(timer)
  timer = setTimeout(() => { table.value = compute() }, 150)
})
onBeforeUnmount(() => clearTimeout(timer))

const decimal = (v: number, digits: number) => v.toFixed(digits).replace('.', ',')
const split = (speed: number) => {
  const tenths = Math.round(5000 / speed)
  return `${Math.floor(tenths / 600)}:${decimal((tenths % 600) / 10, 1).padStart(4, '0')}`
}
const rows = computed(() => table.value.rows.map((r) => [s.kg(r.mass), `${Math.round(r.watts)} W`, `${decimal(r.t10, 2)} s`, `${decimal(r.t100, 1)} s`, split(r.speed)]))

// Every sentence follows from the numbers, so it holds for every boat and setting.
const conclusions = computed(() => {
  const all = table.value.rows
  const light = all[0]!, heavy = all[all.length - 1]!
  const measures: [string, (r: WeightRow) => number, number, number][] = [
    [s.at10, (r) => r.t10, .05, 2],
    [s.at100, (r) => r.t100, .1, 1],
    [s.atSpeed, (r) => 500 / r.speed, .5, 1]
  ]
  const winners: (number | undefined)[] = []
  const lines = measures.map(([where, value, small, digits]) => {
    const sorted = [...all].sort((a, b) => value(a) - value(b)), best = sorted[0]!, worst = sorted[sorted.length - 1]!
    const diff = value(worst) - value(best)
    winners.push(diff < small ? undefined : best.mass)
    return diff < small ? s.equal(where) : s.faster(where, best.mass, decimal(diff, digits), worst.mass)
  })
  const [start, , speed] = winners
  if (winners.every((w) => w === light.mass)) lines.push(s.lightEverywhere)
  else if (winners.every((w) => w === heavy.mass)) lines.push(s.heavyEverywhere)
  else if (start === light.mass && speed === heavy.mass) lines.push(s.lightFirst)
  else if (start === heavy.mass && speed === light.mass) lines.push(s.heavyFirst)
  return lines
})
</script>
<template>
  <section aria-labelledby="h-weight">
    <h2 id="h-weight">{{ s.title }}</h2>
    <p>{{ s.text(power) }}</p>
    <div class="seg" role="group" :aria-label="s.group">
      <button v-for="x in POWER_SCALES" :key="x.id" type="button" :aria-pressed="x.id === scale" @click="scale = x.id">{{ s.scales[x.id] }}</button>
    </div>
    <p>{{ s.explain[scale] }}</p>
    <div class="table-wrap">
      <table data-testid="weight-table">
        <thead><tr><th v-for="h in s.head" :key="h" scope="col">{{ h }}</th></tr></thead>
        <tbody><tr v-for="r in rows" :key="r[0]"><td v-for="(c, i) in r" :key="i">{{ c }}</td></tr></tbody>
      </table>
    </div>
    <ul data-testid="weight-conclusions" aria-live="polite"><li v-for="c in conclusions" :key="c">{{ c }}</li></ul>
    <p>{{ s.note }}</p>
  </section>
</template>
<style scoped src="../assets/controlbar.css"></style>
<style scoped>
section { padding: 1.5rem 0 0.5rem; }
p, ul { max-width: 68ch; }
ul { padding-left: 1.3rem; }
.seg { max-width: 34rem; margin-bottom: 0.75rem; }
.seg button { flex: 1 1 0; min-width: 0; line-height: 1.2; }
table { max-width: 34rem; margin: 0 0 1rem; font-variant-numeric: tabular-nums; }
th, td { padding: 0.4rem 0.7rem; }
td { white-space: nowrap; }
@media (max-width: 600px) {
  th, td { font-size: 0.85rem; padding: 0.35rem 0.25rem; }
  .seg button { font-size: 0.9rem; padding: 0.25rem; }
}
</style>
