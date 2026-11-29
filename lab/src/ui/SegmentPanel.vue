<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { sequenceChecks } from '../analysis'
import { t } from '../i18n'
import { fmt } from './format'
import { drawSegmentChart } from './segmentChart'
import { segmentColors, segmentLabels } from './segmentLabels'
import { boatFrame, currentTime, seek, segAverageN, segCycles, segMode, segProfiles, segScale, segmentAt, segmentAverage } from './store'

const canvas = ref<HTMLCanvasElement | null>(null)
const W = 760
const H = 340

function redraw() {
  const c = canvas.value
  if (!c) return
  const ctx = c.getContext('2d')!
  ctx.clearRect(0, 0, W, H)
  const at = segmentAt(currentTime.value)
  drawSegmentChart(ctx, { x: 0, y: 0, w: W, h: H }, {
    profile: at ? segProfiles.value[at.index]! : null,
    average: at ? segmentAverage(at.index) : null,
    upTo: at ? at.upTo : 1,
    mode: segMode.value,
    yMax: segScale.value.yMax,
    yMin: segScale.value.yMin,
  }, segmentColors(false), segmentLabels, 14)
}
watch([currentTime, segProfiles, segMode, segAverageN, segScale], redraw, { flush: 'post' })
onMounted(redraw)

const sourceLabel = computed(() => t.segments.source(segCycles.value.source === 'coach' ? t.segments.sourceCoach : segCycles.value.source === 'detected' ? t.segments.sourceDetected : t.segments.sourceNone))
const driveText = (v: ReturnType<typeof sequenceChecks>['drive'], noArms = false) => (v === null ? (noArms ? t.segments.noArms : '–') : v === 'ok' ? t.segments.driveOk : v === 'armsEarly' ? t.segments.driveArmsEarly : v === 'trunkEarly' ? t.segments.driveTrunkEarly : t.segments.driveBothEarly)
const recText = (v: ReturnType<typeof sequenceChecks>['recovery'], noArms = false) => (v === null ? (noArms ? t.segments.noArms : '–') : v === 'ok' ? t.segments.recoveryOk : t.segments.recoverySlideEarly)
const boatText = computed(() => {
  const b = boatFrame.value
  if (!b) return ''
  if (b.source === 'hipMean') return t.segments.boatFallback
  const ps = segProfiles.value.filter((p) => p.valid)
  return t.segments.boatHull(fmt(b.coverage * 100, 0), ps.filter((p) => p.quality?.reliable).length, ps.length)
})
const checkText: Record<string, string> = {
  slideShort: t.segments.checkSlideShort, legsUncertain: t.segments.checkLegsUncertain, slideLong: t.segments.checkSlideLong, legsNotExtended: t.segments.checkLegsNotExtended,
  catchTooOpen: t.segments.checkCatchTooOpen, hipNotMonotonic: t.segments.checkHipNotMonotonic, anchorMoves: t.segments.checkAnchorMoves,
  fewMeasurements: t.segments.checkFewMeasurements,
}
const qualityText = (q: (typeof segProfiles.value)[number]['quality']) => {
  if (!q) return '–'
  const why = (q.checks ?? []).map((c) => checkText[c] ?? c).join('; ')
  // voetanker op terugval (hull-kader gaf een onmogelijk been): eerlijk melden, ook als de slag verder betrouwbaar is
  const legsNote = q.legs && q.legs.source === 'hipMean' && q.source === 'hull' ? ` (${t.segments.legsFallback})` : ''
  if (q.source === 'hipMean') return q.hullChecks && q.hullChecks.length > 0 ? t.segments.qualityHipFallback : t.segments.qualityFallback
  return q.reliable ? `${t.segments.qualityOk}${legsNote}` : `${t.segments.qualityUnsure}${why ? `: ${why}` : ''}${legsNote}`
}
const rows = computed(() =>
  segProfiles.value.filter((p) => p.valid).map((p) => {
    const chk = sequenceChecks(p)
    const noArms = p.arms.every((v) => v === null)
    const d = p.peakDrivePct, r = p.peakRecoveryPct
    return { p, q: qualityText(p.quality) + (p.armsDerivedFraction > 0.2 ? ` (${t.segments.wristDerived(fmt(p.armsDerivedFraction * 100, 0))})` : ''), unsure: !!p.quality && p.quality.source === 'hull' && !p.quality.reliable, drive: `${fmt(d.legs, 0)} / ${fmt(d.trunk, 0)} / ${fmt(d.arms, 0)}`, rec: `${fmt(r.arms, 0)} / ${fmt(r.trunk, 0)} / ${fmt(r.legs, 0)}`, driveChk: driveText(chk.drive, noArms), recChk: recText(chk.recovery, noArms) }
  }),
)
const onClick = (e: MouseEvent) => {
  const c = canvas.value!
  const r = c.getBoundingClientRect()
  const f = ((e.clientX - r.left) / r.width * W - 14 * 3.2) / (W - 14 * 4)
  const at = segmentAt(currentTime.value)
  const p = at ? segProfiles.value[at.index] : null
  if (p && f >= 0 && f <= 1) seek(p.catchSec + f * (p.nextCatchSec - p.catchSec))
}
</script>

