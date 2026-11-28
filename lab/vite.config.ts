import vue from '@vitejs/plugin-vue'
import { readFileSync } from 'node:fs'
import { defineConfig } from 'vitest/config'

const readVersion = (path: string): string =>
  (JSON.parse(readFileSync(new URL(path, import.meta.url), 'utf8')) as { version: string }).version

export default defineConfig({
  plugins: [vue()],
  define: {
    __TASKS_VISION_VERSION__: JSON.stringify(readVersion('./node_modules/@mediapipe/tasks-vision/package.json')),
    __APP_VERSION__: JSON.stringify(readVersion('./package.json')),
  },
  server: {
    host: '0.0.0.0',
    port: 5173,
    strictPort: true,
    allowedHosts: ['lab', 'localhost', '127.0.0.1'],
    // Docker op Windows/WSL: bestandswijzigingen komen niet altijd door via inotify.
    watch: process.env.CHOKIDAR_USEPOLLING === 'true' ? { usePolling: true } : undefined,
  },
  test: {
    environment: 'node',
    include: ['tests/**/*.test.ts'],
  },
})
