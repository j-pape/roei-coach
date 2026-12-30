// Start from standstill, stroke by stroke: pure computation, no DOM and no display texts (page /roeistart/).
// Unlike model.js (constant boat speed) the blade force here accelerates the boat: hull and rowers are one mass with drag k*v^2.
// Forces are handle forces per rower in newton; `forces` holds the peak of the good curve per stroke (the last value repeats).
// The other curves do the same work as the good curve over the same arc.
// tests/browser/roeistart.spec.ts guards the results.
import { boats, sims, IN, KM, RIDER, rad, CC } from './model.js'
import { shapes } from './start-shapes.js'

export const POWER = { min: 200, max: 900, step: 10, initial: 350 }
export const MASS = { min: 55, max: 105, step: 1, initial: RIDER }
export const RATE = { min: 32, max: 48, step: 1, initial: 40 }
export const LENGTH = { min: .4, max: 1, step: .05 }
export const CUSTOM_STROKES = 5
// Share of the full arc in the first strokes; every later stroke is full length.
export const PRESETS = [
  { id: 'long', lengths: [] },
  { id: 'build', lengths: [.6, .7, .8, .9] },
  { id: 'half', lengths: [.5, .5, .75, .9] },
  { id: 'five', lengths: [.5, .5, .5, .5, .5, .75] }
]
// Force per stroke relative to the force at speed, for the first strokes; every later stroke is 100%.
export const FACTOR = { min: .5, max: 1.3, step: .05 }
export const FORCE_PRESETS = [{ id: 'equal', factors: [] }, { id: 'build', factors: [.8, .85, .9, .95] }]
export const forcesFor = (force, factors) => Array.from({ length: CUSTOM_STROKES + 1 }, (_, i) => force * (factors[i] ?? 1))

// Force at the oar handle as squat weight: the same peak force on the feet. The handle force is 60-70% of the force on the
// stretcher (Kleshnev 2005, steady rowing), and in a squat the moving part of the body (about 88%) is lifted with the bar.
export const HANDLE_TO_FOOT = { low: .6, mid: .65, high: .7 }
export const MOVING_BODY = .88
export function squatKg(force, mass) {
  const bar = r => force / (r * 9.81) - MOVING_BODY * mass
  return { kg: bar(HANDLE_TO_FOOT.mid), low: bar(HANDLE_TO_FOOT.high), high: bar(HANDLE_TO_FOOT.low) }
}

export const SIDES = ['both', 'catch'] // shorten at catch and finish, or at the catch only
export const CURVES = ['goed', 'laat', 'piek', 'slip']
export const KNOTS = [0, .08, .2, .35, .5, .65, .8, .92, 1] // positions in the stroke of the least-slip shapes
export const SHAPE_LENGTHS = [.4, .5, .6, .7, .8, .9, 1] // arc lengths with a precomputed least-slip shape

export const FULL_RECOVERY = .65 // shortest recovery after a full stroke, s
// A shorter stroke has a shorter way back, but hands and body still need time.
export const scaledRecovery = arcShare => FULL_RECOVERY * (.4 + .6 * arcShare)

const STEADY = 30, STROKES = 60
export const boatOf = id => boats.find(b => b.id === id)
function geo(b, mass = RIDER) {
  const [k, hullMass] = KM[b.id], M = b.n * mass + hullMass
  // Heavier rowers sink the hull deeper. With a fixed hull length and a roughly round cross-section the wetted surface, and with it
  // the friction drag, grows with the square root of the displaced mass. An assumption; unchanged at 80 kg, where k was measured.
  const drag = k * Math.sqrt(M / (b.n * RIDER + hullMass))
  return { L: sims[b.id + 'goed'].L, K: 500 * CC() * (b.sw ? .125 : .082), nb: b.sw ? 1 : 2, f: sims[b.id + 'goed'].f, k: drag, M }
}

export function arcOf(b, length = 1, side = 'both') {
  return [b.a[0] * rad * length, b.a[1] * rad * (side === 'both' ? length : 1)]
}

// Piecewise linear force shape from the values at the inner knots; zero at catch and finish.
export function shapeOf(inner) {
  const q = [0, ...inner, 0]
  return p => {
    let i = 0
    while (i < KNOTS.length - 2 && p > KNOTS[i + 1]) i++
    return q[i] + (q[i + 1] - q[i]) * (p - KNOTS[i]) / (KNOTS[i + 1] - KNOTS[i])
  }
}
export const area = f => { let s = 0; for (let i = 0; i < 400; i++) s += f((i + .5) / 400) / 400; return s }

