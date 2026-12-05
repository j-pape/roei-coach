import { spawn } from 'node:child_process'
import { createHash } from 'node:crypto'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

export const here = dirname(fileURLToPath(import.meta.url))
export const toolsDir = resolve(here, '..')
export const repoRoot = resolve(toolsDir, '../..')
export const cacheDir = resolve(toolsDir, '.cache')
export const outDir = resolve(toolsDir, 'out')

export const sha = (text) => createHash('sha256').update(text).digest('hex').slice(0, 20)

export function run(cmd, args, opts = {}) {
  return new Promise((resolvePromise, reject) => {
    const child = spawn(cmd, args, { stdio: opts.quiet ? ['ignore', 'pipe', 'pipe'] : 'inherit', cwd: opts.cwd, env: { ...process.env, ...(opts.env ?? {}) } })
    let out = ''
    let err = ''
    child.stdout?.on('data', (d) => (out += d))
    child.stderr?.on('data', (d) => (err += d))
    child.on('error', reject)
    child.on('close', (code) => {
      if (code === 0) resolvePromise(out)
      else reject(new Error(`${cmd} ${args.join(' ').slice(0, 300)} -> exit ${code}\n${err.slice(-1500)}`))
    })
  })
}

export const ffmpeg = (args) => run('ffmpeg', ['-y', '-v', 'error', '-nostdin', ...args], { quiet: true })

export async function duration(file) {
  const out = await run('ffprobe', ['-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', file], { quiet: true })
  return parseFloat(out.trim())
}

export const mmss = (s) => `${Math.floor(s / 60)}:${String(Math.round(s % 60)).padStart(2, '0')}`