<template>
  <section class="panel" data-testid="segments-panel">
    <h2>{{ t.segments.title }}</h2>
    <p class="muted small">{{ t.segments.honest }}</p>
    <p v-if="boatText" class="muted small" data-testid="seg-boat"><strong>{{ t.segments.boatTitle }}:</strong> {{ boatText }}. {{ t.segments.boatNote }}</p>
    <div class="row">
      <label>{{ t.segments.mode }}
        <select v-model="segMode" data-testid="seg-mode">
          <option value="abs">{{ t.segments.modeAbs }}</option>
          <option value="share">{{ t.segments.modeShare }}</option>
        </select>
      </label>
      <span class="muted small">{{ sourceLabel }}. {{ t.segments.average(segAverageN) }}</span>
    </div>
    <canvas ref="canvas" :width="W" :height="H" class="seg" data-testid="seg-canvas" @click="onClick" />
    <p v-if="segProfiles.length === 0" class="muted">{{ t.segments.needAnalysis }}</p>
    <div v-else class="scroll">
      <h3>{{ t.segments.summaryTitle }}</h3>
      <table data-testid="seg-table">
        <thead><tr><th>{{ t.segments.colStroke }}</th><th>{{ t.segments.colDrive }}</th><th>{{ t.segments.colRecovery }}</th><th>{{ t.segments.colDriveCheck }}</th><th>{{ t.segments.colRecoveryCheck }}</th><th>{{ t.segments.colQuality }}</th></tr></thead>
        <tbody>
          <tr v-for="r in rows" :key="r.p.strokeIndex" class="click" :class="{ unsure: r.unsure }" @click="seek(r.p.catchSec)">
            <td>{{ r.p.strokeIndex + 1 }}</td><td>{{ r.drive }}</td><td>{{ r.rec }}</td><td>{{ r.driveChk }}</td><td>{{ r.recChk }}</td><td>{{ r.q }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>

<style scoped>
.row { display: flex; flex-wrap: wrap; gap: 8px; align-items: flex-end; margin: 6px 0; }
label { display: flex; flex-direction: column; gap: 2px; font-size: 0.9rem; }
.seg { width: 100%; max-width: 760px; border: 1px solid var(--border); border-radius: 6px; display: block; }
.scroll { max-height: 220px; overflow: auto; margin-top: 8px; }
h3 { font-size: 0.95rem; margin: 8px 0 4px; }
tr.click { cursor: pointer; }
tr.unsure { opacity: 0.5; }
.small { font-size: 0.85rem; }
</style>
