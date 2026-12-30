import type { Boat } from './model.js'
import type { createDraw } from './draw.js'
type Ctx = CanvasRenderingContext2D
type Txt = ReturnType<typeof createDraw>['txt']
export interface StrokeRow { n: number; speed: number; split: string; slip: number; watts: number; energy: { aerobic: number; fast: number; lactate: number } }
export const ENERGY_COLOURS: { aerobic: string; fast: string; lactate: string }
export interface ShapeLine { name: string; points: [number, number][]; style: 'good' | 'best' | 'chosen' }
export function drawStrokes(txt: Txt, labels: { speed: string; slip: string; watts: string; stroke: string }, c: Ctx, w: number, h: number, rows: StrokeRow[]): void
export function drawShapes(txt: Txt, labels: { force: string; catchAngle: string; square: string; finishAngle: string }, c: Ctx, w: number, h: number, boat: Boat, lines: ShapeLine[]): void
