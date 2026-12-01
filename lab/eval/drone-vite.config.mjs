// Bundelt de drone-kern voor Node-scripts (eval/drone-*.mjs): `npx vite build -c eval/drone-vite.config.mjs` (vanuit lab/).
import { defineConfig } from 'vite'
export default defineConfig({
  root: new URL('..', import.meta.url).pathname,
  publicDir: false,
  build: {
    lib: { entry: 'src/drone/index.ts', formats: ['es'], fileName: () => 'drone.mjs' },
    outDir: 'eval/.build-drone',
    emptyOutDir: true,
    minify: false,
    target: 'node22',
  },
})