// Force shape of stroke n (from 1) relative to the peak of the good curve, with the same area (= work) for every curve.
// The least-slip shape depends on the arc, so it is interpolated between the precomputed lengths.
export function curveFor(id, curve, n, length = 1, side = 'both') {
  const good = sims[id + 'goed'].f
  if (curve !== 'slip') return sims[id + curve].f
  const row = shapes[id][side][Math.min(n, shapes[id][side].length) - 1]
  const at = Math.min(row.length - 1, Math.max(0, (length - SHAPE_LENGTHS[0]) / (SHAPE_LENGTHS[1] - SHAPE_LENGTHS[0])))
  const i = Math.min(row.length - 2, Math.floor(at)), t = at - i
  const shape = shapeOf(row[i].map((v, j) => v + (row[i + 1][j] - v) * t)), scale = area(good) / area(shape)
  return p => scale * shape(p)
}
const peakOf = f => { let m = 0; for (let i = 0; i <= 400; i++) m = Math.max(m, f(i / 400)); return m }

// One stroke (drive and recovery) starting at hull speed v. Cycle time = the set rate, unless drive and recovery need longer.
export function stroke(b, v, { force, f, arc, mass, rate, recovery = scaledRecovery }) {
  const { L, K, nb, k, M } = geo(b, mass), [a0, a1] = arc, dt = .002
  let th = a0, t = 0, work = 0, useful = 0, x = 0
  while (th < a1 && t < 6) {
    const Fb = Math.max(force * IN(b) / L / nb * f((th - a0) / (a1 - a0)), 2), u = Math.sqrt(Fb / K), vb = u + v * Math.cos(th)
    work += nb * Fb * vb * dt; useful += nb * Fb * Math.cos(th) * v * dt
    v += (b.n * nb * Fb * Math.cos(th) - k * v * v) / M * dt; x += v * dt; th += vb / L * dt; t += dt
  }
  const length = (a1 - a0) / ((b.a[1] - b.a[0]) * rad)
  const driveTime = t, rest = Math.max(recovery(length), 60 / rate - driveTime)
  for (let r = 0; r < rest; r += dt) { v -= k * v * v / M * dt; x += v * dt }
  const T = driveTime + rest, path = (a1 - a0) * IN(b)
  return {
    v, x, T, driveTime, work, handleSpeed: path / driveTime, peakForce: force * peakOf(f), meanForce: work / path,
    watts: work / T, driveWatts: work / driveTime, speed: x / T, rate: 60 / T, slip: 1 - useful / work
  }
}

// config: { boat, forces, mass, rate, lengths, side, curve, count, recovery }
export function simulate({ boat, forces, mass = RIDER, rate = RATE.initial, lengths = [], side = 'both', curve = 'goed', count = STROKES, recovery }) {
  const b = boatOf(boat), strokes = []
  let v = 0, x = 0, t = 0
  for (let n = 1; n <= count; n++) {
    const length = lengths[n - 1] ?? 1, arc = arcOf(b, length, side)
    const s = stroke(b, v, { force: forces[n - 1] ?? forces[forces.length - 1], f: curveFor(boat, curve, n, length, side), arc, mass, rate, recovery })
    v = s.v; x += s.x; t += s.T
    strokes.push({ ...s, n, length, arc, distance: x, time: t })
  }
  const end = strokes[count - 1]
  const timeTo = d => {
    const i = strokes.findIndex(s => s.distance >= d), p = strokes[i - 1] ?? { distance: 0, time: 0 }
    return i < 0 ? NaN : p.time + (d - p.distance) / (strokes[i].distance - p.distance) * strokes[i].T
  }
  return { strokes, watts: end.watts, speed: end.speed, rate: end.rate, t10: timeTo(10), t50: timeTo(50), t100: timeTo(100), n95: strokes.findIndex(s => s.speed >= .95 * end.speed) + 1 }
}

// The peak handle force (good curve, full strokes) that gives this power per rower once up to speed (secant method), cached for the sliders.
const solved = new Map()
export function solveForce(boat, watts, mass = RIDER, rate = RATE.initial) {
  const key = [boat, watts, mass, rate].join()
  if (solved.has(key)) return solved.get(key)
  const error = F => simulate({ boat, forces: [F], mass, rate, count: STEADY }).watts - watts
  let x0 = 600 * (watts / 400) ** (2 / 3), y0 = error(x0), x1 = x0 * (1 - y0 / watts / 1.5), y1 = error(x1)
  for (let i = 0; i < 20 && Math.abs(y1) > .1; i++) {
    const x2 = x1 - y1 * (x1 - x0) / (y1 - y0)
    x0 = x1; y0 = y1; x1 = x2; y1 = error(x1)
  }
  solved.set(key, x1)
  return x1
}

