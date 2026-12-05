// Onderzoek naar de definitie van catch en finish: welk signaal valt het best samen met de events van de coach (blad in/uit het water), en geeft dat de juiste haal:recover-verhouding?
// Invoer: de ruwe landmarks per beeld uit live-signal-run.mjs (eval/out/live/<model>-<fps>/<clip>.json, niet in git; heavy-30, full-30, full-15, ...) en de ground truth (eval/groundtruth/<clip>.json).
// Werkwijze: de app-detectie (handpositie, extrema) geeft per haal een anker (catch, finish, volgende catch). Elke kandidaat zoekt zijn eigen kenmerk in een venster rond dat anker
// (geen ground truth in de detectie), en wordt daarna vergeleken met de coach-events. Kandidaten met een afgestelde parameter worden leave-one-clip-out gescoord.
// Gebruik: node eval/catch-finish-eval.mjs [--configs heavy-30,full-30,full-15] [--clips J03,J06,J06-boeg,J07] [--twopass]   (vereist `npm run build:analysis`)
// Uitvoer: eval/out/catch-finish/report.md en results.json.
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { CANDIDATES, PAIRS } from './catch-finish-candidates.mjs'

const args = process.argv.slice(2)
const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
const EVAL = import.meta.dirname
const OUT = join(EVAL, 'out', 'catch-finish')
const CONFIGS = flag('configs', 'heavy-30,full-30,full-15,lite-30,heavy-15').split(',')
const CLIPS = flag('clips', 'J03,J06,J06-boeg,J07').split(',')
const TWOPASS = args.includes('--twopass')
const core = await import(pathToFileURL(join(EVAL, '.build', 'analysis.mjs')).href)
const load = (p) => JSON.parse(readFileSync(join(EVAL, p), 'utf8'))
const PARAMS = core.withDefaults({})
const TOL = 0.4

const med = (a) => { if (!a.length) return NaN; const s = [...a].sort((x, y) => x - y); const n = s.length; return n % 2 ? s[n >> 1] : (s[n / 2 - 1] + s[n / 2]) / 2 }
const p90 = (a) => { if (!a.length) return NaN; const s = [...a].sort((x, y) => x - y); return s[Math.min(s.length - 1, Math.floor(0.9 * (s.length - 1) + 0.5))] }
const mean = (a) => (a.length ? a.reduce((x, y) => x + y, 0) / a.length : NaN)
const f0 = (x) => (Number.isFinite(x) ? String(Math.round(x)) : '-')
const f2 = (x) => (Number.isFinite(x) ? x.toFixed(2) : '-')

function gtStrokes(gt) {
  const c = gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec).sort((a, b) => a - b)
  const f = gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec).sort((a, b) => a - b)
  const gaps = gt.unannotatedRanges ?? []
  const out = []
  for (let i = 0; i + 1 < c.length; i++) {
    const dur = c[i + 1] - c[i]
    if (dur < 1 || dur > 6) continue
    if (gaps.some(([a, b]) => c[i] <= b && c[i + 1] >= a)) continue
    const fin = f.find((t) => t > c[i] && t < c[i + 1])
    if (fin === undefined) continue
    out.push({ c: c[i], f: fin, n: c[i + 1] })
  }
  return out
}

