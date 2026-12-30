// Canvas drawing of the start page. Text goes through the txt helper of draw.js; colours as in assets/main.css.
import { FONT, INK, WATER, RED, MUTE } from './draw.js'

const GRID = '#d5dfea', AXIS = '#8a99a8'

function baseline(c, x0, x1, y) {
  c.strokeStyle = AXIS; c.lineWidth = 1; c.beginPath(); c.moveTo(x0, y); c.lineTo(x1, y); c.stroke()
}

// Energy sources of the power bars: they differ in lightness, and lactate is hatched as well. Red means slip elsewhere.
export const ENERGY_COLOURS = { aerobic: '#0b2a4a', fast: '#b86e00', lactate: '#8259ad' }
function stack(c, x, base, width, scale, parts) {
  let y = base
  for (const [name, colour] of Object.entries(ENERGY_COLOURS)) {
    const h = parts[name] * scale
    c.fillStyle = colour; c.fillRect(x, y - h, width, h)
    if (name === 'lactate') {
      c.save(); c.beginPath(); c.rect(x, y - h, width, h); c.clip(); c.strokeStyle = '#fff'; c.lineWidth = 1.5; c.beginPath()
      for (let d = -h; d < width; d += 5) { c.moveTo(x + d, y); c.lineTo(x + d + h, y - h) }
      c.stroke(); c.restore()
    }
    y -= h
    c.fillStyle = '#fff'; if (h > 2) c.fillRect(x, y, width, 1)
  }
}

// Three panels above each other, one column per stroke: speed with the split, slip and power.
// rows: { n, speed (m/s), split (text), slip (%), watts, energy: { aerobic, fast, lactate } (watts) }
export function drawStrokes(txt, labels, c, w, h, rows) {
  c.clearRect(0, 0, w, h)
  const narrow = w < 560, x0 = 30, col = (w - x0 - 6) / rows.length, X = i => x0 + (i + .5) * col, size = narrow ? 11 : 13
  const top = 26, speedH = 170, y0 = top + speedH, vmax = Math.ceil(Math.max(...rows.map(r => r.speed)) + .4), Y = v => y0 - v / vmax * speedH
  txt(c, labels.speed, 0, 14, 13, INK, 700)
  c.lineWidth = 1; c.strokeStyle = GRID
  for (let v = 1; v <= vmax; v++) { c.beginPath(); c.moveTo(x0, Y(v)); c.lineTo(w, Y(v)); c.stroke(); txt(c, v, x0 - 6, Y(v) + 4, 12, MUTE, 500, 'right') }
  baseline(c, x0, w, y0)
  c.strokeStyle = WATER; c.lineWidth = 3; c.lineJoin = 'round'; c.beginPath()
  rows.forEach((r, i) => c[i ? 'lineTo' : 'moveTo'](X(i), Y(r.speed))); c.stroke()
  rows.forEach((r, i) => {
    c.fillStyle = WATER; c.beginPath(); c.arc(X(i), Y(r.speed), 4, 0, 7); c.fill()
    // Where the line climbs steeply the label goes right of the point, below the line. Elsewhere, on a narrow screen,
    // neighbouring split times would overlap: put them above and below in turn.
    if (rows[i + 1]?.speed - r.speed > .4) txt(c, r.split, X(i) + 5, Y(r.speed) + 14, size, INK, 600)
    else txt(c, r.split, X(i), Y(r.speed) + (narrow && i % 2 ? 18 : -9), size, INK, 600, 'center')
  })
  const bars = (title, ytop, height, value, colour, parts) => {
    txt(c, title, 0, ytop, 13, INK, 700)
    const base = ytop + 20 + height, max = Math.max(...rows.map(value))
    rows.forEach((r, i) => {
      const bh = value(r) / max * height, bw = Math.max(6, col * .6)
      if (parts) stack(c, X(i) - bw / 2, base, bw, height / max, parts(r))
      else { c.fillStyle = colour; c.fillRect(X(i) - bw / 2, base - bh, bw, bh) }
      txt(c, Math.round(value(r)), X(i), base - bh - 4, size, INK, 600, 'center')
    })
    baseline(c, x0, w, base)
    return base
  }
  const slipBase = bars(labels.slip, y0 + 30, 62, r => r.slip, '#e0867f')
  const wattBase = bars(labels.watts, slipBase + 28, 62, r => r.watts, undefined, r => r.energy)
  rows.forEach((r, i) => txt(c, r.n, X(i), wattBase + 16, 12, MUTE, 500, 'center'))
  txt(c, labels.stroke, 0, wattBase + 16, 12, MUTE)
}

// Handle force against oar angle. lines: { name, points: [degrees, N][], style: 'good' | 'best' | 'chosen' }
const STYLES = { good: [RED, []], best: [WATER, [8, 5]], chosen: [INK, [2, 4]] }
export function drawShapes(txt, labels, c, w, h, boat, lines) {
  c.clearRect(0, 0, w, h)
  const x0 = 38, y0 = 68, pw = w - x0 - 8, ph = h - y0 - 28, [a0, a1] = boat.a
  const peak = Math.max(...lines.flatMap(l => l.points.map(p => p[1]))), step = peak > 800 ? 400 : 200, top = Math.ceil(peak * 1.05 / step) * step
  const X = d => x0 + (d - a0) / (a1 - a0) * pw, Y = f => y0 + ph - f / top * ph
  txt(c, labels.force, 0, 14, 13, INK, 700)
  c.font = `600 13px ${FONT}`
  let x = 0, y = 34
  for (const { name, style } of lines) {
    const [colour, dash] = STYLES[style], width = 34 + c.measureText(name).width
    if (x && x + width > w) { x = 0; y += 20 }
    c.setLineDash(dash); c.strokeStyle = colour; c.lineWidth = 3; c.beginPath(); c.moveTo(x, y - 4); c.lineTo(x + 28, y - 4); c.stroke(); c.setLineDash([])
    txt(c, name, x + 34, y, 13, INK, 600)
    x += width + 20
    c.font = `600 13px ${FONT}`
  }
  c.strokeStyle = GRID; c.lineWidth = 1
  for (let f = step; f <= top; f += step) { c.beginPath(); c.moveTo(x0, Y(f)); c.lineTo(w, Y(f)); c.stroke(); txt(c, f, x0 - 6, Y(f) + 4, 12, MUTE, 500, 'right') }
  txt(c, 'N', x0 - 6, Y(0) + 4, 12, MUTE, 500, 'right')
  baseline(c, x0, w, Y(0))
  c.strokeStyle = AXIS; c.beginPath(); c.moveTo(X(0), y0); c.lineTo(X(0), Y(0)); c.stroke()
  for (const { points, style } of lines) {
    const [colour, dash] = STYLES[style]
    c.setLineDash(dash); c.strokeStyle = colour; c.lineWidth = 3; c.lineJoin = 'round'; c.beginPath()
    c.moveTo(X(points[0][0]), Y(0)); points.forEach(([d, f]) => c.lineTo(X(d), Y(f))); c.lineTo(X(points[points.length - 1][0]), Y(0)); c.stroke(); c.setLineDash([])
  }
  txt(c, `${labels.catchAngle} ${Math.abs(a0)}°`, x0, Y(0) + 20, 13, MUTE)
  txt(c, labels.square, X(0), Y(0) + 20, 13, MUTE, 500, 'center')
  txt(c, `${labels.finishAngle} ${a1}°`, w - 8, Y(0) + 20, 13, MUTE, 500, 'right')
}
