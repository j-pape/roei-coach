import type { Boat } from './model.js'
export interface Range { min: number; max: number; step: number; initial: number }
export const POWER: Range
export const MASS: Range
export const RATE: Range
export const LENGTH: { min: number; max: number; step: number }
export const CUSTOM_STROKES: number
export type PresetId = 'long' | 'build' | 'half' | 'five'
export type Side = 'both' | 'catch'
export type Curve = 'goed' | 'laat' | 'piek' | 'slip'
export const PRESETS: { id: PresetId; lengths: number[] }[]
export const SIDES: Side[]
export type ForceId = 'equal' | 'build'
export const FACTOR: { min: number; max: number; step: number }
export const FORCE_PRESETS: { id: ForceId; factors: number[] }[]
export function forcesFor(force: number, factors: number[]): number[]
export const HANDLE_TO_FOOT: { low: number; mid: number; high: number }
export const MOVING_BODY: number
export function squatKg(force: number, mass: number): { kg: number; low: number; high: number }
export const CURVES: Curve[]
export const KNOTS: number[]
export const SHAPE_LENGTHS: number[]
export const FULL_RECOVERY: number
export function scaledRecovery(arcShare: number): number
export type Arc = [number, number]
export interface Stroke {
  n: number; length: number; arc: Arc; driveTime: number; handleSpeed: number; peakForce: number; meanForce: number
  work: number; watts: number; driveWatts: number; slip: number; v: number; x: number; T: number; speed: number; rate: number; distance: number; time: number
}
export interface Start { strokes: Stroke[]; watts: number; speed: number; rate: number; t10: number; t50: number; t100: number; n95: number }
export interface Config {
  boat: string; forces: number[]; mass?: number; rate?: number; lengths?: number[]; side?: Side; curve?: Curve; count?: number
  recovery?: (arcShare: number) => number
}
export interface Line { points: [number, number][]; loss: number }
export interface Comparison { good: Line; best: Line; chosen?: Line; speed?: number }
export function boatOf(id: string): Boat
export function arcOf(b: Boat, length?: number, side?: Side): Arc
export function shapeOf(inner: number[]): (p: number) => number
export function area(f: (p: number) => number): number
export function curveFor(id: string, curve: Curve, n: number, length?: number, side?: Side): (p: number) => number
export function simulate(config: Config): Start
export function solveForce(boat: string, watts: number, mass?: number, rate?: number): number
export type ScaleId = 'watts' | 'between' | 'perKg'
export const WEIGHTS: number[]
export const POWER_SCALES: { id: ScaleId; exponent: number }[]
export interface WeightRow { mass: number; watts: number; t10: number; t100: number; speed: number }
export function weightRows(config: Omit<Config, 'forces' | 'mass'> & { factors?: number[] }, power: number, exponent: number): WeightRow[]
export const PLAN: { power: Range; ratio: Range; settle: Range; seconds: Range; store: { low: number; mid: number; high: number } }
export interface Fit { hardStrokes: number; hardSeconds: number }
export interface Plan {
  hardStrokes: number; strokes: Stroke[]; hardSeconds: number; settledSeconds: number; settledWatts: number; extra: number
  budget: { low: number; mid: number; high: number }; band: 'below' | 'within' | 'above'; fits: { low?: Fit; mid?: Fit; high?: Fit }
}
export function startPlan(config: { boat: string; power: number; ratio: number; settle: number; seconds?: number; mass?: number; rate?: number; lengths?: number[]; side?: Side }): Plan
export const ENERGY: { share: number; tau: number; fast: number; storePerKg: number }
export interface Energy { aerobic: number; fast: number; lactate: number; left: number }
export function energySplit(strokes: { T: number; time: number; watts: number }[], racePower: number, mass?: number): Energy[]
export function bestStart(config: Config): { preset: PresetId; side: Side; t100: number; gain: number }
export function drive(b: Boat, v: number, f: (p: number) => number, arc: Arc, work: number, mass?: number): { v: number; loss: number }
export function compareStroke(result: Start, n: number, config: Config): Comparison
export function compareSteady(id: string): Comparison
