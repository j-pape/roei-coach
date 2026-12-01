import { SITE } from './i18n/site'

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
        { rel: 'icon', type: 'image/svg+xml', href: '/icon.svg' },
        { rel: 'icon', type: 'image/x-icon', sizes: '48x48', href: '/favicon.ico' },
        { rel: 'apple-touch-icon', href: '/apple-touch-icon.png' }
      ]
    }
  },
  runtimeConfig: { public: { siteUrl: SITE.url } },
  experimental: { payloadExtraction: false },
  nitro: {
    output: { dir: process.env.NUXT_NITRO_OUTPUT_DIR || '.output' },
    prerender: { routes: ['/', '/schermafbeeldingen/', '/privacy/', '/hulp/', '/404.html'], crawlLinks: true, failOnError: true }
  }
})
