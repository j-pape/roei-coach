// Patroon "meerdere schatters + fusie": elke meting kan uit meerdere technieken komen, elk met een vertrouwen; een kleine
// fusiestap kiest of combineert. Registreert welke schatter is gebruikt en het resulterende vertrouwen.
// Zie docs/analyse-algoritmes.md hoofdstuk 15.

/** Eén schatting: waarde, vertrouwen (0..1) en de bron (naam van de schatter). */
export interface Estimate<T> {
  value: T
  confidence: number
  source: string
}

/** Kandidaat van één schatter; value = null als die schatter niets kan zeggen. Volgorde in de lijst = prioriteit (beste eerst). */
export interface Candidate<T> {
  value: T | null
  confidence: number
  source: string
}

export interface FuseOptions<T> {
  /** Zijn twee waarden het eens? */
  agree: (a: T, b: T) => boolean
  /** Vertrouwensgewogen combinatie van de eens zijnde waarden. */
  blend: (items: { value: T; weight: number }[]) => T
  /** Kandidaten met minder vertrouwen tellen niet mee (behalve als er niets anders is: dan geen schatting). */
  minConfidence?: number
  /** Factor (0..1) waarmee het vertrouwen daalt als een kandidaat met aanzienlijk vertrouwen het oneens is. */
  disagreementPenalty?: number
  /**
   * Bij onenigheid: kies welke kandidaat wint (standaard de eerste, dus de hoogste prioriteit). Krijgt de eerste
   * bruikbare kandidaat en de oneens zijnde kandidaten.
   */
  onDisagree?: (primary: Candidate<T>, others: Candidate<T>[]) => Candidate<T>
}

/**
 * Fusie: de eerste bruikbare kandidaat is de primaire. Kandidaten die het ermee eens zijn worden vertrouwensgewogen meegenomen
 * (hogere zekerheid dan elk afzonderlijk, begrensd op 1); is er een kandidaat oneens, dan daalt het vertrouwen met `disagreementPenalty`
 * en kan `onDisagree` een andere winnaar kiezen. De bron noemt alle gebruikte schatters ("a+b") en "(oneens: c)" bij onenigheid.
 * Valt de primaire weg, dan wordt vanzelf de volgende in prioriteit de primaire.
 */
export function fuse<T>(cands: Candidate<T>[], o: FuseOptions<T>): Estimate<T> | null {
  const minC = o.minConfidence ?? 0
  const usable = cands.filter((c) => c.value !== null && c.confidence >= minC && c.confidence > 0)
  if (usable.length === 0) return null
  let primary = usable[0]!
  const rest = usable.slice(1)
  let agreeing = [primary, ...rest.filter((c) => o.agree(primary.value as T, c.value as T))]
  let disagreeing = rest.filter((c) => !o.agree(primary.value as T, c.value as T))
  let penalised = false
  if (disagreeing.length > 0) {
    penalised = true
    if (o.onDisagree) {
      const winner = o.onDisagree(primary, disagreeing)
      if (winner !== primary) {
        const all = usable
        primary = winner
        agreeing = [primary, ...all.filter((c) => c !== primary && o.agree(primary.value as T, c.value as T))]
        disagreeing = all.filter((c) => c !== primary && !o.agree(primary.value as T, c.value as T))
      }
    }
  }
  const items = agreeing.map((c) => ({ value: c.value as T, weight: c.confidence }))
  const value = items.length === 1 ? items[0]!.value : o.blend(items)
  // gecombineerd vertrouwen: 1 - product(1 - c): meerdere onafhankelijke, eensgezinde schatters verhogen de zekerheid
  let conf = 1 - agreeing.reduce((a, c) => a * (1 - c.confidence), 1)
  if (penalised) conf *= 1 - (o.disagreementPenalty ?? 0.5)
  const source = agreeing.map((c) => c.source).join('+') + (disagreeing.length ? ` (oneens: ${disagreeing.map((c) => c.source).join(',')})` : '')
  return { value, confidence: Math.max(0, Math.min(1, conf)), source }
}

/** Handige fusie-instellingen voor punten (x,y): akkoord binnen `tol` en gewogen gemiddelde. */
export function pointFuse(tol: number): Pick<FuseOptions<{ x: number; y: number }>, 'agree' | 'blend'> {
  return {
    agree: (a, b) => Math.hypot(a.x - b.x, a.y - b.y) <= tol,
    blend: (items) => {
      const w = items.reduce((a, i) => a + i.weight, 0)
      return { x: items.reduce((a, i) => a + i.value.x * i.weight, 0) / w, y: items.reduce((a, i) => a + i.value.y * i.weight, 0) / w }
    },
  }
}
