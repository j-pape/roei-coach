export const SEATS: string[]
export function normalizeSeat(seat?: unknown): string
export function isSlagDoc(doc: unknown): boolean
export function seatFileName(id: string, seat?: string): string
export function seatGroundtruthPath(gtDir: string, id: string, seat?: string): string | null
export function loadSeatGroundtruth(gtDir: string, id: string, seat?: string): any | null
