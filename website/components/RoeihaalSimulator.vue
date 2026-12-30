<script setup lang="ts">
import { at, boats, cats, dur, modes, recs, simOf, sims } from '~/lib/roeihaal/model.js'
import { createDraw } from '~/lib/roeihaal/draw.js'
import { tableRows } from '~/lib/roeihaal/tables.js'

const t = useStrings().roeihaal
const draw = createDraw(t)
type BoatId = keyof typeof t.boats
type ModeId = keyof typeof t.modes
type CatId = keyof typeof t.cats
type RecId = keyof typeof t.recs

const boat = ref('1x')
const mode = ref('goed')
const cat = ref('op')
const rec = ref('even')
const playing = ref(false)
const allGood = computed(() => mode.value === 'goed' && cat.value === 'op' && rec.value === 'even')
const rows = computed(() => tableRows(t, boat.value, mode.value, cat.value, rec.value))
const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1)
const boatText = (id: string) => t.boats[id as BoatId]
const modeName = (id: string) => t.modes[id as ModeId].name
const catName = (id: string) => cap(t.cats[id as CatId])
const recName = (id: string) => t.recs[id as RecId].name
const handleMax = (id: string) => draw.ms(sims[id + 'goed']!.hmax)

const film = ref<HTMLCanvasElement>()
const side = ref<HTMLCanvasElement>()
const speed = ref<HTMLCanvasElement>()
const scrub = ref<HTMLInputElement>()
const curves = ref<HTMLElement>()

// Animation state outside Vue reactivity: it changes every frame.
let tau = 1.6
let last = 0
let raf = 0
let filmW = 0
let filmH = 0
let sideW = 0
let sideH = 210
let speedW = 0
let observer: ResizeObserver | undefined
let alive = false

const duration = () => dur(simOf(boat.value, mode.value, cat.value), cat.value)

function fit(el: HTMLCanvasElement, h: number) {
  const r = Math.min(2, window.devicePixelRatio || 1)
  const w = el.clientWidth
  el.width = w * r
  el.height = h * r
  el.getContext('2d')!.setTransform(r, 0, 0, r, 0, 0)
  return w
}

function paint() {
  if (!filmW) return
  const b = boats.find((x) => x.id === boat.value)!
  draw.frame(film.value!.getContext('2d')!, filmW, filmH, boat.value, mode.value, tau, rec.value, cat.value)
  const q = at(simOf(boat.value, mode.value, cat.value), tau, rec.value, cat.value)
  draw.vaart(speed.value!.getContext('2d')!, speedW, 270, b, mode.value, rec.value, cat.value, q)
  draw.zij(side.value!.getContext('2d')!, sideW, sideH, b, q)
  const D = duration()
  if (playing.value) scrub.value!.value = String(Math.floor(((tau % D) / D) * 1000))
}

function size() {
  const el = film.value!
  const w = el.clientWidth
  filmH = Math.round(draw.height(w))
  el.style.height = `${filmH}px`
  filmW = fit(el, filmH)
  speedW = fit(speed.value!, 270)
  sideH = speedW < 560 ? 150 : 210
  side.value!.style.height = `${sideH}px`
  sideW = fit(side.value!, sideH)
  paint()
  curves.value!.querySelectorAll('canvas').forEach((e, i) => {
    const gw = fit(e, 170)
    draw.plot(e.getContext('2d')!, 2, 8, gw - 4, 136, sims[boats[i]!.id + 'goed']!, { ref: i ? sims['1xgoed'] : null })
  })
}

// Keeps the same point in the stroke when a choice changes.
function change(apply: () => void) {
  const o = (tau / duration()) % 1
  apply()
  tau = o * duration()
  nextTick(paint)
}
const pickBoat = (v: string) => change(() => { boat.value = v })
const pickMode = (v: string) => change(() => { mode.value = v })
const pickCat = (v: string) => change(() => { cat.value = v })
const pickRec = (v: string) => change(() => { rec.value = v })
const value = (e: Event) => (e.target as HTMLSelectElement).value
const reset = () => change(() => { mode.value = 'goed'; cat.value = 'op'; rec.value = 'even' })
function toggle() {
  playing.value = !playing.value
  paint()
}
function onScrub(e: Event) {
  playing.value = false
  tau = (Number(value(e)) / 1000) * duration()
  paint()
}

function tick(time: number) {
  const d = Math.min(0.1, (time - last) / 1000)
  last = time
  if (playing.value) {
    tau += d
    paint()
  }
  raf = requestAnimationFrame(tick)
}

