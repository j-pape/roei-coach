// Haalt de MediaPipe-modellen en WASM-bestanden op naar public/ zodat de app
// tijdens gebruik niets van een CDN hoeft te laden. Idempotent: bestanden met
// een kloppende SHA-256 worden overgeslagen. Een afwijkende hash is een fout.
import { createHash } from 'node:crypto'
import { copyFile, mkdir, readFile, rename, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = join(dirname(fileURLToPath(import.meta.url)), '..')
const publicDir = join(root, 'public')

const MODEL_BASE = 'https://storage.googleapis.com/mediapipe-models/pose_landmarker'

// Modellen: officiële Google-opslag, versie 1, float16.
const MODELS = [
  {
    name: 'pose_landmarker_full.task',
    url: `${MODEL_BASE}/pose_landmarker_full/float16/1/pose_landmarker_full.task`,
    sha256: '5134a3aad27a58b93da0088d431f366da362b44e3ccfbe3462b3827a839011b1',
  },
  {
    name: 'pose_landmarker_heavy.task',
    url: `${MODEL_BASE}/pose_landmarker_heavy/float16/1/pose_landmarker_heavy.task`,
    sha256: '64437af838a65d18e5ba7a0d39b465540069bc8aae8308de3e318aad31fcbc7b',
  },
]

// WASM: de bestanden uit het npm-pakket @mediapipe/tasks-vision (exact gepinde
// versie in package.json). Ze worden daar vandaan gekopieerd, zodat JS en WASM
// altijd dezelfde versie hebben. Hashes horen bij @mediapipe/tasks-vision 1.2.3.
const WASM = [
  ['vision_wasm_internal.js', '2aa5fd3fdd3d8208cd7587df0bb19fb6925c4ea16a76dd025aedc1f64d6a6309'],
  ['vision_wasm_internal.wasm', '225bc06c0f51a9cf31fea0e9e0b0243e9e01fb5ef332cc1a7fa6656dbdfdaabf'],
  ['vision_wasm_module_internal.js', 'd29996249490361715c769c6a49b43ad47e6ac9a28a8e8bce8d02b238e897851'],
  ['vision_wasm_module_internal.wasm', 'a269e84b12aefc93c9d6a4d62b01f41e5434a9fa941533bb8e75b1e3d1669e46'],
]

const sha256 = (buf) => createHash('sha256').update(buf).digest('hex')

async function existingHash(path) {
  try {
    return sha256(await readFile(path))
  } catch {
    return null
  }
}

async function ensureWasm() {
  const srcDir = join(root, 'node_modules', '@mediapipe', 'tasks-vision', 'wasm')
  const dstDir = join(publicDir, 'wasm')
  await mkdir(dstDir, { recursive: true })
  for (const [name, expected] of WASM) {
    const dst = join(dstDir, name)
    if ((await existingHash(dst)) === expected) continue
    const src = join(srcDir, name)
    const actual = await existingHash(src)
    if (actual !== expected) {
      throw new Error(`SHA-256 van ${src} klopt niet (verwacht ${expected}, kreeg ${actual})`)
    }
    await copyFile(src, dst)
    console.log(`wasm: ${name} gekopieerd`)
  }
}

async function ensureModels() {
  const dstDir = join(publicDir, 'models')
  await mkdir(dstDir, { recursive: true })
  for (const m of MODELS) {
    const dst = join(dstDir, m.name)
    if ((await existingHash(dst)) === m.sha256) continue
    console.log(`model: ${m.name} downloaden van ${m.url}`)
    const res = await fetch(m.url)
    if (!res.ok) throw new Error(`Download van ${m.url} mislukt: HTTP ${res.status}`)
    const buf = Buffer.from(await res.arrayBuffer())
    const actual = sha256(buf)
    if (actual !== m.sha256) {
      throw new Error(`SHA-256 van ${m.name} klopt niet (verwacht ${m.sha256}, kreeg ${actual})`)
    }
    await writeFile(dst + '.part', buf)
    await rename(dst + '.part', dst)
  }
}

await ensureWasm()
await ensureModels()
console.log('Modellen en WASM staan klaar in public/')