// Light or heavy rower: the same start for several weights. The power P belongs to an 80 kg rower; how it
// changes with weight is chosen with the exponent: 0 = same watts, 1 = same watts per kg, 2/3 = a rule of thumb in between.
export const WEIGHTS = [60, 70, 80, 90, 100]
export const POWER_SCALES = [{ id: 'watts', exponent: 0 }, { id: 'between', exponent: 2 / 3 }, { id: 'perKg', exponent: 1 }]
export function weightRows({ factors = [], ...config }, power, exponent) {
  return WEIGHTS.map(mass => {
    const watts = power * (mass / RIDER) ** exponent
    const forces = forcesFor(solveForce(config.boat, watts, mass, config.rate), factors)
    const r = simulate({ ...config, forces, mass, count: STEADY + 10 })
    return { mass, watts, t10: r.t10, t100: r.t100, speed: r.speed }
  })
}

// Start plan for the first seconds: hard strokes for a chosen time, then down to race power. The extra work above race
// power is compared with an estimate of the fast energy store (J per kg): the maximal alactic capacity of a sprint model
// (376 J/kg, men; Briand 2025) times 0.22 efficiency times 0.40 available for extra work. The 0.40 is our own assumption.
export const PLAN = {
  power: { min: 150, max: 600, step: 5, initial: 315 },
  ratio: { min: 1.3, max: 1.7, step: .05, initial: 1.6 },
  settle: { min: 3, max: 8, step: 1, initial: 5 },
  seconds: { min: 5, max: 20, step: 1, initial: 13 }, // the hard strokes; the default is the owner's choice
  store: { low: 23, mid: 33, high: 50 }
}
const PLAN_STROKES = 30 // more than 20 s of strokes at the highest rate

// n hard strokes (the n whose end is closest to `seconds`), then `settle` strokes linearly down to the force of race power.
// Extra work = whole-cycle power above race power times cycle time, over those strokes.
export function startPlan({ boat, power, ratio, settle, seconds = PLAN.seconds.initial, mass = RIDER, rate = RATE.initial, lengths = [], side = 'both' }) {
  const race = solveForce(boat, power, mass, rate), hard = solveForce(boat, power * ratio, mass, rate)
  const cache = []
  const run = n => cache[n] ??= (() => {
    const forces = [...Array(n).fill(hard), ...Array.from({ length: settle }, (_, i) => hard + (race - hard) * (i + 1) / settle)]
    const { strokes } = simulate({ boat, forces, mass, rate, lengths, side, count: n + settle + 1 })
    return {
      hardStrokes: n, strokes, hardSeconds: strokes[n - 1].time, settledSeconds: strokes[n + settle - 1].time,
      settledWatts: strokes[n + settle - 1].watts,
      extra: strokes.slice(0, n + settle).reduce((sum, s) => sum + Math.max(0, s.watts - power) * s.T, 0)
    }
  })()
  let n = 1
  while (n < PLAN_STROKES && Math.abs(run(n + 1).hardSeconds - seconds) < Math.abs(run(n).hardSeconds - seconds)) n++
  const budget = { low: mass * PLAN.store.low, mid: mass * PLAN.store.mid, high: mass * PLAN.store.high }
  // Hint: the longest hard phase whose extra work still fits each estimate of the store (none: not even one stroke).
  const fits = joule => {
    let m = 0
    while (m < PLAN_STROKES && run(m + 1).extra <= joule) m++
    return m ? { hardStrokes: m, hardSeconds: run(m).hardSeconds } : undefined
  }
  const plan = run(n)
  const band = plan.extra < budget.low ? 'below' : plan.extra > budget.high ? 'above' : 'within'
  return { ...plan, budget, band, fits: { low: fits(budget.low), mid: fits(budget.mid), high: fits(budget.high) } }
}