onMounted(async () => {
  alive = true
  playing.value = !window.matchMedia('(prefers-reduced-motion: reduce)').matches
  // Canvas text does not trigger or await web fonts by itself: load Ubuntu Sans before the first draw.
  await Promise.all([400, 500, 600, 700].map((w) => document.fonts.load(`${w} 16px "Ubuntu Sans"`, 'Roeihaal vóór ° ×'))).catch(() => {})
  if (!alive) return
  let width = 0
  observer = new ResizeObserver(([entry]) => {
    const w = Math.round(entry!.contentRect.width)
    if (w === width) return
    width = w
    size()
  })
  observer.observe(film.value!.parentElement!)
  raf = requestAnimationFrame(tick)
})

onBeforeUnmount(() => {
  alive = false
  cancelAnimationFrame(raf)
  observer?.disconnect()
})
</script>
<template>
  <div class="rh-bar">
    <div class="wrap">
      <div class="opts">
        <div class="fld boats">
          <span id="rh-boat">{{ t.controls.boat }}</span>
          <div class="seg" role="group" aria-labelledby="rh-boat">
            <button v-for="b in boats" :key="b.id" type="button" :title="boatText(b.id).name" :aria-label="boatText(b.id).name" :aria-pressed="b.id === boat" @click="pickBoat(b.id)">{{ b.id }}</button>
          </div>
        </div>
        <label class="fld">{{ t.controls.force }}
          <select id="rh-mode" :class="{ off: mode !== 'goed' }" :value="mode" @change="pickMode(value($event))">
            <option v-for="m in modes" :key="m.id" :value="m.id">{{ modeName(m.id) }}</option>
          </select>
        </label>
        <label class="fld">{{ t.controls.catch }}
          <select id="rh-cat" :class="{ off: cat !== 'op' }" :value="cat" @change="pickCat(value($event))">
            <option v-for="c in cats" :key="c.id" :value="c.id">{{ catName(c.id) }}</option>
          </select>
        </label>
        <label class="fld recovery">{{ t.controls.recovery }}
          <select id="rh-rec" :value="rec" @change="pickRec(value($event))">
            <option v-for="x in recs" :key="x.id" :value="x.id">{{ recName(x.id) }}</option>
          </select>
        </label>
        <button type="button" class="reset" :disabled="allGood" @click="reset">{{ t.controls.reset }}</button>
      </div>
      <div class="ctl">
        <button type="button" class="play" @click="toggle">{{ playing ? t.controls.pause : t.controls.play }}</button>
        <label>{{ t.controls.stroke }} <input ref="scrub" type="range" min="0" max="999" value="0" @input="onScrub" /></label>
      </div>
    </div>
  </div>

  <div class="rh-film"><canvas ref="film" role="img" :aria-label="t.alt.film" /></div>

  <section class="rh-reaction" aria-labelledby="h-reaction">
    <div class="wrap">
      <h2 id="h-reaction">{{ t.reaction.title }}</h2>
      <canvas ref="side" class="side" role="img" :aria-label="t.alt.side" />
      <canvas ref="speed" class="speed" role="img" :aria-label="t.alt.speed" />

      <h3>{{ t.reaction.catchTitle }}</h3>
      <div class="table-wrap">
        <table data-testid="catch-table">
          <thead><tr><th v-for="h in t.table.catchHead" :key="h" scope="col">{{ h }}</th></tr></thead>
          <tbody><tr v-for="row in rows.catchRows" :key="row.id" :class="{ on: row.on }"><td v-for="(c, i) in row.cells" :key="i">{{ c }}</td></tr></tbody>
        </table>
      </div>
      <p>{{ t.reaction.catchText }}</p>
      <p v-for="(n, i) in t.reaction.catchNotes" :key="i"><template v-for="(part, j) in n.parts" :key="j"><b v-if="'b' in part">{{ part.b }}</b><template v-else>{{ part.t }}</template></template></p>

      <h3>{{ t.reaction.recoveryTitle }}</h3>
      <div class="table-wrap">
        <table data-testid="recovery-table">
          <thead><tr><th v-for="h in t.table.recoveryHead" :key="h" scope="col">{{ h }}</th></tr></thead>
          <tbody><tr v-for="row in rows.recoveryRows" :key="row.id" :class="{ on: row.on }"><td v-for="(c, i) in row.cells" :key="i">{{ c }}</td></tr></tbody>
        </table>
      </div>
      <p v-for="(n, i) in t.reaction.recoveryNotes" :key="i"><template v-for="(part, j) in n.parts" :key="j"><b v-if="'b' in part">{{ part.b }}</b><template v-else>{{ part.t }}</template></template></p>

      <p>{{ t.reaction.arrow }}</p>
      <p>{{ t.reaction.guideline }} <a href="#bronnen">{{ t.reaction.sourcesLink }}</a></p>
      <p><b>{{ t.reaction.handleTitle }}</b> {{ t.reaction.handleText }}</p>
    </div>
  </section>

  <section class="rh-curves" aria-labelledby="h-curves">
    <div class="wrap">
      <h2 id="h-curves">{{ t.curves.title }}</h2>
      <p>{{ t.curves.text }}</p>
      <div ref="curves" class="grid">
        <div v-for="b in boats" :key="b.id" class="card">
          <canvas role="img" :aria-label="t.alt.curve(boatText(b.id).name)" />
          <h3>{{ boatText(b.id).name }}</h3>
          <p><b>{{ boatText(b.id).cue }}.</b> {{ boatText(b.id).why }} {{ t.handleMax }} {{ handleMax(b.id) }}.</p>
        </div>
      </div>
    </div>
  </section>
