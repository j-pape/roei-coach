import { defineConfig } from 'vite'

// Bundelt de pure analysiskern voor Node-scripts (eval/score.mjs): `npm run build:analysis`.
export default defineConfig({
  publicDir: false,
  build: {
    lib: { entry: 'src/analysis/index.ts', formats: ['es'], fileName: () => 'analysis.mjs' },
    outDir: 'eval/.build',
    emptyOutDir: true,
    minify: false,
    target: 'node22',
  },
})
