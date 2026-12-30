import { fileURLToPath } from 'node:url'
import { SITE } from './i18n/site'

// De analysecode komt uit het lab (../lab/src), niet uit een kopie: website en lab blijven daardoor gelijk (zie README, "Analyse-pagina").
// In Docker staat lab/src op dezelfde plek naast website/ (zie Dockerfile). @mediapipe/tasks-vision komt uit de node_modules van de website.
const labSrc = fileURLToPath(new URL('../lab/src', import.meta.url))
const tasksVision = fileURLToPath(new URL('./node_modules/@mediapipe/tasks-vision', import.meta.url))

export default defineNuxtConfig({
  srcDir: '.',
  compatibilityDate: '2025-07-01',
  devtools: { enabled: false },
  telemetry: false,
  css: ['~/assets/main.css'],
  app: {
    head: {
      htmlAttrs: { lang: 'nl' },
      meta: [
        { name: 'viewport', content: 'width=device-width, initial-scale=1' },
        { name: 'theme-color', content: '#0b2a4a' }
      ],
      link: [
        { rel: 'icon', type: 'image/svg+xml', sizes: 'any', href: '/favicon.svg' },
        { rel: 'icon', type: 'image/x-icon', sizes: '16x16 32x32 48x48', href: '/favicon.ico' },
        { rel: 'apple-touch-icon', href: '/apple-touch-icon.png' }
      ]
    }
  },
  alias: { '@lab': labSrc },
  vite: {
    resolve: { alias: { '@mediapipe/tasks-vision': tasksVision } },
    server: { fs: { allow: [labSrc, '.'] } },
    optimizeDeps: { exclude: ['@mediapipe/tasks-vision'] }
  },
  runtimeConfig: { public: { siteUrl: SITE.url } },
  experimental: { payloadExtraction: false },
  nitro: {
    output: { dir: process.env.NUXT_NITRO_OUTPUT_DIR || '.output' },
    prerender: { routes: ['/', '/analyse/', '/video/', '/roeihaal/', '/roeihaal/start/', '/schermafbeeldingen/', '/privacy/', '/hulp/', '/404.html'], crawlLinks: true, failOnError: true }
  }
})