// Which energy a stroke uses: an estimate over its whole-cycle watts, integrated in small time steps.
// Aerobic power rises exponentially towards at most 86% of race power. Of the rest, the fast store (phosphocreatine) delivers
// 0.7 times the share it has left and glycolysis the remainder; no refill. 0.7: in a 6 s sprint the store fell to 43%, so it was
// about 0.7 full on average (Gaitanos 1993). The 27 s, the 86% and using a cycling sprint for a rowing start are assumptions.
export const ENERGY = { share: .86, tau: 27, fast: .7, storePerKg: 376 * .22 }
export function energySplit(strokes, racePower, mass = RIDER) {
  const full = mass * ENERGY.storePerKg
  let store = full
  return strokes.map(s => {
    const steps = Math.ceil(s.T / .02), dt = s.T / steps, start = s.time - s.T
    let aerobic = 0, fast = 0
    for (let i = 0; i < steps; i++) {
      const oxygen = Math.min(s.watts, ENERGY.share * racePower * (1 - Math.exp(-(start + (i + .5) * dt) / ENERGY.tau)))
      const used = Math.min(store, ENERGY.fast * store / full * (s.watts - oxygen) * dt)
      store -= used; aerobic += oxygen * dt; fast += used
    }
    aerobic /= s.T; fast /= s.T
    return { aerobic, fast, lactate: Math.max(0, s.watts - aerobic - fast), left: store / full }
  })
}

// Fastest preset over 100 m with the good curve. gain = seconds faster than full length from the first stroke.
export function bestStart({ boat, forces, mass, rate }) {
  let best, long
  for (const preset of PRESETS) {
    for (const side of preset.lengths.length ? SIDES : SIDES.slice(0, 1)) {
      const t100 = simulate({ boat, forces, mass, rate, lengths: preset.lengths, side }).t100
      long ??= t100
      if (!best || t100 < best.t100) best = { preset: preset.id, side, t100 }
    }
  }
  return { ...best, gain: long - best.t100 }
}

// One drive in the angle domain, for a given handle work: f(p) gives only the shape of the force.
// The same work over the same arc makes two shapes comparable. loss = share of the work lost to slip.
export function drive(b, v, f, [a0, a1], work, mass = RIDER) {
  const { L, K, nb, k, M } = geo(b, mass), N = 400, h = (a1 - a0) / N
  let sum = 0
  for (let i = 0; i < N; i++) sum += f((i + .5) / N) * L * h * nb
  const scale = work / sum
  let slipWork = 0
  for (let i = 0; i < N; i++) {
    const p = (i + .5) / N, F = Math.max(.5, scale * f(p)), c = Math.cos(a0 + p * (a1 - a0)), u = Math.sqrt(F / K), dt = L * h / (u + v * c)
    v += (b.n * nb * F * c - k * v * v) / M * dt; slipWork += nb * F * u * dt
  }
  return { v, loss: slipWork / work }
}

const SAMPLES = 120
const points = ([a0, a1], force) => Array.from({ length: SAMPLES + 1 }, (_, i) => {
  const p = i / SAMPLES, th = a0 + p * (a1 - a0)
  return [th / rad, force(p, th)]
})

// Stroke n of a simulated start: the good curve against the least-slip shape (and the chosen curve) at equal work and entry speed.
export function compareStroke(result, n, { boat, forces, mass = RIDER, side = 'both', curve = 'goed' }) {
  const b = boatOf(boat), s = result.strokes[n - 1], v = n > 1 ? result.strokes[n - 2].v : 0
  const force = forces[n - 1] ?? forces[forces.length - 1]
  const line = id => {
    const f = curveFor(boat, id, n, s.length, side)
    return { points: points(s.arc, p => force * f(p)), loss: drive(b, v, f, s.arc, s.work, mass).loss }
  }
  return { good: line('goed'), best: line('slip'), chosen: curve === 'goed' || curve === 'slip' ? undefined : line(curve) }
}

// The same comparison at the constant boat speed of model.js (page /roeihaal/). Slip speed proportional to v*cos(angle),
// so the least-slip force is proportional to cos^2 of the oar angle. Power, weight, rate and length play no part here.
export function compareSteady(id) {
  const b = boatOf(id), { L, K, nb, f } = geo(b), sim = sims[id + 'goed'], arc = arcOf(b)
  const handle = nb * L / IN(b) * (b.sw ? 260 : 150) // blade force of the good stroke in model.js, as handle force per rower
  const N = 2000, h = (arc[1] - arc[0]) / N
  let goodWork = 0, cosWork = 0
  for (let i = 0; i < N; i++) { goodWork += f((i + .5) / N) * handle; cosWork += Math.cos(arc[0] + (i + .5) * h) ** 2 }
  const scale = goodWork / cosWork
  let work = 0, waste = 0
  for (let i = 0; i < N; i++) {
    const th = arc[0] + (i + .5) * h, F = scale * Math.cos(th) ** 2, u = Math.sqrt(F * IN(b) / L / nb / K)
    work += F; waste += F * u / (u + b.v * Math.cos(th))
  }
  return {
    speed: b.v,
    good: { points: points(arc, p => handle * f(p)), loss: sim.loss },
    best: { points: points(arc, (p, th) => scale * Math.cos(th) ** 2), loss: waste / work }
  }
}
