import { t } from '../i18n'
import type { SegmentChartColors, SegmentChartLabels } from './segmentChart'

/** Teksten van de segmentgrafiek (één bron voor het lab-paneel en de video). */
export const segmentLabels: SegmentChartLabels = {
  title: t.segments.chartTitle,
  legs: t.segments.legs,
  trunk: t.segments.trunk,
  arms: t.segments.arms,
  xLabel: t.segments.xLabel,
  yAbs: t.segments.yAbs,
  yShare: t.segments.yShare,
  catch: t.segments.catch,
  finish: t.segments.finish,
  drive: t.segments.drive,
  recovery: t.segments.recovery,
  peaksDrive: t.segments.peaksDrive,
  peaksRecovery: t.segments.peaksRecovery,
  none: t.segments.none,
  unsure: t.segments.unsure,
  fallback: t.segments.fallback,
  rest: t.segments.rest,
  restHint: t.segments.restHint,
  legsExtended: t.segments.legsExtended,
  legsExtUnsure: t.segments.legsExtUnsure,
}

const css = (n: string, d = '#888') => getComputedStyle(document.documentElement).getPropertyValue(n).trim() || d

export function segmentColors(overVideo: boolean): SegmentChartColors {
  const base = { legs: css('--c-seg-legs'), trunk: css('--c-seg-trunk'), arms: css('--c-seg-arms'), rest: '#9ca3af' }
  return overVideo
    ? { ...base, text: '#ffffff', grid: 'rgba(255,255,255,0.25)', bg: 'rgba(0,0,0,0.66)', cursor: '#ffffff', driveTint: 'rgba(96,165,250,0.16)', recoveryTint: 'rgba(255,255,255,0.07)', line: '#ffffff' }
    : { ...base, text: css('--text'), grid: css('--grid'), bg: css('--surface'), cursor: css('--c-cursor'), driveTint: css('--c-tint-drive'), recoveryTint: css('--c-tint-recovery'), line: css('--text') }
}
