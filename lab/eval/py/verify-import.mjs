// Leest alle lab/eval/out/py/json/*.roei.json terug met de TS-importer (parseDocument) en controleert dat opnieuw
// serialiseren identiek is. Gebruik: node --experimental-transform-types --no-warnings verify-import.mjs [map]
import { readdirSync, readFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import './ts-loader.mjs'

const labRoot = process.env.ROEI_LAB_ROOT ?? resolve(import.meta.dirname, '..', '..')
const { parseDocument, serializeDocument } = await import(resolve(labRoot, 'src/analysis/exportSchema.ts'))
const dir = process.argv[2] ?? resolve(labRoot, 'eval/out/py/json')
let ok = 0, bad = 0
for (const f of readdirSync(dir).filter((x) => x.endsWith('.roei.json')).sort()) {
  try {
    const text = readFileSync(join(dir, f), 'utf8')
    const d = parseDocument(text)
    if (serializeDocument(d) !== text) throw new Error('niet idempotent')
    ok++
  } catch (e) {
    bad++
    console.log('FOUT', f, e.message)
  }
}
console.log(`import ok: ${ok}, fout: ${bad}`)
process.exit(bad ? 1 : 0)
