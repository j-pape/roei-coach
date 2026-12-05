// Spraak met edge-tts (zelfde aanpak als sport-planner/tools/video/lib/tts.mjs): Python-venv buiten Git,
// uitspraaklijst alleen op de TTS-invoer, resultaat per tekst-hash gecachet.
import { existsSync, mkdirSync, readFileSync, writeFileSync, statSync, renameSync } from 'node:fs'
import { resolve } from 'node:path'
import { run, toolsDir, cacheDir, sha, duration } from './util.mjs'

const venv = resolve(toolsDir, '.venv')
const edge = resolve(venv, 'bin/edge-tts')

/** Maakt (eenmalig) een Python-venv buiten Git met edge-tts. Vereist python3-venv (Debian/Ubuntu: apt install python3-venv). */
export async function ensureVenv() {
  if (existsSync(edge)) return
  mkdirSync(toolsDir, { recursive: true })
  try {
    await run('python3', ['-m', 'venv', venv], { quiet: true })
    await run(resolve(venv, 'bin/pip'), ['install', '-q', 'edge-tts'], { quiet: true })
  } catch (error) {
    throw new Error(`Kon de venv met edge-tts niet maken (${venv}). Installeer python3-venv en probeer opnieuw.\n${error.message}`)
  }
}

function parseSrt(text) {
  const cues = []
  for (const block of text.trim().split(/\n\s*\n/)) {
    const lines = block.split('\n')
    const m = lines[1]?.match(/(\d+):(\d+):(\d+)[,.](\d+) --> (\d+):(\d+):(\d+)[,.](\d+)/)
    if (!m) continue
    const t = (h, mi, s, ms) => +h * 3600 + +mi * 60 + +s + +ms / 1000
    cues.push({ start: t(m[1], m[2], m[3], m[4]), end: t(m[5], m[6], m[7], m[8]), text: lines.slice(2).join(' ').trim() })
  }
  return cues
}

const words = JSON.parse(readFileSync(new URL('./pronunciation.json', import.meta.url), 'utf8')).words
const keep = (to) => (m) => (m[0] === m[0].toUpperCase() && m[0] !== m[0].toLowerCase() ? to[0].toUpperCase() + to.slice(1) : to)

/** Tekst zoals die naar de TTS gaat (uitspraaklijst toegepast, hoofdletterongevoelig, ook midden in samenstellingen). */
export const spoken = (text) => Object.entries(words).reduce((t, [pattern, to]) => t.replace(new RegExp(pattern, 'gi'), keep(to)), text)

/** Spreekt een tekst in met de gekozen stem; resultaat wordt per tekst-hash gecachet. Geeft ook de zinstijden (SRT van edge-tts). */
export async function synth(displayText, { voice, rate, raw = false }) {
  const text = raw ? displayText : spoken(displayText)
  const dir = resolve(cacheDir, 'tts')
  mkdirSync(dir, { recursive: true })
  const key = sha(`${voice}|${rate}|${text}`)
  const mp3 = resolve(dir, `${key}.mp3`)
  const srt = resolve(dir, `${key}.srt`)
  const ok = (f) => existsSync(f) && statSync(f).size > 0
  if (!ok(mp3) || !ok(srt)) {
    const txt = resolve(dir, `${key}.txt`)
    writeFileSync(txt, text)
    let lastError
    for (let attempt = 1; attempt <= 3; attempt++) {
      try {
        await run(edge, ['--voice', voice, `--rate=${rate}`, '--file', txt, '--write-media', mp3 + '.tmp', '--write-subtitles', srt + '.tmp'], { quiet: true })
        renameSync(mp3 + '.tmp', mp3)
        renameSync(srt + '.tmp', srt)
        lastError = undefined
        break
      } catch (error) {
        lastError = error
      }
    }
    if (lastError) throw lastError
  }
  return { mp3, spokenText: text, cues: parseSrt(readFileSync(srt, 'utf8')), duration: await duration(mp3) }
}
