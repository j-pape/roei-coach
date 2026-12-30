import type { Boat, Sim } from './model.js'
type Ctx = CanvasRenderingContext2D
export const FONT: string
export function createDraw(strings: object): {
  frame(c: Ctx, w: number, h: number, id: string, mode: string, tau: number, rid: string, cid: string, m?: number): void
  zij(c: Ctx, w: number, h: number, b: Boat, q: object): void
  vaart(c: Ctx, w: number, h: number, b: Boat, mode: string, rid: string, cid: string, q: object, m?: number): void
  plot(c: Ctx, x: number, y: number, w: number, h: number, sim: Sim, options?: { ref?: Sim | null }): void
  height(w: number): number
  wide(w: number): boolean
  ms(v: number): string
  txt(c: Ctx, s: string | number, x: number, y: number, size: number, col: string, weight?: number, align?: CanvasTextAlign): void
}
