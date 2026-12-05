// Fase 2: beeld per scène samenstellen, aan de voice-over koppelen en coderen. Gebruik: node tools/video/build.mjs render [video-id ...]
import { readFileSync, mkdirSync, writeFileSync, existsSync, copyFileSync, writeFileSync as wf } from 'node:fs'
import { resolve } from 'node:path'
import { toolsDir, repoRoot, outDir, duration, run } from './util.mjs'
import { renderLayout, renderAnim, openBrowser, closeBrowser, ff } from './render.mjs'
import { PLAN, SCREEN, SLUG } from './plan.mjs'

const work = resolve(outDir, 'work')
const rec = (n) => resolve(work, 'rec', n + '.mp4')
const clipFile = resolve(work, 'clips/j06-blur.mp4')

function timingOf(id) { return JSON.parse(readFileSync(resolve(outDir, 'vo', id + '.timing.json'), 'utf8')) }

/** Segmentgrenzen op de tijdlijn van de voice-over: elk segment loopt van het begin van zijn eerste scène tot het begin van de volgende. */
function boundaries(id, segs) {
  const T = timingOf(id); const start = Object.fromEntries(T.scenes.map((s) => [s.id, s.start]))
  const flat = T.scenes.map((s) => s.id)
  return segs.map((sg) => {
    const first = sg.scenes[0], last = sg.scenes.at(-1)
    const t0 = first === flat[0] ? 0 : start[first]
    const li = flat.indexOf(last)
    const t1 = li === flat.length - 1 ? T.total : start[flat[li + 1]]
    return { ...sg, t0, t1, dur: t1 - t0, start }
  })
}
const resolveMarks = (sg) => Object.fromEntries(Object.entries(sg.marks ?? {}).map(([k, v]) => {
  if (typeof v === 'number') return [k, v]
  const [sc, off = 0] = v
  return [k, sg.start[sc] - sg.t0 + off]
}))

async function screenPiece(sg, out) {
  const crop = sg.crop ?? (sg.kind === 'still' ? [0, 0, 1280, 486] : SCREEN)
  let mode = sg.mode, sw, sh
  if (mode === 'phone') { sh = 950; sw = Math.round((sh * crop[2]) / crop[3]) }
  else { const s = Math.min(980 / crop[2], 960 / crop[3]); sw = Math.round(crop[2] * s); sh = Math.round(crop[3] * s) }
  const sx = Math.round(1360 - sw / 2), sy = Math.round((1080 - sh) / 2)
  const L = { mode, title: sg.title, body: sg.body, bullets: sg.bullets, footer: sg.footer, caption: sg.caption, screen: { x: sx, y: sy, w: sw, h: sh, r: mode === 'phone' ? 34 : 22 }, textTop: sg.textTop }
  const { bg, mask } = await renderLayout(L)
  const bgf = out + '.bg.png', mf = out + '.mask.png'; writeFileSync(bgf, bg); writeFileSync(mf, mask)
  let input, pre
  if (sg.kind === 'still') {
    input = ['-loop', '1', '-framerate', '30', '-i', resolve(repoRoot, sg.file)]
    pre = `format=rgba,split[sa][sb];[sb]crop=600:64:420:44,boxblur=12:6[sbb];[sa][sbb]overlay=420:44,scale=${sw}:${sh}:flags=lanczos,fps=30`
  } else {
    const take = rec(sg.take); const td = await duration(take)
    const ss = Math.min(sg.ss, Math.max(0, td - 0.5)); const len = Math.min(td - ss, sg.dur * (sg.speed ?? 1))
    input = ['-ss', String(ss), '-t', String(len), '-i', take]
    pre = `fps=30,setpts=(PTS-STARTPTS)/${sg.speed ?? 1},crop=${crop[2]}:${crop[3]}:${crop[0]}:${crop[1]},scale=${sw}:${sh}:flags=lanczos,tpad=stop_mode=clone:stop_duration=60`
  }
  await ff(['-loop', '1', '-framerate', '30', '-i', bgf, '-loop', '1', '-framerate', '30', '-i', mf, ...input,
    '-filter_complex', `[1:v]crop=${sw}:${sh}:${sx}:${sy},format=gray[m];[2:v]${pre},format=rgba[v];[v][m]alphamerge[vm];[0:v][vm]overlay=${sx}:${sy}:shortest=0,format=yuv420p[o]`,
    '-map', '[o]', '-r', '30', '-t', String(sg.dur), '-c:v', 'libx264', '-preset', 'fast', '-crf', '17', out])
}

