import { describe, expect, it } from 'vitest'
import { OneEuroFilter, smoothFrames } from '../src/analysis/oneEuro'
import type { RawFrame } from '../src/analysis/types'
import { gauss, rng } from './helpers/synthetic'

const P = { minCutoffHz: 1.0, beta: 0, dCutoffHz: 1.0 }

describe('OneEuroFilter', () => {
  it('geeft de eerste waarde ongewijzigd terug', () => {
    expect(new OneEuroFilter(P).filter(3.5, 0)).toBe(3.5)
  })

  it('laat een constante waarde ongemoeid', () => {
    const f = new OneEuroFilter(P)
    let y = 0
    for (let i = 0; i < 50; i++) y = f.filter(2, i / 30)
    expect(y).toBeCloseTo(2, 10)
  })

  it('vermindert ruis op een stilstaand signaal sterk', () => {
    const rand = rng(7)
    const f = new OneEuroFilter({ minCutoffHz: 1.0, beta: 0, dCutoffHz: 1.0 })
    const noisy: number[] = []
    const out: number[] = []
    for (let i = 0; i < 300; i++) {
      const x = 0.5 + 0.02 * gauss(rand)
      noisy.push(x)
      out.push(f.filter(x, i / 30))
    }
    const sd = (a: number[]) => {
      const m = a.reduce((s, v) => s + v, 0) / a.length
      return Math.sqrt(a.reduce((s, v) => s + (v - m) ** 2, 0) / a.length)
    }
    expect(sd(out.slice(30))).toBeLessThan(0.5 * sd(noisy.slice(30)))
  })

  it('volgt een snelle sprong met hogere beta sneller', () => {
    const lag = (beta: number) => {
      const f = new OneEuroFilter({ minCutoffHz: 1.0, beta, dCutoffHz: 1.0 })
      for (let i = 0; i < 30; i++) f.filter(0, i / 30)
      let y = 0
      for (let i = 30; i < 40; i++) y = f.filter(1, i / 30)
      return 1 - y
    }
    expect(lag(50)).toBeLessThan(lag(0))
  })

  it('negeert een niet-oplopende tijdstap', () => {
    const f = new OneEuroFilter(P)
    f.filter(1, 1)
    expect(f.filter(5, 1)).toBe(1)
  })
})

describe('smoothFrames', () => {
  const pose = (x: number) => Array.from({ length: 33 }, () => [x, 0.5, 0, 0.9] as [number, number, number, number])
  it('bewaart ruwe waarden en filtert x,y,z maar niet de zichtbaarheid', () => {
    const raw: RawFrame[] = [0, 1, 2].map((i) => ({ index: i, timeSec: i / 30, persons: [pose(i % 2 ? 0.6 : 0.4)] }))
    const out = smoothFrames(raw, { minCutoffHz: 1, beta: 0, dCutoffHz: 1 })
    expect(out[1]!.persons[0]!.raw[0]![0]).toBe(0.6)
    expect(out[1]!.persons[0]!.smoothed[0]![0]).toBeLessThan(0.6)
    expect(out[1]!.persons[0]!.smoothed[0]![3]).toBe(0.9)
  })

  it('start opnieuw na een lange onderbreking zonder persoon', () => {
    const raw: RawFrame[] = [
      { index: 0, timeSec: 0, persons: [pose(0.2)] },
      { index: 1, timeSec: 2, persons: [pose(0.8)] },
    ]
    const out = smoothFrames(raw, { minCutoffHz: 1, beta: 0, dCutoffHz: 1 })
    expect(out[1]!.persons[0]!.smoothed[0]![0]).toBe(0.8)
  })
})
