<script setup lang="ts">
// "How it feels in your legs" (handle force as squat weight) and the training proposal of the start page.
import { MOVING_BODY, squatKg } from '~/lib/roeihaal/start.js'
import type { Stroke } from '~/lib/roeihaal/start.js'

const props = defineProps<{ strokes: Stroke[]; atSpeed: Stroke; mass: number }>()
const s = useStrings().roeistart
const f = s.feel
const tr = s.training

const TABLE = [600, 700, 800, 900, 1000, 1100, 1200]
// Middle value rounded to 5 kg; nothing on the bar if that is not above zero.
function squat(force: number) {
  const { kg, low, high } = squatKg(force, props.mass)
  const middle = Math.round(kg / 5) * 5
  return {
    middle: middle > 0 ? middle : 0,
    range: Math.round(high) > 0 ? f.range(Math.max(0, Math.round(low)), Math.round(high)) : ''
  }
}

const current = computed(() => Math.round(props.atSpeed.peakForce))
const nearest = computed(() => TABLE.reduce((a, b) => (Math.abs(b - current.value) < Math.abs(a - current.value) ? b : a)))
const table = computed(() => TABLE.map((force) => ({ force, on: force === nearest.value, ...squat(force) })))

const time = (v: number) => s.units.seconds(v.toFixed(1).replace('.', ','))
const list = computed(() => [...props.strokes.map((x) => ({ name: f.stroke(x.n), x })), { name: f.atSpeed, x: props.atSpeed }].map(({ name, x }) => {
  const q = squat(x.peakForce)
  return { name, kilos: q.middle ? f.about(q.middle) : f.ownWeight, up: f.up(time(x.driveTime)), detail: f.detail(Math.round(x.peakForce), q.range) }
}))
</script>
<template>
  <section class="feel" aria-labelledby="h-feel">
    <h2 id="h-feel">{{ f.title }}</h2>
    <p>{{ f.intro }}</p>
    <p>{{ f.method }} <a href="#bron-3">[3]</a></p>
    <p class="safety" data-testid="safety">{{ f.safety }}</p>
    <div class="table-wrap">
      <table data-testid="squat-table">
        <caption>{{ f.caption(mass) }}</caption>
        <thead><tr><th v-for="h in f.head" :key="h" scope="col">{{ h }}</th></tr></thead>
        <tbody>
          <tr v-for="r in table" :key="r.force" :class="{ on: r.on }">
            <th scope="row">{{ f.newton(r.force) }} <span v-if="r.on" class="mark">{{ f.nearest(current) }}</span></th>
            <td><b v-if="r.middle">{{ f.kilos(r.middle) }}</b><template v-else>{{ f.ownWeight }}</template></td>
            <td>{{ r.range }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <p>{{ f.body(Math.round(MOVING_BODY * mass)) }}</p>
    <h3>{{ f.listTitle }}</h3>
    <ul class="list" data-testid="squat-list">
      <li v-for="i in list" :key="i.name"><b>{{ i.name }}: {{ i.kilos }}, {{ i.up }}</b> <span>({{ i.detail }})</span></li>
    </ul>
    <p>{{ f.longer }}</p>
  </section>

  <section class="training" aria-labelledby="h-training">
    <h2 id="h-training">{{ tr.title }}</h2>
    <p>{{ tr.intro }} <a href="#bron-5">[5]</a></p>
    <h3>{{ tr.barTitle }}</h3>
    <ul><li v-for="p in tr.bar" :key="p">{{ p }}</li></ul>
    <h3>{{ tr.ergoTitle }}</h3>
    <p>{{ tr.ergo }} <a href="#bron-6">[6]</a> {{ tr.ergoStrength }} <a href="#bron-4">[4]</a></p>
    <h3>{{ tr.waterTitle }}</h3>
    <p>{{ tr.water }}</p>
    <h3>{{ tr.strengthTitle }}</h3>
    <p>{{ tr.strength }}</p>
    <p>{{ tr.duration }}</p>
    <h3>{{ tr.fastTitle }}</h3>
    <ul>
      <li>{{ tr.fastSprints }} <a href="#bron-13">[13]</a></li>
      <li>{{ tr.fastPlan }}</li>
    </ul>
    <p>{{ tr.fastWarmup }}</p>
    <p class="safety">{{ tr.fastSafety }}</p>
  </section>
</template>
<style scoped>
section { padding: 1.5rem 0 0.5rem; }
p, ul { max-width: 68ch; }
ul { padding-left: 1.3rem; }
li { margin-bottom: 0.5rem; }
li span { color: var(--muted); }
h3 { margin-top: 1rem; }
.safety { background: var(--warn-bg); color: var(--warn-ink); border: 2px solid var(--warn-ink); border-radius: var(--radius); padding: 0.7rem 1rem; }
table { max-width: 34rem; margin: 0 0 1rem; font-variant-numeric: tabular-nums; }
caption { text-align: left; font-weight: 700; color: var(--navy); margin-bottom: 0.4rem; }
th, td { padding: 0.4rem 0.7rem; }
td { white-space: nowrap; }
thead th { font-size: 0.95rem; }
tbody th { background: none; color: var(--text); font-weight: 400; }
tr.on th, tr.on td { background: #e3f1ff; font-weight: 700; }
.mark { display: block; font-size: 0.85rem; }
@media (max-width: 600px) {
  th, td { font-size: 0.85rem; padding: 0.35rem 0.3rem; }
}
</style>
