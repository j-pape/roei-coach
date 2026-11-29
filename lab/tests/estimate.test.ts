import { describe, expect, it } from 'vitest'
import { fuse, pointFuse } from '../src/analysis'

describe('fuse (meerdere schatters, één selectie)', () => {
  const o = pointFuse(1)
  it('kiest de eerste bruikbare als er maar één is en meldt de bron', () => {
    const r = fuse([{ value: null, confidence: 0.9, source: 'a' }, { value: { x: 1, y: 2 }, confidence: 0.5, source: 'b' }], o)!
    expect(r.source).toBe('b')
    expect(r.value).toEqual({ x: 1, y: 2 })
    expect(r.confidence).toBeCloseTo(0.5, 9)
  })
  it('combineert eensgezinde schatters vertrouwensgewogen met hoger vertrouwen', () => {
    const r = fuse([{ value: { x: 0, y: 0 }, confidence: 0.6, source: 'a' }, { value: { x: 0.5, y: 0 }, confidence: 0.3, source: 'b' }], o)!
    expect(r.source).toBe('a+b')
    expect(r.value.x).toBeCloseTo((0 * 0.6 + 0.5 * 0.3) / 0.9, 9)
    expect(r.confidence).toBeGreaterThan(0.6)
  })
  it('verlaagt het vertrouwen bij onenigheid en noemt de afwijkende bron; onDisagree kan de winnaar wisselen', () => {
    const a = { value: { x: 0, y: 0 }, confidence: 0.8, source: 'a' }
    const b = { value: { x: 5, y: 0 }, confidence: 0.5, source: 'b' }
    const r1 = fuse([a, b], { ...o, disagreementPenalty: 0.5 })!
    expect(r1.source).toBe('a (oneens: b)')
    expect(r1.confidence).toBeCloseTo(0.4, 9)
    const r2 = fuse([a, b], { ...o, onDisagree: (_p, others) => others[0]! })!
    expect(r2.source).toBe('b (oneens: a)')
    expect(r2.value.x).toBe(5)
  })
  it('valt terug in prioriteit als de beste wegvalt en geeft null zonder kandidaten', () => {
    expect(fuse([{ value: null, confidence: 1, source: 'a' }], o)).toBeNull()
    expect(fuse([{ value: { x: 1, y: 1 }, confidence: 0.1, source: 'a' }, { value: { x: 1, y: 1 }, confidence: 0.4, source: 'b' }], { ...o, minConfidence: 0.3 })!.source).toBe('b')
  })
})
