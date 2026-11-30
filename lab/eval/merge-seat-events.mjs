// Voegt de catch/finish-events van een coach-export (per plaats) samen met een bestaand ground-truthbestand en
// behoudt daarin de gewrichtsframes (jointFrames) en overige velden.
// Gebruik: node eval/merge-seat-events.mjs <coach-export.json> <doel.json> [--seat boeg]
//   bijv.: node eval/merge-seat-events.mjs ../testdata/coaches/Jos/VID_20220525_182749.boeg.groundtruth.json eval/groundtruth/J06-boeg.json
import { readFileSync, writeFileSync } from 'node:fs'
import { normalizeSeat } from './seatGroundtruth.mjs'

export function mergeSeatEvents(coach, target, seat) {
  const want = normalizeSeat(seat ?? coach.seat)
  if (normalizeSeat(coach.seat) !== want) throw new Error(`Export is voor plaats "${normalizeSeat(coach.seat)}", niet "${want}"`)
  if (!Array.isArray(coach.events) || coach.events.length === 0) throw new Error('Export bevat geen events')
  if (target.seat !== undefined && normalizeSeat(target.seat) !== want) throw new Error(`Doelbestand is voor plaats "${target.seat}", niet "${want}"`)
  const events = [...coach.events].sort((a, b) => a.timeSec - b.timeSec)
  const times = events.map((e) => e.timeSec)
  return {
    ...target,
    seat: want,
    events,
    eventRange: { startSec: Math.min(...times), endSec: Math.max(...times) },
    eventsSource: coach.source,
    eventsAnnotator: coach.annotator,
    ...(coach.note ? { eventsNote: coach.note } : {}),
    ...(coach.eventsConfidence ? { eventsConfidence: coach.eventsConfidence } : {}),
  }
}

if (process.argv[1]?.endsWith('merge-seat-events.mjs')) {
  const args = process.argv.slice(2)
  const si = args.indexOf('--seat')
  const seat = si >= 0 ? args[si + 1] : undefined
  const files = args.filter((a, i) => !a.startsWith('--') && !(si >= 0 && i === si + 1))
  if (files.length !== 2) { console.error('Gebruik: node eval/merge-seat-events.mjs <coach-export.json> <doel.json> [--seat boeg]'); process.exit(2) }
  const merged = mergeSeatEvents(JSON.parse(readFileSync(files[0], 'utf8')), JSON.parse(readFileSync(files[1], 'utf8')), seat)
  writeFileSync(files[1], JSON.stringify(merged, null, 1) + '\n')
  console.log(`${files[1]}: ${merged.events.length} events (${merged.seat}), ${merged.jointFrames?.length ?? 0} jointFrames behouden.`)
}
