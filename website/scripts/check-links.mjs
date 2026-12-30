// Linkcheck: volgt alle interne links, bronnen (img, link, script) en #ankers vanaf de startpagina. Faalt bij fouten.
// Gebruik: BASE_URL=http://127.0.0.1:5175 node scripts/check-links.mjs
const base = (process.env.BASE_URL ?? 'http://127.0.0.1:5175').replace(/\/$/, '')
const seen = new Map()
const queue = ['/']
const errors = []
const externals = new Set()
// The only external links on the site, per page: the donation link on the homepage and the literature of the two stroke pages.
const allowedExternal = {
  '/roeihaal/': [
    'https://ojs.ub.uni-konstanz.de/cpa/article/view/4054/3753',
    'https://pmc.ncbi.nlm.nih.gov/articles/PMC7739831',
    'https://www.cambridge.org/core/product/C2B6C018FF1B7A677A1A1EC5FAE5B458'
  ],
  '/roeihaal/start/': [
    'https://ojs.ub.uni-konstanz.de/cpa/article/view/4054/3753',
    'https://pmc.ncbi.nlm.nih.gov/articles/PMC7739831',
    'https://ojs.ub.uni-konstanz.de/cpa/article/view/853/779',
    'https://europepmc.org/article/MED/8262708',
    'https://europepmc.org/article/MED/21510717',
    ...['8226473', '8964751', '40536521', '15618339', '20689463', '31342000', '20424855'].map((id) => `https://europepmc.org/article/MED/${id}`),
    'https://www.frontiersin.org/journals/sports-and-active-living/articles/10.3389/fspor.2021.801617/full'
  ],
  '/': ['https://www.paypal.com/donate/?business=P6846Q29HZSME&no_recurring=1&item_name=Een+kop+koffie+%281%2C50%29+helpt+al+om+alle+apps+up-and-running+te+houden+zonder+advertenties&currency_code=EUR']
}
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
    if (/^https?:\/\//.test(r)) { if (!r.startsWith(base) && !r.startsWith('https://roei-coach.nl/') && !allowedExternal[path]?.includes(r.replaceAll('&amp;', '&'))) externals.add(`${path} -> ${r}`); continue }
    const u = new URL(r, base + path)
    queue.push(u.pathname)
  }
}
// bronnen in stylesheets (lettertypen, afbeeldingen via url(...)): moeten bestaan en mogen niet extern zijn (CSP font-src 'self')
const sheets = new Set()
for (const [path, html] of pages) for (const r of refs(html)) if (/\.css(\?|$)/.test(r)) sheets.add(new URL(r, base + path).pathname)
let cssUrls = 0
for (const sh of sheets) {
  const css = await (await fetch(base + sh)).text()
  for (const m of css.matchAll(/url\(\s*['"]?([^'")]+)['"]?\s*\)/g)) {
    const r = m[1]
    if (/^(data:|#)/.test(r)) continue
    if (/^https?:\/\//.test(r) || r.startsWith('//')) { errors.push(`externe bron in css: ${sh} -> ${r}`); continue }
    cssUrls++
    const res = await fetch(new URL(r, base + sh))
    if (!res.ok) errors.push(`${res.status} ${r} (in ${sh})`)
  }
}
console.log(`${sheets.size} stylesheet(s), ${cssUrls} url()-bron(nen) gecontroleerd`)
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
