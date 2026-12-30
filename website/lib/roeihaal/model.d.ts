export interface Boat { id: string; n: number; sw?: number; v: number; a: number[]; len: number; k: number[][] }
export interface Sim { b: Boat; mode: string; miss: number; Td: number; D: number; loss: number; hmax: number; pk: { F: number; th: number }; f: (p: number) => number }
export const boats: Boat[]
export const modes: { id: string }[]
export const recs: { id: string }[]
export const cats: { id: string; d: number }[]
export const sims: Record<string, Sim>
export function simOf(id: string, mode: string, cid: string): Sim
export function dur(sim: Sim, cid: string): number
export function at(sim: Sim, tau: number, rid: string, cid: string): object
