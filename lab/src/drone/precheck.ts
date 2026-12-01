// Eerlijke voorcontrole voor het bovenaanzicht (experimenteel): onder de drempels geeft de app "onzeker" en toont geen hoeken.
// Drempels komen uit de 16 dronebeelden (docs/fase-5b-drone.md); de handmeting liet zien dat zelfs op de goede clips de mediane fout 3-7 graden is,
// daarom worden hoeken ook bij "ok" met "≈" getoond.

export const DRONE_MIN_PX_PER_M = 18.5 // ca. 19 px/m: bij 848 px breed een zichtveld van hooguit ca. 45 m
export const DRONE_MIN_VALID_SHARE = 0.9
export const DRONE_MIN_COVERAGE = 0.85
export const DRONE_MAX_SYMMETRY_RMS_DEG = 12
export const DRONE_MAX_SYMMETRY_BIAS_DEG = 8
export const DRONE_MAX_SPM_DISAGREE = 1.0
export const DRONE_MIN_STROKES = 4

export interface PrecheckInput {
  pxPerM: number
  validShare: number
  coverage: number
  seats: number
  symmetry: { rms: number; meanDiff: number } | null
  spm: number | null
  spmAuto: number | null
  strokes: number
}
export type PrecheckLevel = 'ok' | 'onzeker' | 'ploeg'
export interface Precheck { level: PrecheckLevel; reasons: string[] }

export const DRONE_CREW_TEXT = 'Ploegen: nog niet betrouwbaar, zie opnamehandleiding.'
export const DRONE_HEADING_LABEL = 'Koersvastheid t.o.v. het beeld (drone volgt mee: sturen niet zichtbaar)'

export function assessDrone(i: PrecheckInput): Precheck {
  if (i.seats > 1) return { level: 'ploeg', reasons: [DRONE_CREW_TEXT] }
  const r: string[] = []
  if (i.pxPerM < DRONE_MIN_PX_PER_M) r.push(`te ver weg: ${i.pxPerM.toFixed(0)} px/m (minimaal ${Math.ceil(DRONE_MIN_PX_PER_M)})`)
  if (i.validShare < DRONE_MIN_VALID_SHARE) r.push(`boot slechts op ${(i.validShare * 100).toFixed(0)}% van de beelden gevonden (minimaal ${DRONE_MIN_VALID_SHARE * 100}%)`)
  if (i.coverage < DRONE_MIN_COVERAGE) r.push(`riemen slechts op ${(i.coverage * 100).toFixed(0)}% van de beelden gemeten`)
  if (i.strokes < DRONE_MIN_STROKES) r.push(`te weinig halen (${i.strokes})`)
  if (!i.symmetry) r.push('geen symmetriecontrole mogelijk')
  else {
    if (i.symmetry.rms > DRONE_MAX_SYMMETRY_RMS_DEG) r.push(`bak- en stuurboord wijken ${i.symmetry.rms.toFixed(0)} graden af (RMS)`)
    if (Math.abs(i.symmetry.meanDiff) > DRONE_MAX_SYMMETRY_BIAS_DEG) r.push(`systematisch verschil bak/stuurboord ${i.symmetry.meanDiff.toFixed(0)} graden (schaduw of scheve as?)`)
  }
  if (i.spm === null || i.spmAuto === null) r.push('slagfrequentie niet te controleren')
  else if (Math.abs(i.spm - i.spmAuto) > DRONE_MAX_SPM_DISAGREE) r.push(`slagfrequentie twee methoden: ${i.spm.toFixed(1)} en ${i.spmAuto.toFixed(1)}`)
  return { level: r.length ? 'onzeker' : 'ok', reasons: r }
}

/** Hulptekst in de app bij bovenaanzicht (opnamehandleiding). */
export const DRONE_HELP_NL: string[] = [
  'Bovenaanzicht is experimenteel en werkt alleen voor een skiff.',
  'Vlieg recht boven de boot, camera loodrecht omlaag, de drone vliegt mee met de boeg ongeveer omhoog in beeld.',
  'Hoogte: 20 m of lager (liefst 10 tot 15 m). De boot moet minstens ca. 19 pixels per meter groot zijn; dat is bij 848 pixels breed een zichtveld van hooguit 45 m.',
  'Gebruik het originele bestand in 1080p of 4K en 60 beelden per seconde, niet een via WhatsApp doorgestuurde kopie.',
  'Zon hoog of bewolkt; geen lage zon, die geeft schaduw van de riemen op het water. Geen glans.',
  'Niet pannen of zoomen; houd de boot de hele opname in beeld.',
  'Ploegen (2x, 4x, 8+): nog niet betrouwbaar met deze opnames.',
]
