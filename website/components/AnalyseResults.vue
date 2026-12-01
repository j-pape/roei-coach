<script setup lang="ts">
// Resultaten van de analyse: oordeel, speler met skelet, kerncijfers, aandelen, O-diagram en tabel per haal.
// Alle getallen komen uit summariseSession (lab/src/analysis/session.ts), dezelfde keten als de app; hier wordt alleen getoond.
import { computed, ref } from 'vue'
import type { RunResult } from '~/lib/analyse/engine'
import { fmt, fmtDuration } from '~/lib/analyse/frames'

const props = defineProps<{ result: RunResult; videoUrl: string; fileName: string }>()
const t = useStrings().analyse
const f = t.figures

const s = computed(() => props.result.summary)
const n = computed(() => s.value?.strokes.length ?? 0)
const reliable = computed(() => s.value?.reliableCount ?? 0)
const picked = computed(() => s.value?.averageIndices ?? [])
const k = computed(() => s.value?.kpiMean ?? null)
const sd = computed(() => s.value?.kpiSpread ?? null)

const level = computed<'good' | 'few' | 'none'>(() => (picked.value.length >= 3 ? 'good' : picked.value.length > 0 ? 'few' : 'none'))
const verdictText = computed(() => (level.value === 'good' ? t.verdict.goodText(picked.value.length) : level.value === 'few' ? t.verdict.fewText(picked.value.length) : t.verdict.noneText))
const boatText = computed(() => {
  const b = s.value?.boat
  if (!b || n.value === 0) return ''
  return b.source === 'hipMean' ? t.verdict.hipMean : t.verdict.hull(fmt(b.coverage * 100, 0))
})
const small = computed(() => {
  const q = s.value?.quality
  return !!q && q.torsoPx / props.result.videoHeight < 0.05
})

const ms = (v: number | null | undefined) => (v === null || v === undefined ? f.none : f.ms(fmt(v, 0)))
const slides = computed(() => (s.value?.strokes ?? []).filter((x) => x.reliable && x.slideT !== null).map((x) => x.slideT as number))
const slide = computed(() => {
  const v = slides.value
  if (!v.length) return null
  const m = v.reduce((a, b) => a + b, 0) / v.length
  const d = v.length > 1 ? Math.sqrt(v.reduce((a, b) => a + (b - m) ** 2, 0) / (v.length - 1)) : 0
  return { m, d }
})
const cards = computed(() => {
  const x = s.value
  if (!x) return []
  const kk = k.value
  const out: { id: string; label: string; value: string; approx?: boolean }[] = [
    { id: 'strokes', label: f.strokes, value: f.strokesV(n.value, reliable.value, n.value - reliable.value) }
  ]
  if (x.meanSpm !== null) out.push({ id: 'spm', label: f.spm, value: f.spmV(fmt(x.meanSpm, 1), fmt(x.spmStd ?? 0, 1)) })
  if (kk) {
    if (kk.rhythm !== null) out.push({ id: 'ratio', label: f.ratio, value: f.ratioV(fmt(kk.rhythm / 100, 1)) })
    out.push({ id: 'length', label: f.length, value: kk.length === null ? f.none : f.lengthV(fmt(kk.length, 2)) })
    out.push({ id: 'drive', label: f.drive, value: kk.driveSec === null ? f.none : f.sec(fmt(kk.driveSec, 2)) })
    out.push({ id: 'recover', label: f.recover, value: kk.recoverSec === null ? f.none : f.sec(fmt(kk.recoverSec, 2)) })
  }
  if (slide.value) out.push({ id: 'slide', label: f.slide, value: f.slideV(fmt(slide.value.m, 2), fmt(slide.value.d, 2)) })
  if (kk) {
    out.push({ id: 'placement', label: f.placement, value: ms(kk.placementMs), approx: true })
    out.push({ id: 'extraction', label: f.extraction, value: ms(kk.extractionMs) })
  }
  return out
})
const quality = computed(() => {
  const q = s.value?.quality
  return q ? f.qualityV(Math.round(q.torsoPx), fmt(q.fps, 0), fmt(q.positionErrorT, 3)) : ''
})
const shares = computed(() => {
  const kk = k.value
  if (!kk || kk.shareLegs === null || kk.shareTrunk === null || kk.shareArms === null) return null
  return [
    { id: 'legs', label: t.shares.legs, v: kk.shareLegs, cls: 'legs' },
    { id: 'trunk', label: t.shares.trunk, v: kk.shareTrunk, cls: 'trunk' },
    { id: 'arms', label: t.shares.arms, v: kk.shareArms, cls: 'arms' }
  ]
})

