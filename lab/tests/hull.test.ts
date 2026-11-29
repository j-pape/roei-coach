import { describe, expect, it } from 'vitest'
import { DEFAULT_HULL, DEFAULT_TAP_TRACK, HullTracker, buildPyramid, detectCorners, trackPoints, type GrayImage } from '../src/analysis'
import { rng } from './helpers/synthetic'

/** Gladde pseudo-willekeurige textuur als som van sinussen; exact te verschuiven met subpixelnauwkeurigheid. */
function makeTexture(seed: number, n = 14, scale = 1) {
  const r = rng(seed)
  const waves = Array.from({ length: n }, () => ({
    a: 18 + 22 * r(),
    kx: scale * (0.15 + 0.5 * r()) * (r() < 0.5 ? -1 : 1),
    ky: scale * (0.15 + 0.5 * r()) * (r() < 0.5 ? -1 : 1),
    ph: 2 * Math.PI * r(),
  }))
  return (x: number, y: number) => 140 + waves.reduce((s, w) => s + w.a * Math.sin(w.kx * x + w.ky * y + w.ph), 0) / Math.sqrt(n / 2)
}

const clamp = (v: number) => Math.max(0, Math.min(255, Math.round(v)))

function crop(region: { x0: number; y0: number; x1: number; y1: number }, f: (x: number, y: number) => number): GrayImage {
  const w = region.x1 - region.x0, h = region.y1 - region.y0
  const data = new Uint8Array(w * h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) data[y * w + x] = clamp(f(region.x0 + x, region.y0 + y))
  return { data, width: w, height: h, ox: region.x0, oy: region.y0 }
}

describe('trackPoints (pyramidale Lucas-Kanade)', () => {
  const tex = makeTexture(3)
  const region = { x0: 0, y0: 0, x1: 240, y1: 160 }
  const pts = [] as { x: number; y: number }[]
  for (let y = 50; y <= 110; y += 20) for (let x = 60; x <= 180; x += 20) pts.push({ x, y })

  it('subpixelnauwkeurig bij een kleine verschuiving', () => {
    const dx = 1.37, dy = -0.62
    const a = buildPyramid(crop(region, tex)), b = buildPyramid(crop(region, (x, y) => tex(x - dx, y - dy)))
    const r = trackPoints(a, b, pts)
    expect(r.ok.every(Boolean)).toBe(true)
    const errs = r.pts.map((p, i) => Math.hypot(p.x - pts[i]!.x - dx, p.y - pts[i]!.y - dy))
    errs.sort((x, y) => x - y)
    expect(errs[Math.floor(errs.length / 2)]!).toBeLessThan(0.12)
    expect(errs[errs.length - 1]!).toBeLessThan(0.5)
  })

  it('grote verschuiving dankzij de piramide (12 px, gladde textuur)', () => {
    const dx = -11.6, dy = 4.3
    const smooth = makeTexture(9, 14, 0.3)
    const a = buildPyramid(crop(region, smooth)), b = buildPyramid(crop(region, (x, y) => smooth(x - dx, y - dy)))
    const r = trackPoints(a, b, pts)
    const good = r.pts.filter((p, i) => r.ok[i] && Math.hypot(p.x - pts[i]!.x - dx, p.y - pts[i]!.y - dy) < 0.3)
    expect(good.length).toBeGreaterThan(pts.length * 0.8)
  })

  it('werkt met een andere uitsnede-oorsprong in het tweede beeld', () => {
    const dx = 2.2, dy = 0.4
    const a = buildPyramid(crop(region, tex))
    const b = buildPyramid(crop({ x0: 20, y0: 10, x1: 260, y1: 170 }, (x, y) => tex(x - dx, y - dy)))
    const r = trackPoints(a, b, pts)
    const errs = r.pts.map((p, i) => (r.ok[i] ? Math.hypot(p.x - pts[i]!.x - dx, p.y - pts[i]!.y - dy) : 99)).sort((x, y) => x - y)
    expect(errs[Math.floor(errs.length / 2)]!).toBeLessThan(0.15)
  })

  it('geeft ok=false voor een punt dat uit het beeld loopt of in een vlak gebied ligt', () => {
    const flat = buildPyramid(crop(region, () => 128))
    const r = trackPoints(flat, flat, [{ x: 100, y: 80 }, { x: 2, y: 2 }])
    expect(r.ok).toEqual([false, false])
  })
})