/** Signalen van een clip voor de kandidaten (gladgestreken landmarks, richting en zijde van de app). */
function prepare(cfg, clip) {
  const r = load(`out/live/${cfg}/${clip}.json`)
  const gt = load(`groundtruth/${clip}.json`)
  const raw = r.frames.map((f) => ({ index: f.index, timeSec: f.timeSec, persons: f.persons }))
  const params = { ...PARAMS, smoothing: { ...PARAMS.smoothing, twoPass: TWOPASS } }
  const a = core.analyse(raw, { width: r.video.width, height: r.video.height }, params)
  const tr = a.tracks[0]
  const dir = tr.direction
  const idx = core.SIDE_INDICES[tr.side]
  const W = r.video.width, H = r.video.height
  const n = a.frames.length
  const t = a.frames.map((f) => f.timeSec)
  const S = { t, fps: r.fps, gauss: core.gaussSmooth }
  const keys = ['hx', 'hy', 'hyh', 'hya', 'hipx', 'kneeA', 'elbA', 'shx', 'wrx', 'ankx']
  for (const k of keys) S[k] = new Array(n).fill(null)
  for (let i = 0; i < n; i++) {
    const P = a.frames[i].persons[0]?.smoothed
    if (!P) continue
    const g = (j) => (P[j][3] >= PARAMS.signals.minVisibility ? { x: P[j][0] * W, y: P[j][1] * H } : null)
    const sh = g(idx.shoulder), el = g(idx.elbow), wr = g(idx.wrist), hp = g(idx.hip), kn = g(idx.knee), an = g(idx.ankle)
    if (!sh || !hp) continue
    const T = Math.hypot(sh.x - hp.x, sh.y - hp.y)
    if (T < 1e-6) continue
    if (wr) { S.hx[i] = (dir * (wr.x - hp.x)) / T; S.hy[i] = -(wr.y - sh.y) / T; S.hyh[i] = -(wr.y - hp.y) / T; S.hya[i] = -wr.y / T; S.wrx[i] = (dir * (wr.x - sh.x)) / T }
    if (an) S.hipx[i] = (dir * (hp.x - an.x)) / T
    if (kn && an) S.kneeA[i] = core.angleAt(hp, kn, an)
    if (el && wr) S.elbA[i] = core.angleAt(sh, el, wr)
    S.shx[i] = (dir * (sh.x - hp.x)) / T
  }
  // de implementatie in de analyse (optie strokes.eventDefinition = 'blade'): zelfde ankers, verfijnde events
  const b = core.analyse(raw, { width: r.video.width, height: r.video.height }, { ...params, strokes: { ...params.strokes, eventDefinition: 'blade' } })
  S.implCatches = b.strokes.catches.map((e) => e.timeSec)
  S.implFinishes = b.strokes.finishes.map((e) => e.timeSec)
  const app = a.strokes.strokes.map((s) => ({ c: s.catchTimeSec, f: s.finishTimeSec, n: s.nextCatchTimeSec }))
  return { clip, cfg, S, app, gt: gtStrokes(gt), nGtEvents: gt.events.length, nGtCatch: gt.events.filter((e) => e.type === 'catch').length, nGtFinish: gt.events.filter((e) => e.type === 'finish').length, dir, side: tr.side, core }
}

/** Koppelt GT-halen aan app-halen (catch binnen TOL) en past per kandidaat de catch- en finish-regel toe. */
function evaluate(prep, catchCand, finishCand, cp, fp) {
  const used = new Set()
  const rows = []
  for (const g of prep.gt) {
    let best = -1, bd = Infinity
    prep.app.forEach((d, i) => { const e = Math.abs(d.c - g.c); if (!used.has(i) && e < bd) { best = i; bd = e } })
    if (best < 0 || bd > TOL) { rows.push({ g, missed: true }); continue }
    used.add(best)
    const d = prep.app[best]
    const cc = catchCand.fn(prep.S, d.c, cp, 'catch')
    const ff = finishCand.fn(prep.S, d.f, fp, 'finish')
    const nn = catchCand.fn(prep.S, d.n, cp, 'catch')
    rows.push({ g, d, c: cc, f: ff, n: nn })
  }
  return rows
}

