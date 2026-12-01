// Linkcheck: volgt alle interne links, bronnen (img, link, script) en #ankers vanaf de startpagina. Faalt bij fouten.
// Gebruik: BASE_URL=http://127.0.0.1:5175 node scripts/check-links.mjs
const base = (process.env.BASE_URL ?? 'http://127.0.0.1:5175').replace(/\/$/, '')
const seen = new Map()
const queue = ['/']
const errors = []
const externals = new Set()
const refs = (html) => [...html.matchAll(/\s(?:href|src)="([^"]+)"/g)].map((m) => m[1])
const ids = (html) => new Set([...html.matchAll(/\sid="([^"]+)"/g)].map((m) => m[1]))
const pages = new Map()
while (queue.length) {
  const path = queue.shift()
  if (seen.has(path)) continue
  const res = await fetch(base + path)
  seen.set(path, res.status)
  if (!res.ok) { errors.push(`${res.status} ${path}`); continue }
  if (!(res.headers.get('content-type') ?? '').includes('text/html')) continue
  const html = await res.text()
  pages.set(path, html)
  for (const r of refs(html)) {
    if (/^(mailto:|tel:|data:|javascript:)/.test(r)) continue
    if (/^https?:\/\//.test(r)) { if (!r.startsWith(base) && !r.startsWith('https://roei-coach.nl/')) externals.add(`${path} -> ${r}`); continue }
    const u = new URL(r, base + path)
    queue.push(u.pathname)
  }
}
// ankers
for (const [path, html] of pages) {
  for (const r of refs(html)) {
    if (!r.includes('#') || /^https?:/.test(r)) continue
    const u = new URL(r, base + path)
    const target = pages.get(u.pathname)
    if (target && u.hash.length > 1 && !ids(target).has(u.hash.slice(1))) errors.push(`anker ontbreekt: ${path} -> ${r}`)
  }
}
console.log(`${seen.size} URL's gecontroleerd, ${pages.size} pagina's`)
if (externals.size) { console.log('Externe verwijzingen (niet toegestaan op deze site):'); externals.forEach((e) => console.log('  ' + e)); errors.push('externe verwijzingen gevonden') }
if (errors.length) { console.error(errors.join('\n')); process.exit(1) }
console.log('Linkcheck OK')