describe('detectCorners', () => {
  const tex = makeTexture(5)
  const img = crop({ x0: 100, y0: 40, x1: 340, y1: 140 }, tex)
  it('vindt punten met minimale afstand en respecteert het masker', () => {
    const mask = new Uint8Array(img.width * img.height)
    for (let y = 0; y < img.height; y++) for (let x = 0; x < img.width / 2; x++) mask[y * img.width + x] = 1
    const c = detectCorners(img, mask, 80, 0.004, 6)
    expect(c.length).toBeGreaterThan(20)
    for (const p of c) expect(p.x - img.ox).toBeLessThan(img.width / 2 + 1)
    for (let i = 0; i < c.length; i++) for (let j = i + 1; j < c.length; j++) expect(Math.hypot(c[i]!.x - c[j]!.x, c[i]!.y - c[j]!.y)).toBeGreaterThanOrEqual(6)
    expect(c.every((p) => p.x >= img.ox && p.y >= img.oy)).toBe(true)
  })
})

describe('HullTracker', { timeout: 60000 }, () => {
  const hullTex = makeTexture(11)
  const bodyTex = makeTexture(23) // vast in het beeld: beweegt NIET met de boot
  const W = 900, H = 400
  const hip = { x: 450, y: 200 }
  const T = 50
  const body = { x0: 430, y0: 120, x1: 520, y1: 220 }
  const hullRows = [hip.y - 0.3 * T, hip.y + 0.75 * T]

  /** Frame: romp (beweegt met de boot) in de strook, lichaam (vast in het beeld) in de omlijning, achtergrond (vast) buiten de strook. */
  const intensity = (tx: number, ty: number, vanish = false) => (x: number, y: number): number => {
    if (x >= body.x0 && x <= body.x1 && y >= body.y0 && y <= body.y1) return 60 + 0.5 * bodyTex(x, y)
    if (y >= hullRows[0]! - 2 && y <= hullRows[1]! + 2) return vanish ? 170 : 175 + 0.8 * (hullTex(x - tx, y - ty) - 140)
    return 90 + 0.5 * bodyTex(x * 0.7, y * 0.7) // achtergrond (water/riet): donkerder, vast
  }
  const hint = (i: number) => ({ timeSec: i / 30, hip, torsoPx: T, body })

  function run(seq: { tx: number; ty: number; vanish?: boolean }[]) {
    const tr = new HullTracker()
    return seq.map((s, i) => {
      const reg = tr.cropRegion(hint(i), W, H)!
      return tr.update(crop(reg, intensity(s.tx, s.ty, s.vanish)), hint(i))
    })
  }

  it('volgt een boot die met subpixelstappen beweegt (het vaste lichaam en de achtergrond sturen de schatting niet)', () => {
    const seq = Array.from({ length: 40 }, (_, i) => ({ tx: 0.83 * i + 0.4 * Math.sin(i / 3), ty: -0.21 * i }))
    const out = run(seq)
    expect(out[0]!.ok).toBe(true)
    for (let i = 1; i < out.length; i++) {
      expect(out[i]!.ok).toBe(true)
      expect(Math.abs(out[i]!.tx - (seq[i]!.tx - seq[0]!.tx))).toBeLessThan(0.35)
      expect(Math.abs(out[i]!.ty - (seq[i]!.ty - seq[0]!.ty))).toBeLessThan(0.35)
    }
    expect(out[39]!.inliers).toBeGreaterThan(15)
  })

  it('zet ok=false bij een kenmerkloze romp, schuift door en pakt het volgen daarna weer op', () => {
    const seq = Array.from({ length: 40 }, (_, i) => ({ tx: 0.6 * i, ty: 0, vanish: i >= 15 && i < 22 }))
    const out = run(seq)
    for (let i = 15; i < 22; i++) expect(out[i]!.ok).toBe(false)
    expect(out[14]!.ok).toBe(true)
    expect(out.slice(26).every((o) => o.ok)).toBe(true)
  })
})