function summarise(rows) {
  const ok = rows.filter((r) => !r.missed)
  const valid = ok.filter((r) => Number.isFinite(r.c) && Number.isFinite(r.f) && Number.isFinite(r.n) && r.f > r.c && r.n > r.f)
  const cErr = ok.filter((r) => Number.isFinite(r.c)).map((r) => (r.c - r.g.c) * 1000)
  const fErr = ok.filter((r) => Number.isFinite(r.f)).map((r) => (r.f - r.g.f) * 1000)
  // verhouding recover/haal (de "1 : x"); bias en fout per haal
  const rr = (s) => (s.n - s.f) / (s.f - s.c)
  const gtR = valid.map((r) => rr({ c: r.g.c, f: r.g.f, n: r.g.n }))
  const cdR = valid.map((r) => rr(r))
  const spm = valid.map((r) => Math.abs(60 / (r.n - r.c) - 60 / (r.g.n - r.g.c)))
  const share = valid.map((r) => ((r.f - r.c) / (r.n - r.c) - (r.g.f - r.g.c) / (r.g.n - r.g.c)) * 100)
  const agg = (f) => valid.reduce((a, r) => a + (f(r).n - f(r).f), 0) / valid.reduce((a, r) => a + (f(r).f - f(r).c), 0)
  return { n: rows.length, matched: ok.length, valid: valid.length, aggRatio: agg((r) => r), gtAgg: agg((r) => r.g), cErr, fErr, gtRatio: mean(gtR), ratio: mean(cdR), ratioMeanAbsErr: mean(valid.map((r, i) => Math.abs(cdR[i] - gtR[i]))), shareErr: share, spmErr: spm }
}

const pad = (s, n) => String(s).padEnd(n)
const results = {}
const md = []
md.push('# Catch en finish: definitie tegen de events van de coach\n')
md.push(`Gegenereerd door \`eval/catch-finish-eval.mjs\` (configs ${CONFIGS.join(', ')}; ${TWOPASS ? 'zero-phase' : 'causaal'} gladstrijken; ankers = app-detectie op de handpositie). Fouten = kandidaat min coach, positief = te laat.\n`)

