import { defineConfig } from '@playwright/test'
const ch = process.env.PLAYWRIGHT_CHROME_CHANNEL
export default defineConfig({
  testDir: './tests/browser',
  timeout: 45000,
  reporter: [['list']],
  outputDir: './test-results/pw',
  use: { baseURL: process.env.BASE_URL ?? 'http://127.0.0.1:5175' },
  projects: [
    { name: 'desktop', use: { browserName: 'chromium', channel: ch, viewport: { width: 1440, height: 900 } } },
    { name: 'mobile', use: { browserName: 'chromium', channel: ch, viewport: { width: 390, height: 844 }, hasTouch: true } }
  ]
})