describe('HullTracker: getikt bootpunt (tap)', () => {
  const tex = makeTexture(5, 16, 0.6)
  const W = 700, H = 400, T = 60
  // boot schuift 2,5 px per frame naar links; een ander object (de "riem") beweegt snel in de andere richting vlak bij het punt
  const frame = (i: number) => (x: number, y: number) => {
    const boat = tex(x + 2.5 * i, y)
    const oar = Math.abs(y - 205) < 4 && Math.abs(x - (380 + 9 * i)) < 40 ? 250 : null
    return oar ?? boat
  }
  const run = (tap: { x: number; y: number } | null) => {
    const tr = new HullTracker(tap ? DEFAULT_TAP_TRACK : DEFAULT_HULL, tap)
    let last = { tx: 0, ty: 0, ok: false, inliers: 0 }
    for (let i = 0; i < 25; i++) {
      const hip = { x: 350 - 1.25 * i, y: 200 }
      const hint = { timeSec: i / 30, hip, torsoPx: T, body: { x0: hip.x - 30, y0: hip.y - 100, x1: hip.x + 40, y1: hip.y + 20 } }
      const r = tr.cropRegion(hint, W, H)!
      last = tr.update(crop(r, frame(i)), hint)
    }
    return last
  }
  it('volgt het punt op de boot en laat zich niet meeslepen door een snel bewegend object', () => {
    const s = run({ x: 420, y: 215 })
    expect(s.ok).toBe(true)
    expect(s.tx).toBeCloseTo(-2.5 * 24, 0)
    expect(Math.abs(s.ty)).toBeLessThan(0.5)
  })
  it('de uitsnede is een kleine schijf rond het punt (veel kleiner dan de romp-strook)', () => {
    const tap = new HullTracker(DEFAULT_TAP_TRACK, { x: 420, y: 215 })
    const hull = new HullTracker(DEFAULT_HULL)
    const hint = { hip: { x: 350, y: 200 }, torsoPx: T }
    const a = tap.cropRegion(hint, W, H)!, b = hull.cropRegion(hint, W, H)!
    expect((a.x1 - a.x0) * (a.y1 - a.y0)).toBeLessThan(0.5 * (b.x1 - b.x0) * (b.y1 - b.y0))
    expect(a.x0).toBeLessThanOrEqual(420)
    expect(a.x1).toBeGreaterThanOrEqual(420)
  })
  it('na een kort gat blijft de doorgeschoven verplaatsing staan (geen sprong naar het heupgemiddelde)', () => {
    const tap = { x: 420, y: 215 }
    const gapRun = (params: typeof DEFAULT_TAP_TRACK) => {
      const tr = new HullTracker(params, tap)
      const ts: number[] = []
      for (let i = 0; i < 20; i++) {
        const hip = { x: 350 - 1.25 * i, y: 200 }
        const hint = { timeSec: i / 30, hip, torsoPx: T, body: null }
        const r = tr.cropRegion(hint, W, H)!
        // frames 10-12: ruis (volgen mislukt)
        const f = i >= 10 && i <= 12 ? makeTexture(99 + i, 14, 0.5) : frame(i)
        ts.push(tr.update(crop(r, f), hint).tx)
      }
      return ts
    }
    const keep = gapRun(DEFAULT_TAP_TRACK)
    // werkelijk: -2,5 px per frame; na het gat is de afwijking klein (alleen de extrapolatie met het heupgemiddelde)
    const err = (ts: number[]) => Math.abs(ts[19]! - -2.5 * 19)
    expect(err(keep)).toBeLessThan(12)
  })
})
