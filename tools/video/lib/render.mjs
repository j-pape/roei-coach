// Rendering van animaties en lay-outs met Playwright (Chromium, headless) en samenstellen met ffmpeg.
import { createRequire } from 'node:module'
import { spawn } from 'node:child_process'
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs'
import { resolve, dirname } from 'node:path'
import { toolsDir, repoRoot } from './util.mjs'

const require = createRequire(resolve(repoRoot, 'website/package.json'))
const { chromium } = require('playwright')
export const animDir = resolve(toolsDir, 'anim')
let browser
export async function openBrowser() { return (browser ??= await chromium.launch({ args: ['--font-render-hinting=none', '--disable-gpu-vsync'] })) }
export async function closeBrowser() { if (browser) await browser.close(); browser = undefined }

const dataCache = {}
export const loadData = (name) => (dataCache[name] ??= JSON.parse(readFileSync(resolve(toolsDir, 'out/work/data', name), 'utf8')))

/** Eén stilstaande lay-out: geeft { bg, mask } als PNG-buffers (achtergrond met tekst en toestel, en het masker van het beeldvenster). */
export async function renderLayout(L) {
  const b = await openBrowser()
  const page = await b.newPage({ viewport: { width: 1920, height: 1080 } })
  await page.goto('file://' + resolve(animDir, 'layout.html'))
  await page.waitForFunction('window.__ready === true')
  await page.evaluate((l) => window.draw(l), L)
  const bg = await page.screenshot({ type: 'png' })
  await page.evaluate(() => window.setMask(true))
  const mask = await page.screenshot({ type: 'png' })
  await page.close()
  return { bg, mask }
}

/** Speelt een animatie af (t = 0..dur) en pijpt de frames naar ffmpeg. `base` = { inputs: [...ffmpeg-args], filter: '[0:v]...[b]' } voor een overlay op een clip; `alpha` voor transparante frames. */
export async function renderAnim({ scene, params = {}, dur, fps = 30, out, base = null, data = 'j06.json', crf = 17 }) {
  const b = await openBrowser()
  const page = await b.newPage({ viewport: { width: 1920, height: 1080 } })
  page.on('pageerror', (e) => console.error('  pagina-fout:', e.message))
  await page.goto('file://' + resolve(animDir, 'anim.html'))
  await page.evaluate(([n, p, d]) => window.initScene(n, p, d), [scene, params, data ? loadData(data) : null])
  mkdirSync(dirname(out), { recursive: true })
  const args = ['-y', '-v', 'error', '-nostdin']
  if (base) args.push(...base.inputs)
  const png = !!base
  args.push('-f', 'image2pipe', '-framerate', String(fps), '-c:v', png ? 'png' : 'mjpeg', '-i', '-')
  const gi = base ? base.nInputs : 0
  if (base) args.push('-filter_complex', `${base.filter};[${gi}:v]format=rgba[ov];[bv][ov]overlay=0:0:format=auto,format=yuv420p[o]`, '-map', '[o]')
  else args.push('-vf', 'format=yuv420p')
  args.push('-r', String(fps), '-t', String(dur), '-c:v', 'libx264', '-preset', 'fast', '-crf', String(crf), '-movflags', '+faststart', out)
  const ff = spawn('ffmpeg', args, { stdio: ['pipe', 'inherit', 'inherit'] })
  const done = new Promise((res, rej) => ff.on('close', (c) => (c === 0 ? res() : rej(new Error('ffmpeg exit ' + c)))))
  const n = Math.round(dur * fps)
  const transparent = !!base
  for (let i = 0; i < n; i++) {
    await page.evaluate((t) => window.drawAt(t), i / fps)
    const shot = await page.screenshot(transparent ? { type: 'png', omitBackground: true } : { type: 'jpeg', quality: 93 })
    if (!ff.stdin.write(shot)) await new Promise((r) => ff.stdin.once('drain', r))
  }
  ff.stdin.end()
  await done
  await page.close()
}

export function ff(args) {
  return new Promise((res, rej) => {
    const c = spawn('ffmpeg', ['-y', '-v', 'error', '-nostdin', ...args], { stdio: ['ignore', 'inherit', 'inherit'] })
    c.on('close', (code) => (code === 0 ? res() : rej(new Error('ffmpeg ' + args.slice(0, 12).join(' ') + ' -> ' + code))))
  })
}