for (const cfg of CONFIGS) {
  const preps = []
  for (const c of CLIPS) { try { preps.push(prepare(cfg, c)) } catch (e) { console.error(`${cfg}/${c}: ${e.message}`) } }
  if (!preps.length) continue
  md.push(`\n## Config ${cfg}\n`)
  md.push('Coach-annotatie en app-halen per clip: ' + preps.map((p) => `${p.clip} ${p.nGtCatch} catches / ${p.nGtFinish} finishes, ${p.gt.length} volledige halen, app ${p.app.length}`).join('; ') + '\n')
  results[cfg] = { catch: {}, finish: {}, ratio: {} }
  for (const kind of ['catch', 'finish']) {
    const cands = CANDIDATES.filter((x) => x.kind === kind)
    md.push(`\n### ${kind}: tijdfout per kandidaat (ms)\n`)
    md.push(`| kandidaat | n | mediaan |fout| / p90 | mediaan met teken per clip (${preps.map((p) => p.clip).join(', ')}) | spreiding tussen clips (max-min) |`)
    md.push('|---|---|---|---|---|')
    for (const cand of cands) {
      // leave-one-clip-out voor kandidaten met een parameterrooster: kies de parameter op de andere clips (mediaan |fout|), toets op de weggelaten clip
      const grid = cand.grid ?? [undefined]
      const score = (rows) => med(summarise(rows)[kind === 'catch' ? 'cErr' : 'fErr'].map(Math.abs))
      const rowsFor = (prep, p) => (kind === 'catch' ? evaluate(prep, cand, CANDIDATES.find((x) => x.id === 'F0'), p, undefined) : evaluate(prep, CANDIDATES.find((x) => x.id === 'C0'), cand, undefined, p))
      const per = {}
      const chosen = {}
      for (const prep of preps) {
        let bestP = grid[0]
        if (grid.length > 1 && preps.length > 1) {
          let bs = Infinity
          for (const p of grid) {
            const sc = med(preps.filter((q) => q !== prep).flatMap((q) => summarise(rowsFor(q, p))[kind === 'catch' ? 'cErr' : 'fErr'].map(Math.abs)))
            if (sc < bs) { bs = sc; bestP = p }
          }
        }
        chosen[prep.clip] = bestP
        per[prep.clip] = summarise(rowsFor(prep, bestP))[kind === 'catch' ? 'cErr' : 'fErr']
      }
      const all = Object.values(per).flat()
      const meds = Object.values(per).map(med).filter(Number.isFinite)
      const ps = grid.length > 1 ? ` (LOCO; gekozen ${preps.map((p) => `${chosen[p.clip]}`).join('/')})` : ''
      md.push(`| ${cand.id} ${cand.label}${ps} | ${all.length} | ${f0(med(all.map(Math.abs)))} / ${f0(p90(all.map(Math.abs)))} | ${preps.map((p) => f0(med(per[p.clip]))).join(' / ')} | ${f0(Math.max(...meds) - Math.min(...meds))} |`)
      results[cfg][kind][cand.id] = { medAbs: med(all.map(Math.abs)), p90Abs: p90(all.map(Math.abs)), perClipSigned: Object.fromEntries(preps.map((p) => [p.clip, med(per[p.clip])])), spread: Math.max(...meds) - Math.min(...meds), chosen }
    }
  }
  // verhouding: combinaties van een catch- en een finishkandidaat
  md.push(`\n### Verhouding haal : recover per clip (gemiddelde som recover / som haal over de gematchte halen, dus "1 : x"; coach op dezelfde halen tussen haakjes)\n`)
  md.push(`| catch + finish | ${preps.map((p) => `${p.clip}`).join(' | ')} | gem. abs fout verhouding per haal | gem. abs fout aandeel haal (%-punt) | bias aandeel haal (%-punt) | SPM-fout per haal (gem. abs) |`)
  md.push(`|---|${preps.map(() => '---|').join('')}---|---|---|---|`)
  const pairs = PAIRS
  for (const [ci, fi] of pairs) {
    const cc = CANDIDATES.find((x) => x.id === ci), ff = CANDIDATES.find((x) => x.id === fi)
    const cells = [], errs = [], shares = [], sharesS = [], spms = []
    for (const prep of preps) {
      const choose = (cand, kind) => {
        const grid = cand.grid ?? [undefined]
        if (grid.length === 1 || preps.length === 1) return grid[0]
        let bs = Infinity, bp = grid[0]
        for (const p of grid) {
          const sc = med(preps.filter((q) => q !== prep).flatMap((q) => summarise(kind === 'catch' ? evaluate(q, cand, CANDIDATES.find((x) => x.id === 'F0'), p, undefined) : evaluate(q, CANDIDATES.find((x) => x.id === 'C0'), cand, undefined, p))[kind === 'catch' ? 'cErr' : 'fErr'].map(Math.abs)))
          if (sc < bs) { bs = sc; bp = p }
        }
        return bp
      }
      const s = summarise(evaluate(prep, cc, ff, choose(cc, 'catch'), choose(ff, 'finish')))
      cells.push(`${f2(s.aggRatio)} (${f2(s.gtAgg)}), n=${s.valid}/${s.n}`)
      errs.push(...Array(s.valid).fill(s.ratioMeanAbsErr))
      shares.push(...s.shareErr.map(Math.abs)); sharesS.push(...s.shareErr); spms.push(...s.spmErr)
      results[cfg].ratio[`${ci}+${fi}/${prep.clip}`] = { ratio: s.ratio, gt: s.gtRatio, n: s.valid, of: s.n, absErr: s.ratioMeanAbsErr }
    }
    md.push(`| ${ci}+${fi} | ${cells.join(' | ')} | ${f2(mean(errs))} | ${f1(mean(shares))} | ${f1(mean(sharesS))} | ${f2(mean(spms))} |`)
  }
}
function f1(x) { return Number.isFinite(x) ? x.toFixed(1) : '-' }
mkdirSync(OUT, { recursive: true })
let concl = ''
try { concl = readFileSync(join(EVAL, 'catch-finish-conclusies.md'), 'utf8') + '\n' } catch { /* optioneel */ }
writeFileSync(join(OUT, 'report.md'), concl + md.join('\n') + '\n')
writeFileSync(join(OUT, 'results.json'), JSON.stringify(results, null, 1))
console.log(md.join('\n'))