</template>
<style scoped>
.rh-bar { background: var(--surface); border-top: 1px solid var(--line); border-bottom: 1px solid var(--line); padding: 0.6rem 0 0.4rem; }
.opts { display: flex; flex-wrap: wrap; gap: 0.75rem; align-items: flex-end; }
.fld { flex: 1 1 9.5rem; min-width: 0; display: grid; gap: 0.2rem; font-size: 0.95rem; color: var(--muted); }
.fld.boats { flex: 0 1 auto; }
.fld.recovery { flex-basis: 14.5rem; }
.seg { display: flex; }
button, select { font: inherit; font-size: 1rem; font-weight: 600; min-height: 44px; border: 2px solid var(--accent); background: var(--surface); color: var(--text); border-radius: 8px; }
button { padding: 0 1rem; cursor: pointer; }
button[aria-pressed='true'] { background: var(--accent); color: var(--accent-ink); }
.seg button { padding: 0 0.85rem; border-radius: 0; margin-left: -2px; }
.seg button:first-child { border-radius: 8px 0 0 8px; margin: 0; }
.seg button:last-child { border-radius: 0 8px 8px 0; }
.seg button:focus-visible { position: relative; }
select { width: 100%; padding: 0 0.6rem; }
select.off { border-color: #b3261e; color: #b3261e; }
option { color: var(--text); }
.reset:disabled { border-color: var(--line); color: var(--muted); cursor: default; }
.ctl { display: flex; gap: 0.75rem; align-items: center; padding-top: 0.4rem; }
.ctl label { flex: 1; display: flex; gap: 0.75rem; align-items: center; }
.play { min-width: 6.5rem; }
input[type='range'] { flex: 1; min-width: 0; min-height: 44px; accent-color: var(--accent); }
/* The site header is not fixed, so the bar can stick to the very top. */
@media (min-width: 900px) and (min-height: 700px) { .rh-bar { position: sticky; top: 0; z-index: 2; } }
@media (max-width: 600px) {
  .fld.boats { flex-basis: 100%; }
  .seg button { flex: 1; padding: 0; }
  .fld, .reset { flex: 1 1 40%; }
}
.rh-film { max-width: var(--max); margin: 1rem auto 0; }
.rh-film canvas { display: block; width: 100%; background: var(--surface); }
@media (min-width: 680px) {
  .rh-film { padding: 0 1rem; }
  .rh-film canvas { border-radius: var(--radius); overflow: hidden; }
}
section { padding: 2rem 0; }
.side, .speed { display: block; width: 100%; }
.side { height: 210px; margin-bottom: 1.25rem; border-radius: var(--radius); }
.speed { height: 270px; margin-bottom: 1rem; }
.wrap > p { max-width: 68ch; }
h3 { margin-top: 1.5rem; }
table { margin: 0 0 1rem; font-variant-numeric: tabular-nums; }
th, td { padding: 0.5rem 0.7rem; }
th { font-size: 0.95rem; }
tr.on td { font-weight: 700; }
@media (max-width: 600px) {
  th, td { font-size: 0.85rem; padding: 0.4rem 0.3rem; }
}
.grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 18.75rem), 1fr)); gap: 1rem; }
.grid .card { min-width: 0; padding: 1rem; }
.grid canvas { display: block; width: 100%; height: 170px; margin-bottom: 0.5rem; }
.grid h3 { margin-top: 0; }
.grid p { font-size: 1rem; color: var(--text); }
</style>
<style>
@media (min-width: 900px) and (min-height: 700px) {
  html:has(.rh-bar) { scroll-padding-top: 11rem; }
}
</style>
