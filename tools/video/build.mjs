#!/usr/bin/env node
// Fase 1 van de uitlegvideo's: voice-over (MP3) en ondertitels (VTT) per video, om te beluisteren.
// Gebruik:
//   node tools/video/build.mjs vo [video-1 video-2 ...]   voice-over + VTT naar tools/video/out/vo/
//   node tools/video/build.mjs check                       gesproken duur per video (zonder bestanden te schrijven)
//   node tools/video/build.mjs thumbs                      YouTube-thumbnails (1280x720) naar out/youtube/<nr>-<slug>/
//   node tools/video/build.mjs youtube                     titel, beschrijving, tags, ondertitels en video naar out/youtube/<nr>-<slug>/ (na thumbs)
//   node tools/video/build.mjs proef                       uitspraakproef: lastige termen zonder en met uitspraakregel naar out/vo/uitspraakproef.mp3
// Beeldopnamen en renderen volgen in fase 2.
import { mkdirSync, readFileSync, writeFileSync, existsSync } from 'node:fs'
import { resolve } from 'node:path'
import { ensureVenv, synth, spoken } from './lib/tts.mjs'
import { ffmpeg, duration, outDir, toolsDir, mmss } from './lib/util.mjs'

const config = JSON.parse(readFileSync(resolve(toolsDir, 'scenes.json'), 'utf8'))
const voOut = resolve(outDir, 'vo')
const LEAD = 0.4 // stilte aan het begin (s)
const TAIL = 1.0 // stilte aan het eind (s)
const MAX_CUE = 84 // tekens per ondertitelregel (twee regels van ca. 42)

