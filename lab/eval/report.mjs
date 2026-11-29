// Bouwt report.md uit de samenvattingen die run.mjs per run maakt.
const f1 = (v, d = 1) => (v === null || v === undefined || Number.isNaN(v) ? '–' : v.toFixed(d))
const pct = (v) => (v === null || v === undefined ? '–' : `${(v * 100).toFixed(0)}`)
const JOINTS = ['foot', 'ankle', 'knee', 'hip', 'shoulder', 'elbow', 'wrist']

export function buildReport(manifest, results, { fps }) {
  const clips = manifest.clips.filter((c) => c.view !== 'drone')
  const get = (id, mode) => results[`${id}-${mode}`]
  const modes = [...new Set(Object.values(results).map((r) => r.mode))]
  const L = []
  L.push('# Evaluatie testvideo\'s (zijaanzicht)')
  L.push('')
  L.push(`Analyse op ${fps} fps, model pose_landmarker_full, CPU, numPoses 1. Modi: ${modes.join(', ')}.`)
  L.push('Alle cijfers komen uit de JSON-exports in `lab/eval/out/json/`. Zichtbaarheid = gemiddelde MediaPipe-`visibility` (0..1) van de ruwe punten over frames met persoon, voor de gekozen zijde. Er zijn geen handmatige referenties: SPM is een door het algoritme gevonden waarde, geen waarheid.')
  L.push('')
  const order = (m) => [m.split('@')[0] === 'full' ? 0 : m.split('@')[0] === 'roi' ? 1 : 2, m]
  const sumModes = [...modes].sort((x, y) => { const a = order(x), b = order(y); return a[0] - b[0] || (a[1] < b[1] ? -1 : 1) })
  const avgVis = (d) => (d && d.vis && Object.keys(d.vis).length ? Object.values(d.vis).reduce((a, b) => a + b, 0) / Object.keys(d.vis).length : null)
  L.push('## Samenvatting per modus')
  L.push('')
  L.push('Modi: `full` = hele beeld naar het model; `roi` = uitsnede met automatisch volgen; `roi-image` = idem met elk frame los (IMAGE-modus); `@x` = detectiedrempel x in plaats van 0.5.')
  const table = (title, fn) => {
    L.push('')
    L.push(`### ${title}`)
    L.push('')
    L.push(`| # | boot | afstand | ${sumModes.join(' | ')} |`)
    L.push(`|---|---|---|${sumModes.map(() => '---').join('|')}|`)
    for (const c of clips) L.push(`| ${c.id} | ${c.boat} | ${c.distance} | ${sumModes.map((m) => fn(get(c.id, m)?.doc)).join(' | ')} |`)
  }
  table('% frames met persoon', (d) => f1(d?.pctPerson, 0))
  table('Gemiddelde zichtbaarheid (7 gewrichten, 0..1)', (d) => f1(avgVis(d), 2))
  table('Aantal gedetecteerde halen', (d) => (d ? String(d.strokes) : '–'))
  table('Mediaan SPM [IQR]', (d) => (d?.spm?.median == null ? '–' : `${f1(d.spm.median)} [${f1(d.spm.p25)}–${f1(d.spm.p75)}]`))
  table('Rower: mediaanhoogte px oorspronkelijk / opgeschaald', (d) => (d?.sizePx?.height ? `${f1(d.sizePx.height, 0)} / ${f1(d.sizePx.heightScaled, 0)}` : '–'))
  L.push('')
  L.push('## Detail per clip en modus')
  L.push('')
  L.push(`| # | modus | % persoon | ${JOINTS.map((j) => `vis ${j}`).join(' | ')} | richting (zekerheid) | zijde | halen | SPM med. [p25–p75] | rower px orig. / opgeschaald | vlaggen |`)
  L.push(`|---|---|---|${JOINTS.map(() => '---').join('|')}|---|---|---|---|---|---|`)
  for (const c of clips) for (const m of modes) {
    const r = get(c.id, m)
    if (!r) continue
    if (!r.ok) { L.push(`| ${c.id} | ${m} | FOUT: ${r.error} |${JOINTS.map(() => '').join('|')}|||||||`); continue }
    const d = r.doc
    const dir = d.direction === null ? '–' : `${d.direction === 1 ? '→' : '←'} (${f1(d.directionConfidence, 2)})`
    L.push(`| ${c.id} | ${m} | ${f1(d.pctPerson, 0)} | ${JOINTS.map((j) => f1(d.vis[j], 2)).join(' | ')} | ${dir} | ${d.side ?? '–'} | ${d.strokes} | ${f1(d.spm?.median)} [${f1(d.spm?.p25)}–${f1(d.spm?.p75)}] | ${f1(d.sizePx?.height, 0)} / ${f1(d.sizePx?.heightScaled, 0)} | ${(d.flags ?? []).join('; ') || '–'} |`)
  }
  L.push('')
  L.push('## Rowergrootte tegenover betrouwbaarheid (modus full en roi)')
  L.push('')
  L.push('Hoogte = mediaan van de hoogte van de omlijning van de lichaamspunten (neus, schouders t/m voeten) in pixels van het oorspronkelijke frame; "opgeschaald" = in pixels van de aan het model gegeven uitsnede. Gesorteerd op oorspronkelijke hoogte.')
  L.push('')
  L.push('| # | modus | hoogte px (orig.) | % van beeldhoogte | hoogte px (opgeschaald) | % persoon | gem. vis. | halen |')
  L.push('|---|---|---|---|---|---|---|---|')
  const rows = []
  for (const c of clips) for (const m of modes) {
    const d = get(c.id, m)?.doc
    if (d?.sizePx?.height) rows.push({ id: c.id, m, d })
  }
  rows.sort((a, b) => a.d.sizePx.height - b.d.sizePx.height)
  for (const { id, m, d } of rows) L.push(`| ${id} | ${m} | ${f1(d.sizePx.height, 0)} | ${f1(100 * d.sizePx.heightFractionOfFrame, 1)} | ${f1(d.sizePx.heightScaled, 0)} | ${f1(d.pctPerson, 0)} | ${f1(avgVis(d), 2)} | ${d.strokes} |`)
  L.push('')
  L.push('## Frametiming (modus full)')
  L.push('')
  L.push('Het raster vraagt frame i op t = i/fps; de browser meldt via `requestVideoFrameCallback` de werkelijke mediatijd van het getoonde frame. Die vergelijken we met de presentatietijden uit `ffprobe`. "Bronframes" is het aantal frames in het bestand; "snel%" is het aandeel frames dat minder dan 20 ms na het vorige komt (slow-motion-gedeelten).')
  L.push('')
  L.push('| # | bron-fps min–max | bronframes | snel% | mediatijd bekend | max afw. t.o.v. raster (ms) | dubbele (waargenomen / verwacht) | afwijking van ffprobe vloer-frame (aantal, max ms) | afwijking nabijste frame (aantal, max ms) |')
  L.push('|---|---|---|---|---|---|---|---|---|')
  for (const c of clips) {
    const r = get(c.id, 'full')
    const tc = r?.timingCheck
    const tm = r?.doc?.timing
    if (!r?.ok || !tc) continue
    L.push(`| ${c.id} | ${f1(tc.sourceFpsMin, 0)}–${f1(tc.sourceFpsMax, 0)} | ${tc.sourceFrames} | ${f1(tc.fastFrameFraction * 100, 0)} | ${tm ? `${tm.withMediaTime}/${tm.frames}` : '–'} | ${f1((tm?.maxAbsDriftSec ?? 0) * 1000, 1)} | ${tc.duplicatesObserved} / ${tc.duplicatesExpected} | ${tc.mismatchVsFloor}, ${f1(tc.maxDiffVsFloorSec * 1000, 1)} | ${tc.mismatchVsNearest}, ${f1(tc.maxDiffVsNearestSec * 1000, 1)} |`)
  }
  L.push('')
  L.push('## Overlay-afbeeldingen')
  L.push('')
  L.push('`lab/eval/out/png/<nr>-<modus>-<k>.png`: zes gelijk verdeelde frames per run, uitgesneden rond de roeier, skelet in cyaan (hand geel), kader gestippeld geel.')
  L.push('')
  L.push('## Clipclassificatie')
  L.push('')
  L.push('| # | bestand | boot | afstand | notities |')
  L.push('|---|---|---|---|---|')
  for (const c of manifest.clips) L.push(`| ${c.id} | ${c.file} | ${c.boat} | ${c.distance} | ${c.view === 'drone' ? 'DRONE, buiten bereik' : c.notes} |`)
  L.push('')
  return L.join('\n')
}
