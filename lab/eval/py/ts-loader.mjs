// Laat Node (type stripping) de TypeScript-rekenkern in lab/src/analysis laden zonder bundler of node_modules:
// de bronbestanden importeren elkaar zonder extensie ('./landmarks'); deze hook voegt .ts toe.
import { register } from 'node:module'
register('data:text/javascript,' + encodeURIComponent(`
export async function resolve(specifier, context, next) {
  if (specifier.startsWith('.') && !/\\.[cm]?[jt]s$/.test(specifier)) {
    try { return await next(specifier + '.ts', context) } catch {}
  }
  return next(specifier, context)
}`), import.meta.url)