const vtt = (s) => {
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = s % 60
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${sec.toFixed(3).padStart(6, '0')}`
}

const sentences = (text) => text.split(/(?<=[.!?])\s+/).filter(Boolean)

/** Verdeelt één zin met tijden over meerdere ondertitelblokken van maximaal MAX_CUE tekens (naar tekenaantal). */
function splitCue(text, start, end) {
  if (text.length <= MAX_CUE) return [{ start, end, text }]
  const mid = text.length / 2
  const candidates = [...text.matchAll(/, | en | maar | want | dus /g)].map((m) => m.index + (m[0] === ', ' ? 1 : 0))
  const spaces = [...text.matchAll(/ /g)].map((m) => m.index)
  const pool = candidates.length ? candidates : spaces
  const cut = pool.reduce((best, i) => (Math.abs(i - mid) < Math.abs(best - mid) ? i : best), pool[0])
  const left = text.slice(0, cut).trim()
  const right = text.slice(cut).trim()
  const t = start + ((end - start) * left.length) / (left.length + right.length)
  return [...splitCue(left, start, t), ...splitCue(right, t, end)]
}

/** Koppelt de zinnen van de weergavetekst aan de zinstijden van de TTS; terugval: naar tekenaantal over de hele gesproken tijd. */
function alignCues(displayText, cues, sceneId) {
  const parts = sentences(displayText)
  // eindtijd nooit na de start van het volgende blok (edge-tts rondt af)
  const fixed = cues.map((c, i) => ({ ...c, end: i + 1 < cues.length ? Math.min(c.end, cues[i + 1].start) : c.end }))
  if (parts.length === cues.length) return parts.flatMap((p, i) => splitCue(p, fixed[i].start, fixed[i].end))
  console.warn(`  let op: scene ${sceneId}: ${parts.length} zinnen maar ${cues.length} TTS-zinstijden; ondertitels naar tekenaantal verdeeld`)
  const start = cues[0]?.start ?? 0
  const end = cues.at(-1)?.end ?? 0
  const total = parts.reduce((n, p) => n + p.length, 0)
  let at = start
  return parts.flatMap((p) => {
    const next = at + ((end - start) * p.length) / total
    const out = splitCue(p, at, next)
    at = next
    return out
  })
}

const wordCount = (t) => t.trim().split(/\s+/).length

async function buildVideo(video, { render }) {
  const voice = { voice: config.voice, rate: config.rate }
  const pause = video.pauseSec ?? config.pauseSec
  const scenes = []
  for (const scene of video.scenes) scenes.push({ scene, ...(await synth(scene.vo, voice)) })

  // Tijdlijn: LEAD, scene, pauze, scene, ... TAIL
  let at = LEAD
  const timing = scenes.map((s) => {
    const entry = { id: s.scene.id, start: +at.toFixed(3), end: +(at + s.duration).toFixed(3), speech: +s.duration.toFixed(3), words: wordCount(s.scene.vo) }
    at += s.duration + pause
    return entry
  })
  const speech = scenes.reduce((n, s) => n + s.duration, 0)
  const total = at - pause + TAIL
  const [min, max] = video.targetSeconds
  const status = total < min ? 'TE KORT' : total > max ? 'TE LANG' : 'ok'
  console.log(`${video.id} "${video.title}": gesproken ${speech.toFixed(1)} s (${mmss(speech)}), totaal met pauzes ${total.toFixed(1)} s (${mmss(total)}), doel ${min}-${max} s: ${status}; ${timing.reduce((n, t) => n + t.words, 0)} woorden`)
  if (!render) return { id: video.id, speech, total, status }

  mkdirSync(voOut, { recursive: true })
  const work = resolve(voOut, `.work-${video.id}`)
  mkdirSync(work, { recursive: true })
  const silence = async (name, secs) => {
    const f = resolve(work, `${name}.wav`)
    await ffmpeg(['-f', 'lavfi', '-i', 'anullsrc=r=24000:cl=mono', '-t', String(secs), '-c:a', 'pcm_s16le', f])
    return f
  }
  const parts = [await silence('lead', LEAD)]
  const pauseWav = await silence('pause', pause)
  for (const [i, s] of scenes.entries()) {
    const wav = resolve(work, `s${i}.wav`)
    await ffmpeg(['-i', s.mp3, '-ar', '24000', '-ac', '1', '-c:a', 'pcm_s16le', wav])
    parts.push(wav)
    if (i < scenes.length - 1) parts.push(pauseWav)
  }
  parts.push(await silence('tail', TAIL))
  const list = resolve(work, 'list.txt')
  writeFileSync(list, parts.map((p) => `file '${p}'`).join('\n'))
  const mp3 = resolve(voOut, `${video.id}.mp3`)
  await ffmpeg(['-f', 'concat', '-safe', '0', '-i', list, '-c:a', 'libmp3lame', '-q:a', '3', mp3])

  // Gemeten lengte van de samengevoegde MP3 (controle op de tijdlijn)
  const real = await duration(mp3)
  if (Math.abs(real - total) > 0.3) console.warn(`  let op: gemeten lengte ${real.toFixed(2)} s wijkt af van de tijdlijn ${total.toFixed(2)} s`)

  const lines = ['WEBVTT', '']
  let n = 1
  for (const [i, s] of scenes.entries()) {
    for (const c of alignCues(s.scene.vo, s.cues, s.scene.id)) {
      lines.push(String(n++), `${vtt(timing[i].start + c.start)} --> ${vtt(timing[i].start + c.end)}`, c.text, '')
    }
  }
  writeFileSync(resolve(voOut, `${video.id}.nl.vtt`), lines.join('\n'))
  writeFileSync(resolve(voOut, `${video.id}.timing.json`), JSON.stringify({ id: video.id, title: video.title, total: +real.toFixed(3), scenes: timing }, null, 2))
  return { id: video.id, speech, total: real, status }
}

/** Korte luisterproef: elke lastige term in een zin, eerst zonder en dan met de uitspraakregel (alleen waar ze verschillen). */
async function proef() {
  const zinnen = [
    'Open de app en kies Opname analyseren.',
    'Verbind een PM5 of een WaterRower.',
    'Een Concept2 met een PM5.',
    'Elk beeld gaat langs MediaPipe, een houdingsherkenner van Google.',
    'Live, tijdens de training.',
    'Kijk op roei-coach.nl.',
    'Het O-diagram laat zien wie wanneer werk doet.',
    'In de recover komen de benen als laatste.',
    'De dragfactor staat op honderdveertig.',
    'Een split van twee minuten, en slagen per minuut.',
    'Bluetooth, een pdf en de ergometer.',
    'Van inpik tot uitpik, de haal en de recovertijd.',
  ]
  const voice = { voice: config.voice, rate: config.rate }
  const wavs = []
  mkdirSync(voOut, { recursive: true })
  const work = resolve(voOut, '.work-proef')
  mkdirSync(work, { recursive: true })
  const add = async (text, opts, name) => {
    const r = await synth(text, { ...voice, ...opts })
    const wav = resolve(work, `${name}.wav`)
    await ffmpeg(['-i', r.mp3, '-ar', '24000', '-ac', '1', '-c:a', 'pcm_s16le', wav])
    wavs.push(wav)
    const gap = resolve(work, 'gap.wav')
    await ffmpeg(['-f', 'lavfi', '-i', 'anullsrc=r=24000:cl=mono', '-t', '0.6', '-c:a', 'pcm_s16le', gap])
    wavs.push(gap)
  }
  for (const [i, z] of zinnen.entries()) {
    const raw = spoken(z) === z
    if (!raw) await add('Zonder regel.', {}, `l${i}a`)
    if (!raw) await add(z, { raw: true }, `r${i}`)
    if (!raw) await add('Met regel.', {}, `l${i}b`)
    await add(z, {}, `g${i}`)
    console.log(`${raw ? 'zonder verschil' : 'met regel'}: ${z}`)
  }
  // Alternatief dat niet is gekozen: app als 'èp' (Nederlandse klank), ter vergelijking met het gewone 'app' hierboven
  await add('Alternatief voor app.', {}, 'alt0')
  await add('Open de èp en kies Opname analyseren.', { raw: true }, 'alt1')
  const list = resolve(work, 'list.txt')
  writeFileSync(list, wavs.map((p) => `file '${p}'`).join('\n'))
  await ffmpeg(['-f', 'concat', '-safe', '0', '-i', list, '-c:a', 'libmp3lame', '-q:a', '3', resolve(voOut, 'uitspraakproef.mp3')])
}

const [cmd = 'vo', ...ids] = process.argv.slice(2)
if (cmd === 'render') {
  const { render } = await import('./lib/produce.mjs')
  await render(ids)
  process.exit(0)
}
if (cmd === 'thumbs') {
  const { thumbs } = await import('./lib/thumbs.mjs')
  await thumbs()
  process.exit(0)
}
if (cmd === 'youtube') {
  const { youtube } = await import('./lib/youtube.mjs')
  youtube()
  process.exit(0)
}
if (cmd === 'proef') {
  await ensureVenv()
  await proef()
  process.exit(0)
}
if (!['vo', 'check'].includes(cmd)) {
  console.error('Gebruik: node tools/video/build.mjs vo|check [video-id ...]')
  process.exit(1)
}
await ensureVenv()
const videos = config.videos.filter((v) => !ids.length || ids.includes(v.id))
for (const v of videos) await buildVideo(v, { render: cmd === 'vo' })
if (cmd === 'vo') console.log(`\nKlaar: ${voOut}`)
