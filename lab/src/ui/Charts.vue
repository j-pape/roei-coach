<script setup lang="ts">
import uPlot from 'uplot'
import 'uplot/dist/uPlot.min.css'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { t } from '../i18n'
import { annotations, currentTime, frames, refTimes, seek, strokes, trackInfo } from './store'

interface PlotDef {
  key: string
  title: string
  series: { label: string; colorVar: string; get: (i: number) => number | null }[]
  range?: [number, number]
}

const hosts = ref<HTMLElement[]>([])
const plots: uPlot[] = []
let resizeObs: ResizeObserver | null = null
let media: MediaQueryList | null = null

const def = computed<PlotDef[]>(() => {
  const s = trackInfo.value?.signals
  if (!s) return []
  return [
    {
      key: 'angles',
      title: t.charts.angles,
      range: [0, 190],
      series: [
        { label: t.charts.knee, colorVar: '--c-knee', get: (i) => s.kneeAngleDeg[i] ?? null },
        { label: t.charts.hip, colorVar: '--c-hip', get: (i) => s.hipAngleDeg[i] ?? null },
        { label: t.charts.elbow, colorVar: '--c-elbow', get: (i) => s.elbowAngleDeg[i] ?? null },
      ],
    },
    {
      key: 'trunk',
      title: t.charts.trunk,
      series: [{ label: t.charts.trunkSeries, colorVar: '--c-trunk', get: (i) => s.trunkInclinationDeg[i] ?? null }],
    },
    {
      key: 'hand',
      title: t.charts.hand,
      series: [{ label: t.charts.handSeries, colorVar: '--c-hand', get: (i) => s.handPosition[i] ?? null }],
    },
  ]
})

const css = (name: string): string => getComputedStyle(document.documentElement).getPropertyValue(name).trim()

/** Tekent verticale markeringen (gedetecteerd: dun; referentie: gestippeld en dikker) en de cursor. */
function markersPlugin(): uPlot.Plugin {
  return {
    hooks: {
      draw: (u) => {
        const { ctx } = u
        const { left, top, width, height } = u.bbox
        const dpr = devicePixelRatio
        const line = (time: number, color: string, w: number, dash: number[]) => {
          const x = Math.round(u.valToPos(time, 'x', true))
          if (x < left || x > left + width) return
          ctx.save()
          ctx.strokeStyle = color
          ctx.lineWidth = w * dpr
          ctx.setLineDash(dash.map((d) => d * dpr))
          ctx.beginPath()
          ctx.moveTo(x, top)
          ctx.lineTo(x, top + height)
          ctx.stroke()
          ctx.restore()
        }
        const cCatch = css('--c-catch')
        const cFinish = css('--c-finish')
        for (const tt of refTimes.value) line(tt, css('--muted'), 1, [])
        for (const e of strokes.value.catches) line(e.timeSec, cCatch, 1, [])
        for (const e of strokes.value.finishes) line(e.timeSec, cFinish, 1, [])
        for (const a of annotations.value) line(a.timeSec, a.type === 'catch' ? cCatch : cFinish, 2, [5, 4])
        line(currentTime.value, css('--c-cursor'), 1.5, [])
      },
    },
  }
}

function build() {
  for (const p of plots.splice(0)) p.destroy()
  const fr = frames.value
  if (fr.length === 0) return
  const x = fr.map((f) => f.timeSec)
  def.value.forEach((d, k) => {
    const host = hosts.value[k]
    if (!host) return
    const data: uPlot.AlignedData = [x, ...d.series.map((s) => x.map((_, i) => s.get(i)))]
    const axisColor = css('--muted')
    const gridColor = css('--grid')
    const opts: uPlot.Options = {
      width: host.clientWidth || 600,
      height: 170,
      legend: { show: true },
      cursor: { drag: { x: false, y: false }, sync: { key: 'roei' } },
      scales: { x: { time: false }, ...(d.range ? { y: { range: d.range } } : {}) },
      axes: [
        { stroke: axisColor, grid: { stroke: gridColor, width: 1 }, ticks: { stroke: gridColor }, label: k === def.value.length - 1 ? t.charts.time : undefined },
        { stroke: axisColor, grid: { stroke: gridColor, width: 1 }, ticks: { stroke: gridColor }, size: 48 },
      ],
      series: [
        {},
        ...d.series.map((s) => ({ label: s.label, stroke: css(s.colorVar), width: 1.5, spanGaps: false })),
      ],
      plugins: [markersPlugin()],
    }
    const u = new uPlot(opts, data, host)
    u.over.addEventListener('click', (ev) => {
      const rect = u.over.getBoundingClientRect()
      seek(u.posToVal(ev.clientX - rect.left, 'x'))
    })
    plots.push(u)
    resizeObs?.observe(host)
  })
}

let rafPending = false
function redrawMarkers() {
  if (rafPending) return
  rafPending = true
  requestAnimationFrame(() => {
    rafPending = false
    for (const p of plots) p.redraw(false, false)
  })
}

watch([frames, trackInfo], async () => {
  await nextTick()
  build()
}, { flush: 'post' })
watch([currentTime, strokes, annotations, refTimes], redrawMarkers, { deep: true })

onMounted(() => {
  resizeObs = new ResizeObserver(() => {
    plots.forEach((p, k) => {
      const w = hosts.value[k]?.clientWidth
      if (w && w !== p.width) p.setSize({ width: w, height: 170 })
    })
  })
  build()
  media = matchMedia('(prefers-color-scheme: dark)')
  media.addEventListener('change', build)
})
onBeforeUnmount(() => {
  resizeObs?.disconnect()
  media?.removeEventListener('change', build)
  for (const p of plots.splice(0)) p.destroy()
})

const hasData = computed(() => def.value.length > 0 && frames.value.length > 0)
</script>

<template>
  <section class="charts" data-testid="charts">
    <h2>{{ t.charts.title }}</h2>
    <p v-if="!hasData" class="muted">{{ t.charts.empty }}</p>
    <template v-else>
      <ul class="legend">
        <li><i class="sw dc" /> {{ t.charts.detectedCatch }}</li>
        <li><i class="sw df" /> {{ t.charts.detectedFinish }}</li>
        <li><i class="sw rc" /> {{ t.charts.referenceCatch }}</li>
        <li><i class="sw rf" /> {{ t.charts.referenceFinish }}</li>
        <li v-if="refTimes.length"><i class="sw sl" /> {{ t.charts.slagRef }}</li>
      </ul>
      <div v-for="(d, k) in def" :key="d.key" class="plot">
        <h3>{{ d.title }}</h3>
        <div :ref="(el) => { if (el) hosts[k] = el as HTMLElement }" class="host" />
      </div>
    </template>
  </section>
</template>

<style scoped>
.plot h3 { margin: 8px 0 2px; font-size: 0.9rem; font-weight: 600; }
.host { width: 100%; }
.legend { display: flex; flex-wrap: wrap; gap: 4px 16px; list-style: none; padding: 0; margin: 0 0 4px; font-size: 0.85rem; color: var(--muted); }
.sw { display: inline-block; width: 18px; height: 0; vertical-align: middle; margin-right: 4px; border-top: 2px solid; }
.sw.dc { border-color: var(--c-catch); border-top-width: 1px; }
.sw.df { border-color: var(--c-finish); border-top-width: 1px; }
.sw.sl { border-color: var(--muted); border-top-width: 1px; }
.sw.rc { border-color: var(--c-catch); border-top-style: dashed; }
.sw.rf { border-color: var(--c-finish); border-top-style: dashed; }
</style>
