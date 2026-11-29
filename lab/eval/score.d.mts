export const JOINTS: string[]
export const PCK_THRESHOLD: number
export function chooseSlot(doc: unknown, gt: unknown): { slot: number; identityRate: number | null; slots: number }
export function scorePck(doc: unknown, gt: unknown, opts?: { pose?: 'raw' | 'smoothed' }): any
export function scoreStrokes(strokes: unknown, gt: unknown, tol?: number): any
export function pool(items: any[]): any
export function strokesFor(doc: unknown, method: string, overrides?: object): Promise<any>
export function scoreInputs(inputs: string[], opts: { gtDir: string; methods?: string[]; pose?: string; cycleOverrides?: object }): Promise<any[]>
export function scoringMarkdown(rows: any[], opts: { methods: string[]; pose: string }): string
export function appendScoringToReport(outDir: string, gtDir: string, opts?: object): Promise<any[]>
