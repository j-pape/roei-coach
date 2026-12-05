// Zet de MediaPipe-bestanden voor /analyse/ klaar in public/analyse/mediapipe/ (niet in git; zie .gitignore):
//  - WASM + loader: uit het npm-pakket @mediapipe/tasks-vision (exact gepinde versie in package.json), zodat JS en WASM dezelfde versie hebben;
//  - het pose-model pose_landmarker_heavy.task (31 MB; de site gebruikt alleen heavy, na bevestiging van de bezoeker): officiële Google-opslag (zelfde bron en hash als lab/scripts/fetch-models.mjs). Als lab/public/models/ het
//    bestand al heeft (met kloppende hash) wordt dat gebruikt, zodat een lokale build niet opnieuw downloadt.
// Idempotent; een afwijkende SHA-256 is een fout. Aangeroepen door `npm run generate` en `npm run dev` (pre-scripts).
import { createHash } from 'node:crypto'
import { copyFile, mkdir, readFile, rename, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = join(dirname(fileURLToPath(import.meta.url)), '..')
const out = join(root, 'public', 'analyse', 'mediapipe')

// Hashes horen bij @mediapipe/tasks-vision 1.2.3 (gelijk aan lab/scripts/fetch-models.mjs).
// Alleen de SIMD-variant zonder module-worker wordt gebruikt (vision_wasm_module_internal.* is voor module-workers; de pagina draait op de hoofdthread).
const WASM = [
  ['vision_wasm_internal.js', '2aa5fd3fdd3d8208cd7587df0bb19fb6925c4ea16a76dd025aedc1f64d6a6309'],
  ['vision_wasm_internal.wasm', '225bc06c0f51a9cf31fea0e9e0b0243e9e01fb5ef332cc1a7fa6656dbdfdaabf'],
]
const MODEL = {
  name: 'pose_landmarker_heavy.task',
  url: 'https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_heavy/float16/1/pose_landmarker_heavy.task',
  sha256: '64437af838a65d18e5ba7a0d39b465540069bc8aae8308de3e318aad31fcbc7b',
}

const sha256 = (buf) => createHash('sha256').update(buf).digest('hex')
const hashOf = async (p) => { try { return sha256(await readFile(p)) } catch { return null } }

await mkdir(out, { recursive: true })
for (const [name, expected] of WASM) {
  const dst = join(out, name)
  if ((await hashOf(dst)) === expected) continue
  const src = join(root, 'node_modules', '@mediapipe', 'tasks-vision', 'wasm', name)
  const actual = await hashOf(src)
  if (actual !== expected) throw new Error(`SHA-256 van ${src} klopt niet (verwacht ${expected}, kreeg ${actual})`)
  await copyFile(src, dst)
  console.log(`mediapipe: ${name} gekopieerd`)
}
const dst = join(out, MODEL.name)
if ((await hashOf(dst)) !== MODEL.sha256) {
  const local = join(root, '..', 'lab', 'public', 'models', MODEL.name)
  if ((await hashOf(local)) === MODEL.sha256) {
    await copyFile(local, dst)
    console.log(`mediapipe: ${MODEL.name} gekopieerd uit lab/public/models`)
  } else {
    console.log(`mediapipe: ${MODEL.name} downloaden van ${MODEL.url}`)
    const res = await fetch(MODEL.url)
    if (!res.ok) throw new Error(`Download van ${MODEL.url} mislukt: HTTP ${res.status}`)
    const buf = Buffer.from(await res.arrayBuffer())
    if (sha256(buf) !== MODEL.sha256) throw new Error(`SHA-256 van ${MODEL.name} klopt niet`)
    await writeFile(dst + '.part', buf)
    await rename(dst + '.part', dst)
  }
}
console.log('mediapipe: bestanden staan klaar in public/analyse/mediapipe/')
