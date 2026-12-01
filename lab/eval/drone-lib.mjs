// Hulpfuncties voor de drone-evaluatie: frames decoderen met ffmpeg (grijs, volledige resolutie) en PNG's schrijven.
import { spawn, spawnSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'

export const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..')
export const SCRATCH = '/tmp/claude-1000/-home-developer-projects-roei-coach/b4209994-13cd-4205-bced-277a8ce25804/scratchpad/fase5b'
export const manifest = () => JSON.parse(readFileSync(join(ROOT, 'lab/eval/manifest.json'), 'utf8')).clips

export function probe(file) {
  const r = spawnSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=width,height,avg_frame_rate,nb_frames,codec_name,bit_rate:stream_tags=rotate:stream_side_data=rotation', '-of', 'json', file], { encoding: 'utf8' })
  return JSON.parse(r.stdout).streams[0]
}

/** Async-iterator over grijze frames {w,h,data,t}. fps = decodeer-framerate (standaard: bronframerate). */
export async function* streamGray(file, { w, h, fps, start = 0, dur = 0 }) {
  const args = ['-v', 'error']
  if (start) args.push('-ss', String(start))
  args.push('-i', file)
  if (dur) args.push('-t', String(dur))
  const vf = fps ? [`fps=${fps}`] : []
  // Y-vlak van yuv420p (zoals de app: ruwe luma van de decoder, geen bereikomzetting); ffmpeg's `-pix_fmt gray` rekent het bereik om en dithert
  args.push(...(vf.length ? ['-vf', vf.join(',')] : []), '-pix_fmt', 'yuv420p', '-f', 'rawvideo', '-')
  const p = spawn('ffmpeg', args, { stdio: ['ignore', 'pipe', 'inherit'] })
  const size = w * h
  const frameBytes = size + 2 * Math.ceil(w / 2) * Math.ceil(h / 2)
  let buf = Buffer.alloc(0)
  let i = 0
  for await (const chunk of p.stdout) {
    buf = buf.length ? Buffer.concat([buf, chunk]) : chunk
    while (buf.length >= frameBytes) {
      yield { w, h, data: new Uint8Array(buf.subarray(0, size)), i: i++ }
      buf = buf.subarray(frameBytes)
    }
  }
}

/** RGB (w*h*3) naar PNG via ffmpeg. */
export function writePng(rgb, w, h, path, scale = 1) {
  const vf = scale !== 1 ? ['-vf', `scale=iw*${scale}:ih*${scale}:flags=neighbor`] : []
  const r = spawnSync('ffmpeg', ['-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', `${w}x${h}`, '-i', '-', ...vf, path], { input: Buffer.from(rgb.buffer ?? rgb) })
  if (r.status !== 0) throw new Error(String(r.stderr))
}
