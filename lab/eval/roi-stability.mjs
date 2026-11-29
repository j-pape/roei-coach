// Variatie van de ROI-breedte in "rustige" stukken van een export. Per schuivend venster van 75 frames (2,5 s, ongeveer een haal)
// waarin elk frame een persoon had en t >= 3 s: piek-tot-piek in % van de mediaan. Gerapporteerd: mediaan en maximum over de vensters,
// plus de piek-tot-piek over alle rustige frames (bevat ook echte afstandsveranderingen, bijv. een naderende boot).
// Gebruik: node eval/roi-stability.mjs <map met json> [<id,id,...>] [--mode roi]
import { readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'

const dir = process.argv[2]
const ids = process.argv[3] && !process.argv[3].startsWith('--') ? process.argv[3].split(',') : null
const modeArg = process.argv.includes('--mode') ? process.argv[process.argv.indexOf('--mode') + 1] : 'roi'
const q = (a, p) => { const s = [...a].sort((x, y) => x - y); return s[Math.floor((s.length - 1) * p)] }
const rows = []
for (const f of readdirSync(dir).filter((n) => n.endsWith('.roei.json')).sort()) {
  const [id, rest] = [f.slice(0, 2), f.slice(3).replace('.roei.json', '')]
  if (ids && !ids.includes(id)) continue
  if (rest !== modeArg) continue
  const doc = JSON.parse(readFileSync(join(dir, f), 'utf8'))
  const hits = doc.frames.map((fr) => fr.persons.length > 0)
  const ws = doc.frames.map((fr) => (fr.rois?.[0] ?? fr.roi)?.w ?? null)
  const WIN = 75
  const per = []
  const all = []
  for (let i = WIN; i <= doc.frames.length; i++) {
    const seg = ws.slice(i - WIN, i)
    if (doc.frames[i - WIN].timeSec < 3 || seg.some((v) => v === null) || !hits.slice(i - WIN, i).every(Boolean)) continue
    const med = q(seg, 0.5)
    per.push((100 * (Math.max(...seg) - Math.min(...seg))) / med)
    all.push(...seg)
  }
  if (per.length < 5) { rows.push(`| ${id} | ${rest} | ${per.length} | – | – | – |`); continue }
  const full = (100 * (Math.max(...all) - Math.min(...all))) / q(all, 0.5)
  rows.push(`| ${id} | ${rest} | ${per.length} | ${q(per, 0.5).toFixed(1)} | ${Math.max(...per).toFixed(1)} | ${full.toFixed(1)} |`)
}
console.log('| # | modus | rustige vensters | p2p per 2,5 s: mediaan % | maximum % | p2p over alle rustige frames % |')
console.log('|---|---|---|---|---|---|')
console.log(rows.join('\n'))
