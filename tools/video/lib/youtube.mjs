// YouTube-uploadmap: per video titel, beschrijving, tags, ondertitels, video en (via `thumbs`) de thumbnail.
// Bron van de teksten: tools/video/youtube.json. Gebruik: node tools/video/build.mjs youtube
import { copyFileSync, linkSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { outDir, toolsDir } from './util.mjs'

const toSec = (t) => t.split(':').reduce((n, p) => n * 60 + +p, 0)

export function youtube() {
  const cfg = JSON.parse(readFileSync(resolve(toolsDir, 'youtube.json'), 'utf8'))
  const c = cfg.common
  let fout = 0
  for (const v of cfg.videos) {
    const dir = resolve(outDir, 'youtube', `${v.nr}-${v.slug}`)
    mkdirSync(dir, { recursive: true })
    const parts = [v.intro]
    if (v.chapters.length) parts.push('Hoofdstukken:\n' + v.chapters.map(([t, n]) => `${t} ${n}`).join('\n'))
    if (v.after) parts.push(v.after)
    parts.push([c.privacy, c.faces, c.info, c.play, c.estimate].join('\n'))
    if (v.erg) parts.push(c.erg)
    parts.push(v.hashtags)
    const desc = parts.join('\n\n') + '\n'
    const tags = v.tags

    // controles (YouTube-eisen en afspraken)
    const dur = Math.floor(Number(readFileSync(resolve(outDir, 'final', `${v.slug}.vtt`.replace('.vtt', '.nl.vtt')), 'utf8').match(/--> (\d+):(\d+):([\d.]+)/g).at(-1).replace(/.*--> /, '').split(':').reduce((n, p) => n * 60 + +p, 0)))
    const probs = []
    if (v.title.length > 100) probs.push('titel > 100')
    if (desc.length > 5000) probs.push('beschrijving > 5000')
    if (tags.length > 500) probs.push('tags > 500')
    if (/@/.test(desc + tags)) probs.push('@ in tekst')
    if (/slagdetectie|Slagen vinden|alle slagen|roeislag\?/.test(v.title + desc)) probs.push('oude terminologie')
    if (v.chapters.length) {
      const s = v.chapters.map(([t]) => toSec(t))
      if (s[0] !== 0) probs.push('eerste hoofdstuk niet op 0:00')
      if (v.chapters.length < 3) probs.push('minder dan 3 hoofdstukken')
      s.forEach((x, i) => { if (x - (s[i - 1] ?? -99) < 0 || (i > 0 && x - s[i - 1] < 10)) probs.push(`hoofdstuk ${i} korter dan 10 s of niet oplopend`) })
      if (dur + 1 - s.at(-1) < 10) probs.push('laatste hoofdstuk korter dan 10 s')
    }
    if (probs.length) { fout++; console.error(`video ${v.nr}: ${probs.join('; ')}`) }

    writeFileSync(resolve(dir, 'titel.txt'), v.title + '\n')
    writeFileSync(resolve(dir, 'beschrijving.txt'), desc)
    writeFileSync(resolve(dir, 'tags.txt'), tags + '\n')
    copyFileSync(resolve(outDir, 'final', `${v.slug}.nl.srt`), resolve(dir, 'ondertitels.nl.srt'))
    const mp4 = resolve(dir, 'video.mp4')
    rmSync(mp4, { force: true })
    try { linkSync(resolve(outDir, 'final', `${v.slug}.mp4`), mp4) } catch { copyFileSync(resolve(outDir, 'final', `${v.slug}.mp4`), mp4) }
    console.log(`video ${v.nr}: titel ${v.title.length}, beschrijving ${desc.length}, tags ${tags.length} tekens, ${v.chapters.length} hoofdstukken`)
  }
  if (fout) process.exit(1)
}