async function clipPiece(sg, out) {
  const c = sg.crop
  const ssClip = sg.ss
  const speed = 1
  const cropExpr = `crop=${c.w}:${c.h}:x='clip(${c.x0}+${c.sx}*(${ssClip}+t),0,${1920 - c.w})':y=${c.y0}`
  const filter = `[0:v]fps=30,${cropExpr},scale=1920:1080:flags=lanczos,setpts=(PTS-STARTPTS)[bv]`
  const base = { inputs: ['-ss', String(ssClip), '-t', String(sg.dur + 0.5), '-i', clipFile], nInputs: 1, filter }
  if (!sg.overlay) {
    await ff([...base.inputs, '-filter_complex', filter.replace('[bv]', '[o]'), '-map', '[o]', '-r', '30', '-t', String(sg.dur), '-c:v', 'libx264', '-preset', 'fast', '-crf', '17', '-pix_fmt', 'yuv420p', out]); return
  }
  await renderAnim({ scene: sg.overlay, params: { crop: { ...c }, ss: ssClip, speed, marks: resolveMarks(sg) }, dur: sg.dur, out, base })
}

async function renderSegment(id, sg, i) {
  const out = resolve(work, 'pieces', `${id}-${String(i).padStart(2, '0')}.mp4`)
  mkdirSync(resolve(work, 'pieces'), { recursive: true })
  if (sg.kind === 'anim') await renderAnim({ scene: sg.anim, params: { ...(sg.params ?? {}), marks: resolveMarks(sg), ...(sg.extra ?? {}), D: sg.dur }, dur: sg.dur, out })
  else if (sg.kind === 'clip') await clipPiece(sg, out)
  else await screenPiece(sg, out)
  return out
}

export async function render(ids) {
  const final = resolve(outDir, 'final'); mkdirSync(final, { recursive: true })
  for (const id of Object.keys(PLAN).filter((k) => !ids.length || ids.includes(k))) {
    const segs = boundaries(id, PLAN[id]); const pieces = []
    for (const [i, sg] of segs.entries()) {
      const t0 = Date.now(); process.stdout.write(`${id} segment ${i + 1}/${segs.length} (${sg.scenes.join('+')}, ${sg.dur.toFixed(1)} s, ${sg.kind}) ... `)
      const only = process.env.ONLY?.split(',')
      const pf = resolve(work, 'pieces', `${id}-${String(i).padStart(2, '0')}.mp4`)
      if (only && !sg.scenes.some((x) => only.includes(x)) && existsSync(pf)) { pieces.push(pf); console.log('hergebruikt'); continue }
      pieces.push(await renderSegment(id, sg, i)); console.log(`${((Date.now() - t0) / 1000).toFixed(0)} s`)
    }
    const list = resolve(work, `${id}-pieces.txt`); wf(list, pieces.map((p) => `file '${p}'`).join('\n'))
    const slug = SLUG[id]; const vo = resolve(outDir, 'vo', id + '.mp3')
    const mp4 = resolve(final, slug + '.mp4')
    await ff(['-f', 'concat', '-safe', '0', '-i', list, '-i', vo, '-map', '0:v', '-map', '1:a', '-c:v', 'libx264', '-preset', 'slow', '-b:v', '3200k', '-maxrate', '4800k', '-bufsize', '9600k', '-pix_fmt', 'yuv420p', '-r', '30', '-g', '60', '-c:a', 'aac', '-b:a', '128k', '-ar', '44100', '-shortest', '-movflags', '+faststart', mp4])
    // ondertitels (apart, niet ingebrand): VTT uit de voice-over-stap en SRT voor YouTube
    const vtt = readFileSync(resolve(outDir, 'vo', id + '.nl.vtt'), 'utf8')
    copyFileSync(resolve(outDir, 'vo', id + '.nl.vtt'), resolve(final, slug + '.nl.vtt'))
    const srt = vtt.replace(/^WEBVTT\n\n/, '').replace(/(\d\d:\d\d:\d\d)\.(\d{3})/g, '$1,$2')
    writeFileSync(resolve(final, slug + '.nl.srt'), srt)
    await ff(['-ss', String(Math.min(8, segs[0].dur)), '-i', mp4, '-frames:v', '1', '-q:v', '3', resolve(final, slug + '-poster.jpg')])
    console.log(`${id}: ${mp4} (${(await duration(mp4)).toFixed(1)} s)`)
  }
  await closeBrowser()
}