const reasons = (codes: string[], pathOk: boolean, source: string | null) => {
  const out = codes.map((c) => (t.checks as Record<string, string>)[c] ?? c)
  if (!pathOk) out.push(t.checks.path)
  else if (source === 'hipMean' && !out.length) out.push(t.checks.hipMean)
  return out.join('; ')
}
const rows = computed(() =>
  (s.value?.strokes ?? []).map((x) => ({
    nr: x.index + 1,
    catchSec: x.cycle.catchSec,
    spm: x.spm,
    approx: x.tempoEstimated,
    reliable: x.reliable,
    why: x.reliable ? '' : reasons(x.checks, x.od.result.valid, x.boatSource),
    used: picked.value.includes(x.index)
  }))
)

const player = ref<{ seek: (t: number) => void } | null>(null)
const jump = (sec: number) => player.value?.seek(sec)

function download() {
  const x = s.value
  if (!x) return
  const doc = {
    app: 'roei-coach-website',
    note: 'Berekend in de browser; de video is niet geüpload.',
    file: props.fileName,
    analysis: {
      startSec: props.result.startSec, endSec: props.result.endSec, fps: 30, delegate: props.result.delegate,
      video: { width: props.result.videoWidth, height: props.result.videoHeight }
    },
    strokes: x.strokes.map((q) => ({
      index: q.index + 1, catchSec: q.cycle.catchSec, finishSec: q.cycle.finishSec, nextCatchSec: q.cycle.nextCatchSec, spm: q.spm,
      tempoEstimated: q.tempoEstimated, reliable: q.reliable, inAverage: picked.value.includes(q.index), boatSource: q.boatSource, checks: q.checks
    })),
    reliableCount: x.reliableCount, meanSpm: x.meanSpm, spmStd: x.spmStd,
    averageStrokes: picked.value.map((i) => i + 1), kpiMean: x.kpiMean, kpiSpread: x.kpiSpread, odiagram: x.odiagram
  }
  const url = URL.createObjectURL(new Blob([JSON.stringify(doc, null, 1)], { type: 'application/json' }))
  const a = document.createElement('a')
  a.href = url
  a.download = `${props.fileName.replace(/\.[^.]+$/, '')}-roei-coach.json`
  a.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
</script>

<template>
  <div class="results" data-testid="results">
    <h2>{{ t.resultTitle }}</h2>
    <p class="note" data-testid="result-meta">
      {{ t.resultMeta(result.frameCount, result.delegate === 'GPU' ? t.delegateGpu : t.delegateCpu, fmtDuration(result.elapsedSec)) }}
      {{ t.noPersonFrames(result.noPersonFrames, result.frameCount) }}
    </p>

    <p v-if="n === 0" class="verdict none" role="status" data-testid="verdict">
      <strong>{{ t.verdict.none }}.</strong> {{ t.noStrokes }}
    </p>
    <div v-else class="verdict" :class="level" role="status" data-testid="verdict" :data-level="level">
      <p class="vhead"><strong class="badge">{{ t.verdict[level] }}</strong> {{ t.verdict.strokesLine(n, reliable, n - reliable) }}</p>
      <p>{{ verdictText }}</p>
      <p v-if="boatText" class="note">{{ boatText }}</p>
      <p v-if="small" class="note">{{ t.small }}</p>
    </div>

    <template v-if="s && n > 0">
      <h3>{{ t.playerTitle }}</h3>
      <AnalysePlayer ref="player" :src="videoUrl" :model-value="result.startSec" :frames="result.frames" :legs="s.legs" :side="result.tracks[0]?.side" :direction="result.tracks[0]?.direction" playable />
      <p class="note">{{ t.skeletonNote }}</p>

      <h3>{{ t.figuresTitle }}</h3>
      <ul class="figs" data-testid="figures">
        <li v-for="c in cards" :key="c.id" :data-fig="c.id">
          <span class="fl">{{ c.label }}</span>
          <span class="fv">{{ c.approx && c.value !== f.none ? '≈ ' : '' }}{{ c.value }}</span>
        </li>
        <li v-if="quality" data-fig="quality"><span class="fl">{{ f.quality }}</span><span class="fv small">{{ quality }}</span></li>
      </ul>
      <p class="note">{{ t.figuresNote }}</p>

      <template v-if="shares">
        <h3>{{ t.sharesTitle }}</h3>
        <p class="note">{{ t.sharesHint }}</p>
        <div class="bar" role="img" :aria-label="shares.map((x) => `${x.label} ${fmt(x.v, 0)}%`).join(', ')" data-testid="shares">
          <span v-for="x in shares" :key="x.id" :class="x.cls" :style="{ width: x.v + '%' }">{{ x.label }} {{ fmt(x.v, 0) }}%</span>
        </div>
      </template>

      <h3>{{ t.odTitle }}</h3>
      <template v-if="s.odiagram">
        <p class="note">{{ t.odHint }}</p>
        <AnalyseOdiagram :od="s.odiagram" />
        <p class="note">{{ t.odLegend(picked.length, picked.map((i) => i + 1).join(', ')) }}</p>
      </template>
      <p v-else class="note" data-testid="od-none">{{ t.odNone }}</p>

      <h3>{{ t.tableTitle }}</h3>
      <p class="note">{{ t.tableHint }}</p>
      <div class="table-wrap">
        <table data-testid="stroke-table">
          <thead><tr><th scope="col">{{ t.colNr }}</th><th scope="col">{{ t.colTime }}</th><th scope="col">{{ t.colSpm }}</th><th scope="col">{{ t.colStatus }}</th><th scope="col">{{ t.colUsed }}</th></tr></thead>
          <tbody>
            <tr v-for="r in rows" :key="r.nr" class="click" :class="{ unsure: !r.reliable }" @click="jump(r.catchSec)">
              <td>{{ r.nr }}</td>
              <td>{{ fmt(r.catchSec, 2) }}</td>
              <td>{{ r.approx ? '≈ ' : '' }}{{ fmt(r.spm, 1) }}</td>
              <td>{{ r.reliable ? t.ok : t.unsure }}<template v-if="r.why">: {{ r.why }}</template></td>
              <td>{{ r.used ? t.yes : t.no }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="btn-row"><button type="button" class="sbtn" data-testid="download" @click="download">{{ t.download }}</button></p>
    </template>
  </div>
</template>

<style scoped>
.results h3 { margin-top: 2rem; }
.verdict { border-radius: var(--radius); padding: 0.9rem 1.1rem; border: 1px solid var(--line); background: var(--surface); margin-bottom: 1rem; }
.verdict p { margin: 0 0 0.4rem; }
.verdict.good { border-color: #2a8a55; background: #e8f6ee; }
.verdict.few { border-color: #c98a00; background: var(--warn-bg); color: var(--warn-ink); }
.verdict.none { border-color: #b3261e; background: #fdeceb; }
.badge { display: inline-block; padding: 0.05rem 0.7rem; border-radius: 999px; background: var(--navy); color: #fff; margin-right: 0.4rem; }
.verdict.good .badge { background: #1f6f43; }
.verdict.few .badge { background: #8a5a00; }
.verdict.none .badge { background: #b3261e; }
.figs { display: grid; gap: 0.8rem; grid-template-columns: repeat(auto-fit, minmax(13rem, 1fr)); list-style: none; padding: 0; margin: 0.6rem 0; }
.figs li { background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); padding: 0.8rem 1rem; display: flex; flex-direction: column; gap: 0.15rem; }
.fl { color: var(--muted); font-size: 0.95rem; }
.fv { font-size: 1.35rem; font-weight: 700; color: var(--navy); }
.fv.small { font-size: 0.95rem; font-weight: 600; }
.bar { display: flex; width: 100%; border-radius: 10px; overflow: hidden; border: 1px solid var(--line); font-weight: 600; color: #fff; }
.bar span { padding: 0.7rem 0.4rem; text-align: center; white-space: nowrap; overflow: hidden; text-overflow: clip; min-width: 0; }
.bar .legs { background: #2563eb; }
.bar .trunk { background: #b45f00; }
.bar .arms { background: #c1272d; }
@media (max-width: 32rem) { .bar { font-size: 0.8rem; } .bar span { padding: 0.7rem 0.1rem; } }
tr.click { cursor: pointer; }
@media (max-width: 32rem) { .table-wrap th, .table-wrap td { padding: 0.45rem 0.3rem; font-size: 0.82rem; overflow-wrap: anywhere; } .table-wrap table { table-layout: auto; } }
tr.unsure td { color: var(--muted); background: #f1f4f8; }
.sbtn { background: var(--surface); color: var(--navy); border: 2px solid var(--navy); border-radius: 999px; padding: 0.55rem 1.2rem; font: inherit; font-weight: 600; cursor: pointer; }
.note { font-size: 0.95rem; color: var(--muted); }
</style>
