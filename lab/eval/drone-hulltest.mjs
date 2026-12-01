import { streamGray, probe, manifest, ROOT, SCRATCH, writePng } from './drone-lib.mjs'
import * as D from './.build-drone/drone.mjs'
import { join } from 'node:path'
import { mkdirSync } from 'node:fs'
mkdirSync(SCRATCH + '/hull', { recursive: true })
for (const c of manifest().filter((c) => c.view === 'drone')) {
  const file = join(ROOT, 'testdata', c.file)
  const W = c.width, H = c.height
  let prev = null, n = 0, ok = 0
  const lens = []
  for await (const f of streamGray(file, { w: W, h: H, fps: 5, start: 5, dur: 4 })) {
    const dbg = {}
    const pose = D.detectHull(f, prev, undefined, dbg)
    n++
    if (pose) { ok++; prev = pose; lens.push(pose.lengthPx) }
    if (n === 3) {
      const rgb = new Uint8Array(W * H * 3)
      for (let i = 0; i < W * H; i++) { rgb[3 * i] = rgb[3 * i + 1] = rgb[3 * i + 2] = f.data[i] }
      if (pose && dbg.out) { const o = dbg.out; for (let y = 0; y < o.h; y++) for (let x = 0; x < o.w; x++) { const j = 3 * ((y + o.y0) * W + x + o.x0); if (o.chosen[y * o.w + x]) { rgb[j] = 255; rgb[j + 1] = 0; rgb[j + 2] = 0 } else if (o.mask[y * o.w + x]) { rgb[j + 1] = Math.min(255, rgb[j + 1] + 90) } }
        for (let k = -pose.lengthPx / 2; k <= pose.lengthPx / 2; k++) { const x = Math.round(pose.cx + k * Math.cos(pose.axisRad)), y = Math.round(pose.cy + k * Math.sin(pose.axisRad)); const j = 3 * (y * W + x); rgb[j] = 0; rgb[j + 1] = 120; rgb[j + 2] = 255 } }
      writePng(rgb, W, H, `${SCRATCH}/hull/${c.id}.png`)
    }
  }
  lens.sort((a, b) => a - b)
  console.log(c.id, `ok ${ok}/${n}`, 'len', lens[lens.length >> 1]?.toFixed(0), 'axis°', prev ? (prev.axisRad * 180 / Math.PI).toFixed(0) : '-', 'w', prev?.widthPx.toFixed(1))
}
