import { test, expect, type Page } from '@playwright/test'
import { MASS, POWER, PRESETS, bestStart, compareSteady, compareStroke, energySplit, forcesFor, simulate, solveForce, squatKg, startPlan, weightRows } from '../../lib/roeihaal/start.js'

const shotDir = process.env.SHOT_DIR
const build = [.6, .7, .8, .9]
const split = (speed: number) => { const s = Math.round(500 / speed); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}` }

// Reference values of the start calculation, computed independently of start.js (constant 0.65 s recovery).
test.describe('start model', () => {

  test('reproduces the reference table with a constant 0.65 s recovery', () => {
    const table: [number, number, string[], number][] = [
      [400, 256, ['10:25', '3:06', '2:24', '2:06', '2:04'], 29.0],
      [500, 322, ['9:08', '2:46', '2:11', '1:56', '1:55'], 26.7],
      [600, 386, ['8:12', '2:33', '2:01', '1:49', '1:49'], 25.1],
      [800, 515, ['6:55', '2:14', '1:49', '1:39', '1:39'], 22.8]
    ]
    for (const [force, watts, splits, t100] of table) {
      const r = simulate({ boat: '1x', forces: [force], lengths: build, recovery: () => .65 })
      expect(Math.round(r.watts)).toBe(watts)
      expect([1, 3, 5, 10, 60].map((n) => split(r.strokes[n - 1]!.speed))).toEqual(splits)
      expect(r.t100).toBeCloseTo(t100, 1)
    }
    for (const [boat, watts, end, t100] of [['2x', 394, '1:39', 23.4], ['4-', 428, '1:24', 20.9], ['8+', 445, '1:16', 19.8]] as const) {
      const r = simulate({ boat, forces: [600], lengths: build, recovery: () => .65 })
      expect([Math.round(r.watts), split(r.speed)]).toEqual([watts, end])
      expect(r.t100).toBeCloseTo(t100, 1)
    }
  })

  test('slip per stroke: half in the first, about 20% from the fifth, hardly depending on the force', () => {
    for (const force of [300, 600, 900]) {
      const slip = simulate({ boat: '1x', forces: [force], lengths: build }).strokes.map((s) => s.slip * 100)
      expect(slip[0]).toBeCloseTo(51.6, 0)
      expect(Math.abs(slip[1]! - 30)).toBeLessThan(1.5)
      expect(Math.abs(slip[2]! - 25)).toBeLessThan(1.5)
      expect(Math.abs(slip[3]! - 22)).toBeLessThan(1.5)
      expect(Math.abs(slip[4]! - 21)).toBeLessThan(1.5)
    }
  })

  test('least-slip shape: small gain at the start, cos^2 at constant speed', () => {
    for (const [boat, good, best] of [['1x', 21.5, 20.8], ['8+', 18.6, 17.7]] as const) {
      const c = compareSteady(boat)
      expect(c.good.loss * 100).toBeCloseTo(good, 1)
      expect(c.best.loss * 100).toBeCloseTo(best, 1)
    }
    const config = { boat: '1x', forces: [600], lengths: build }
    const run = simulate(config)
    const first = compareStroke(run, 1, config), fifth = compareStroke(run, 5, config)
    expect(first.good.loss * 100).toBeCloseTo(51.6, 1)
    expect(first.best.loss * 100).toBeCloseTo(49.9, 1)
    expect((fifth.good.loss - fifth.best.loss) * 100).toBeLessThan(.3)
    for (const boat of ['1x', '2x', '2-', '4x', '4-', '8+']) {
      const c = { boat, forces: [600], lengths: build }, r = simulate(c)
      for (const n of [1, 3, 5]) {
        const x = compareStroke(r, n, c), gain = (x.good.loss - x.best.loss) * 100
        expect(gain).toBeGreaterThan(0)
        expect(gain).toBeLessThan(2.3)
      }
    }
  })

  test('the least-slip shape also beats the good curve for other lengths and at the catch only', () => {
    for (const side of ['both', 'catch'] as const) {
      const config = { boat: '1x', forces: [544], lengths: [.4, .5, .55, .75, .85], side }
      const run = simulate(config)
      for (const n of [1, 3, 5]) {
        const x = compareStroke(run, n, config)
        expect(x.best.loss).toBeLessThan(x.good.loss)
      }
    }
  })

  test('shorter first strokes: slightly faster, more slip on both sides; always half is slower', () => {
    const forces = [solveForce('1x', 350)]
    const run = (lengths: number[], side: 'both' | 'catch' = 'both') => simulate({ boat: '1x', forces, lengths, side })
    const long = run([]), both = run(build), atCatch = run(build, 'catch')
    expect(both.t100).toBeLessThan(long.t100)
    expect(atCatch.t100).toBeLessThan(both.t100)
    expect(both.strokes[0]!.slip).toBeGreaterThan(long.strokes[0]!.slip)
    expect(atCatch.strokes[0]!.slip).toBeLessThan(both.strokes[0]!.slip)
    expect(run(Array(60).fill(.5)).t100).toBeGreaterThan(long.t100 + 1)
    expect(bestStart({ boat: '1x', forces, mass: MASS.initial, rate: 40 })).toMatchObject({ preset: 'build', side: 'catch' })
  })

  // Computed independently (weight.mjs): drag grows with the square root of the total mass; 386 W, constant 0.65 s.
  test('a heavier rower sinks the hull deeper: more drag at the same force', () => {
    for (const [boat, force, mass, end, t100] of [['1x', 600, 60, 104.4, 23.8], ['1x', 600, 100, 112.3, 26.3], ['8+', 521.3, 60, 76.1, 19.5], ['8+', 521.3, 100, 81.6, 21.9]] as const) {
      const r = simulate({ boat, forces: [force], mass, lengths: build, recovery: () => .65 })
      expect(500 / r.speed).toBeCloseTo(end, 0)
      expect(Math.abs(500 / r.speed - end)).toBeLessThan(.1)
      expect(r.t100).toBeCloseTo(t100, 1)
    }
  })

  // Computed independently (wkg.mjs): single, constant 0.65 s recovery, 386 W for an 80 kg rower.
  test('light or heavy rower: equal watts, equal watts per kg and in between', () => {
    const config = { boat: '1x', lengths: build, recovery: () => .65 }
    const expected: [number, number[], number[]][] = [
      [0, [386, 4.46, 23.8, 104.4], [386, 5.28, 26.3, 112.3]],
      [1, [290, 5.03, 26.2, 114.5], [483, 4.80, 24.4, 104.6]],
      [2 / 3, [319, 4.83, 25.4, 111.0], [448, 4.95, 25.0, 107.1]]
    ]
    for (const [exponent, light, heavy] of expected) {
      const rows = weightRows(config, 386, exponent)
      for (const [row, [watts, t10, t100, end]] of [[rows[0]!, light], [rows[4]!, heavy]] as const) {
        expect(Math.round(row.watts)).toBe(watts)
        expect(Math.abs(row.t10 - t10!)).toBeLessThan(.011)
        expect(Math.abs(row.t100 - t100!)).toBeLessThan(.06)
        expect(Math.abs(500 / row.speed - end!)).toBeLessThan(.1)
      }
    }
  })

  test('at equal watts the lighter rower is faster over 10 and 100 m in every boat', () => {
    for (const boat of ['1x', '2x', '2-', '4x', '4-', '8+']) {
      for (const power of [200, 600]) {
        const rows = weightRows({ boat, lengths: build, rate: 40 }, power, 0)
        for (let i = 1; i < rows.length; i++) {
          expect(rows[i]!.t10).toBeGreaterThan(rows[i - 1]!.t10)
          expect(rows[i]!.t100).toBeGreaterThan(rows[i - 1]!.t100)
        }
      }
    }
  })

  test('start plan: the chosen seconds give the strokes, the store is a comparison', () => {
    const config = { boat: '1x', power: 315, ratio: 1.6, settle: 5, lengths: build }
    const plan = startPlan(config)
    expect([plan.hardStrokes, +plan.hardSeconds.toFixed(1), Math.round(plan.settledWatts), plan.band]).toEqual([8, 12.3, 315, 'within'])
    expect(plan.budget).toEqual({ low: 1840, mid: 2640, high: 4000 })
    // n is the number of strokes whose end is closest to the chosen time
    for (let seconds = 5; seconds <= 20; seconds++) expect(Math.abs(startPlan({ ...config, seconds }).hardSeconds - seconds)).toBeLessThan(1)
    // the hint is the longest hard phase that fits the middle estimate
    expect(plan.fits.mid).toMatchObject({ hardStrokes: 9 })
    expect(startPlan({ ...config, seconds: 14 }).extra).toBeLessThanOrEqual(2640)
    // a flat plateau of 189 W above race power would fill the store in 14.0 s
    expect(plan.budget.mid / (315 * .6)).toBeCloseTo(14, 1)
    // strokes 1 and 2: the boat stands still
    expect(plan.strokes[0]!.watts).toBeLessThan(315)
    expect(startPlan({ ...config, seconds: 5 }).band).toBe('below')
    expect(startPlan({ ...config, seconds: 20, ratio: 1.7, settle: 8 }).band).toBe('above')
  })

  test('energy split adds up to the watts, the store only empties', () => {
    const run = simulate({ boat: '1x', forces: [solveForce('1x', 350)], lengths: build })
    const start = energySplit(run.strokes, 315, 80)[0]!
    expect(start.fast / run.strokes[0]!.watts).toBeGreaterThan(.6)
    for (const mass of [55, 80, 105]) {
      for (const [watts, race] of [[350, 315], [900, 150], [200, 600]] as const) {
        const { strokes } = simulate({ boat: '1x', forces: [solveForce('1x', watts, mass)], mass, lengths: build })
        const split = energySplit(strokes, race, mass)
        let left = 1
        split.forEach((e, i) => {
          expect(e.aerobic + e.fast + e.lactate).toBeCloseTo(strokes[i]!.watts, 6)
          for (const part of [e.aerobic, e.fast, e.lactate]) expect(part).toBeGreaterThanOrEqual(0)
          expect(e.left).toBeLessThanOrEqual(left)
          expect(e.left).toBeGreaterThanOrEqual(0)
          left = e.left
        })
        // stroke 1: mainly the fast store, and lactate is already there
        const first = split[0]!
        expect(first.fast).toBeGreaterThan(Math.max(first.aerobic, first.lactate))
        expect(first.lactate / strokes[0]!.watts).toBeGreaterThan(.2)
      }
    }
  })

  test('handle force as squat weight at 80 kg', () => {
    const table = [[600, 24, 17, 32], [700, 39, 32, 49], [800, 55, 46, 65], [900, 71, 61, 83], [1000, 86, 75, 100], [1100, 102, 90, 116], [1200, 118, 104, 133]]
    for (const [force, kg, low, high] of table) {
      const q = squatKg(force!, 80)
      for (const [got, want] of [[q.kg, kg], [q.low, low], [q.high, high]]) expect(Math.abs(Math.round(got!) - want!)).toBeLessThanOrEqual(1)
    }
  })

  test('the power slider reaches 1200 N in every boat', () => {
    for (const boat of ['1x', '2x', '2-', '4x', '4-', '8+']) expect(solveForce(boat, POWER.max)).toBeGreaterThanOrEqual(1200)
  })

  test('force per stroke feeds the whole calculation', () => {
    expect(forcesFor(500, [.8, .85, .9, .95]).map(Math.round)).toEqual([400, 425, 450, 475, 500, 500])
    const equal = simulate({ boat: '1x', forces: [500], lengths: build }), rising = simulate({ boat: '1x', forces: forcesFor(500, [.8, .85, .9, .95]), lengths: build })
    expect(rising.t100).toBeGreaterThan(equal.t100)
    expect(rising.strokes[0]!.watts).toBeLessThan(equal.strokes[0]!.watts)
    expect(rising.strokes[0]!.driveTime).toBeGreaterThan(equal.strokes[0]!.driveTime)
    expect(rising.speed).toBeCloseTo(equal.speed, 3)
  })

  test('force per stroke can differ and is reported per stroke', () => {
    const r = simulate({ boat: '1x', forces: [400, 600], count: 3 })
    expect(r.strokes.map((s) => Math.round(s.peakForce))).toEqual([400, 600, 600])
    for (const s of r.strokes) {
      expect(s.meanForce).toBeLessThan(s.peakForce)
      expect(s.driveWatts).toBeGreaterThan(s.watts)
      expect(s.handleSpeed).toBeGreaterThan(0)
    }
  })
})

const set = (page: Page, name: string, value: number) => page.getByRole('slider', { name, exact: true }).fill(String(value))
const figure = (page: Page, id: string) => page.getByTestId(`start-${id}`).locator('dd')

test.describe('start page', () => {
  const external: string[] = []
  const errors: string[] = []
  test.beforeEach(async ({ page }, info) => {
    external.length = 0
    errors.length = 0
    page.on('request', (r) => { if (!r.url().startsWith(info.project.use.baseURL ?? 'http://site')) external.push(r.url()) })
    page.on('pageerror', (e) => errors.push(String(e)))
    page.on('console', (m) => { if (m.type() === 'error' || m.type() === 'warning') errors.push(m.text()) })
    await page.goto('/roeihaal/start/', { waitUntil: 'networkidle' })
    await page.waitForFunction(() => '__vue_app__' in document.getElementById('__nuxt')!)
  })
  test.afterEach(() => {
    expect(external).toEqual([])
    expect(errors).toEqual([])
  })

  // boat, watts, preset, side, rate, mass -> peak force, end split, 50 m, 100 m, rate, strokes to 95% (computed independently)
  test('slider positions give the independently computed values', async ({ page }) => {
    const cases: [string, number, string, string, number, number, string[]][] = [
      ['Skiff (1x)', 350, 'build', 'both', 40, 80, ['544 N', '1:52', '14,6 s', '25,8 s', '40', '7 halen']],
      ['Skiff (1x)', 200, 'build', 'both', 40, 80, ['328 N', '2:14', '17,8 s', '31,3 s', '38', '8 halen']],
      ['Skiff (1x)', 600, 'build', 'both', 40, 80, ['933 N', '1:34', '12,1 s', '21,6 s', '40', '6 halen']],
      ['Acht (8+)', 350, 'build', 'both', 40, 80, ['472 N', '1:22', '12,9 s', '21,4 s', '40', '10 halen']],
      ['Skiff (1x)', 350, 'long', 'both', 40, 80, ['544 N', '1:52', '14,8 s', '26,1 s', '40', '6 halen']],
      ['Skiff (1x)', 350, 'half', 'catch', 40, 80, ['544 N', '1:52', '14,6 s', '25,8 s', '40', '6 halen']],
      ['Vier zonder (4-)', 420, 'five', 'both', 36, 95, ['654 N', '1:27', '14,2 s', '23,1 s', '36', '10 halen']],
      ['Skiff (1x)', 350, 'build', 'both', 48, 60, ['507 N', '1:47', '13,7 s', '24,5 s', '43', '6 halen']]
    ]
    for (const [boat, watts, preset, side, rate, mass, expected] of cases) {
      await page.getByRole('button', { name: boat }).click()
      await set(page, 'Vermogen per roeier', watts)
      await set(page, 'Starttempo', rate)
      await set(page, 'Gewicht per roeier', mass)
      await page.getByRole('combobox', { name: 'Startlengtes' }).selectOption(preset)
      if (preset !== 'long') await page.getByRole('combobox', { name: 'Inkorten' }).selectOption(side)
      for (const [i, id] of ['force', 'split', 't50', 't100', 'rate', 'n95'].entries()) await expect(figure(page, id)).toHaveText(expected[i]!)
    }
    await expect(page.getByTestId('rate-limit')).toContainText('Tempo 48 haal je niet')
  })

  test('comparison table, best start and own lengths', async ({ page }) => {
    const table = page.getByTestId('compare-table').locator('tbody tr')
    await expect(table).toHaveCount(PRESETS.length * 2 - 1)
    await expect(page.getByTestId('compare-long-both').locator('td')).toHaveText(['Meteen lang', '14,8 s', '26,1 s', '47%'])
    await page.getByRole('button', { name: 'Beste start' }).click()
    await expect(page.getByRole('status')).toHaveText('Beste start: Oplopend, alleen bij de inpik. Over 100 meter 0,3 s sneller dan Meteen lang. Gerekend met de goede haal en elke haal even hard.')
    await expect(page.getByRole('combobox', { name: 'Inkorten' })).toHaveValue('catch')
    await expect(table.and(page.locator('.on'))).toHaveAttribute('data-testid', 'compare-build-catch')
    await set(page, 'Vermogen per roeier', 360)
    await expect(page.getByRole('status')).toHaveText('')
    await page.getByRole('combobox', { name: 'Startlengtes' }).selectOption('custom')
    await expect(page.getByRole('slider', { name: 'Haal 1' })).toHaveValue('60')
    await set(page, 'Haal 1', 45)
    await expect(page.getByTestId('you-table').locator('tbody tr').first().locator('td').nth(1)).toHaveText('45%')
    await expect(table).toHaveCount(PRESETS.length * 2)
  })

  test('how it feels in your legs: table, list, weight and force per stroke', async ({ page }) => {
    const rows = page.getByTestId('squat-table').locator('tbody tr')
    await expect(rows).toHaveCount(7)
    await expect(rows.nth(0).locator('th')).toHaveText('600 N dichtst bij jouw 544 N op snelheid')
    await expect(rows.nth(0)).toHaveClass(/on/)
    await expect(rows.nth(0).locator('td')).toHaveText(['25 kg', '17–32 kg'])
    await expect(rows.nth(6).locator('td')).toHaveText(['120 kg', '104–133 kg'])
    await expect(page.getByTestId('squat-table').locator('caption')).toHaveText('Van piekkracht naar squat, voor een roeier van 80 kg')
    await expect(page.getByTestId('safety')).toBeVisible()
    await expect(page.getByTestId('safety')).toContainText('Ben je jonger dan 18?')
    const list = page.getByTestId('squat-list').locator('li')
    await expect(list).toHaveCount(6)
    await expect(list.nth(0)).toHaveText('Haal 1: ongeveer 15 kg, omhoog in 1,6 s (544 N, marge 9–22 kg)')
    await set(page, 'Vermogen per roeier', 200)
    await expect(list.nth(0)).toContainText('Haal 1: je eigen gewicht is genoeg')
    await set(page, 'Vermogen per roeier', 900)
    await expect(page.getByTestId('start-power')).toHaveText(/^900 W \(1\d{3} N\)$/)
    await set(page, 'Vermogen per roeier', 350)
    await page.getByRole('combobox', { name: 'Kracht per haal' }).selectOption('build')
    await expect(page.getByTestId('you-table').locator('tbody tr').first().locator('td').nth(4)).toHaveText('435')
    await page.getByRole('combobox', { name: 'Kracht per haal' }).selectOption('custom')
    await set(page, 'Kracht haal 1', 130)
    await expect(page.getByTestId('you-table').locator('tbody tr').first().locator('td').nth(4)).toHaveText('707')
    await expect(list.nth(0)).toContainText('707 N')
    await set(page, 'Gewicht per roeier', 100)
    await expect(page.getByTestId('squat-table').locator('caption')).toContainText('100 kg')
    await page.getByRole('button', { name: 'Beste start' }).click()
    await expect(page.getByRole('combobox', { name: 'Kracht per haal' })).toHaveValue('equal')
  })

  test('light or heavy rower: table and conclusions follow the settings', async ({ page }) => {
    const rows = page.getByTestId('weight-table').locator('tbody tr')
    const lines = page.getByTestId('weight-conclusions').locator('li')
    await expect(rows).toHaveCount(5)
    await expect(page.getByRole('button', { name: 'Daartussenin' })).toHaveAttribute('aria-pressed', 'true')
    await expect(rows.nth(2).locator('td').first()).toHaveText('80 kg')
    await expect(rows.nth(2).locator('td').nth(1)).toHaveText('350 W')
    await page.getByRole('button', { name: 'Evenveel watt', exact: true }).click()
    await expect(rows.nth(4).locator('td').nth(1)).toHaveText('350 W')
    await expect(lines.last()).toHaveText('De lichtste roeier is hier overal de snelste.')
    await page.getByRole('button', { name: 'Evenveel watt per kilo' }).click()
    await expect(rows.nth(4).locator('td').nth(1)).toHaveText('438 W')
    await expect(lines.nth(1)).toContainText('Over 100 meter is de roeier van 100 kg het snelst')
    await set(page, 'Vermogen per roeier', 400)
    await expect(rows.nth(2).locator('td').nth(1)).toHaveText('400 W')
    // the weight of the control bar does not change this table
    const before = await rows.allInnerTexts()
    await set(page, 'Gewicht per roeier', 100)
    await page.waitForTimeout(400)
    expect(await rows.allInnerTexts()).toEqual(before)
  })

  test('first 20 seconds: explanation, start plan and sources', async ({ page }) => {
    const plan = page.getByTestId('plan')
    const slider = page.getByRole('slider', { name: 'Hard starten' })
    await expect(slider).toHaveValue('13')
    await expect(plan.locator('.advice')).toHaveText('13 s: dat zijn 8 halen (12,3 s).')
    await expect(plan).toContainText('Zak daarna in 5 halen naar racevermogen: na 19,8 s zit je op 315 W.')
    await expect(page.getByTestId('plan-store')).toContainText('2,1 kJ. Dat is ongeveer gelijk aan de geschatte snelle voorraad van 2,6 kJ (marge 1,8 tot 4,0 kJ) voor 80 kg.')
    await expect(page.getByTestId('plan-store')).not.toContainText('lactaat maakt')
    await expect(page.getByTestId('plan-table').locator('tbody tr')).toHaveCount(14)
    await set(page, 'Hard starten', 5)
    await expect(page.getByTestId('plan-store')).toContainText('ruim binnen')
    await set(page, 'Hard starten', 20)
    await set(page, 'Terugschakelen in', 8)
    await set(page, 'Startvermogen ten opzichte van racevermogen', 1.7)
    await expect(page.getByTestId('plan-store')).toContainText('meer dan de geschatte snelle voorraad')
    await expect(page.getByTestId('plan-store')).toContainText('Het extra komt dan vooral uit het proces dat lactaat maakt.')
    await set(page, 'Terugschakelen in', 5)
    await set(page, 'Startvermogen ten opzichte van racevermogen', 1.6)
    await expect(page.getByTestId('plan-hint')).toContainText('13,8 s')
    await page.getByRole('button', { name: 'Neem dit over' }).click()
    await expect(slider).toHaveValue('14')
    await expect(plan.locator('.advice')).toContainText('14 s: dat zijn 9 halen')
    await set(page, 'Racevermogen per roeier', 250)
    await expect(plan).toContainText(/zit je op 25\d W/)
    const headings = await page.locator('main h2').allInnerTexts()
    const at = (text: string) => headings.findIndex((h) => h.startsWith(text))
    expect(at('Wat de start laat zien')).toBeLessThan(at('De eerste 20 seconden'))
    expect(at('De eerste 20 seconden')).toBeLessThan(at('Zo voelt het in je benen'))
    await expect(page.locator('#bronnen ol li')).toHaveCount(13)
  })

  test('energy colours: legend, percentages as text, race power of the start plan', async ({ page }) => {
    const chart = page.getByTestId('energy-chart')
    await expect(chart.locator('.legend li')).toHaveText(['met zuurstof', 'snelle voorraad', 'zonder zuurstof, met lactaat'])
    await expect(chart).toContainText('Schatting: berekend en niet gemeten, met het racevermogen van 315 W uit het startplan.')
    await chart.locator('summary').click()
    const rows = chart.locator('tbody tr')
    await expect(rows).toHaveCount(12)
    const first = await rows.first().innerText()
    await set(page, 'Racevermogen per roeier', 450)
    await expect(chart).toContainText('racevermogen van 450 W')
    await expect.poll(() => rows.nth(9).innerText()).not.toBe(first)
    await page.getByTestId('energy-plan').locator('summary').click()
    await expect(page.getByTestId('energy-plan').locator('tbody tr')).toHaveCount(await page.getByTestId('plan-table').locator('tbody tr').count())
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
  })

  test('keyboard: sliders, boat and shape buttons', async ({ page }) => {
    const watts = page.getByRole('slider', { name: 'Vermogen per roeier', exact: true })
    await watts.focus()
    await page.keyboard.press('ArrowRight')
    await expect(watts).toHaveValue('360')
    await expect(watts).toHaveAttribute('aria-valuetext', /^360 W \(\d+ N\)$/)
    const eight = page.getByRole('button', { name: 'Acht (8+)' })
    await eight.focus()
    await page.keyboard.press('Enter')
    await expect(eight).toHaveAttribute('aria-pressed', 'true')
    const steady = page.getByRole('button', { name: 'Op snelheid', exact: true })
    await steady.focus()
    await page.keyboard.press('Space')
    await expect(steady).toHaveAttribute('aria-pressed', 'true')
    await expect(page.getByTestId('start-slip')).toHaveText('Slipverlies: goede haal 18,6%, minste slip 17,7%.')
    await page.getByRole('button', { name: 'Haal 1', exact: true }).click()
    await expect(page.getByTestId('start-slip')).toHaveText('Slipverlies: goede haal 55,5%, minste slip 53,3%.')
    await expect(page.getByRole('img', { name: /Kracht tegen riemhoek, Haal 1\. goede haal: piek \d+ newton/ })).toBeVisible()
    await page.getByRole('combobox', { name: 'Krachtcurve' }).selectOption('piek')
    await expect(page.getByTestId('start-slip')).toContainText('te piekerig')
  })

  test('canvases are drawn, text fits and nothing scrolls sideways', async ({ page }, info) => {
    await page.evaluate(() => {
      const w = window as any
      w.outside = []
      w.drawn = 0
      const fill = CanvasRenderingContext2D.prototype.fillText
      CanvasRenderingContext2D.prototype.fillText = function (this: CanvasRenderingContext2D, s: string, x: number, y: number) {
        const width = this.measureText(s).width
        const left = this.textAlign === 'right' ? x - width : this.textAlign === 'center' ? x - width / 2 : x
        w.drawn++
        if (left < -0.5 || left + width > this.canvas.clientWidth + 0.5) w.outside.push(s)
        return fill.call(this, s, x, y)
      }
    })
    const widths = info.project.name === 'mobile' ? [320, 355, 390, 430] : [1100, 1440]
    for (const [i, width] of widths.entries()) {
      await page.setViewportSize({ width, height: 900 })
      await page.getByRole('combobox', { name: 'Krachtcurve' }).selectOption(i % 2 ? 'piek' : 'laat')
      await set(page, 'Vermogen per roeier', 200)
      await set(page, 'Vermogen per roeier', 600)
      await page.getByRole('combobox', { name: 'Startlengtes' }).selectOption('custom')
      await page.getByRole('combobox', { name: 'Kracht per haal' }).selectOption('custom')
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), `page at ${width}`).toBe(true)
      for (const table of await page.locator('.table-wrap').all()) expect(await table.evaluate((e) => e.scrollWidth <= e.clientWidth + 1), `table fits at ${width}`).toBe(true)
      await page.getByRole('combobox', { name: 'Startlengtes' }).selectOption('build')
    }
    expect(await page.evaluate(() => (window as any).drawn)).toBeGreaterThan(100)
    expect(await page.evaluate(() => [...new Set((window as any).outside)])).toEqual([])
  })

  test('links between the two pages', async ({ page }) => {
    await page.getByRole('main').getByRole('link', { name: 'de haal per boottype.' }).click()
    await expect(page.locator('h1')).toHaveText('De haal per boottype')
    await page.getByRole('main').getByRole('link', { name: 'Bekijk de start per boottype.' }).click()
    await expect(page.locator('h1')).toHaveText('De start per boottype')
  })
})

test('screenshots of the start page', async ({ page }, info) => {
  test.skip(!shotDir || info.project.name !== 'desktop', 'only with SHOT_DIR')
  for (const width of [355, 1100]) {
    await page.setViewportSize({ width, height: 900 })
    for (const [path, name] of [['/roeihaal/start/', 'start'], ['/roeihaal/', 'haal']] as const) {
      await page.goto(path, { waitUntil: 'networkidle' })
      await page.evaluate(() => document.fonts.ready)
      await page.waitForTimeout(500)
      await page.screenshot({ path: `${shotDir}/${name}-${width}.png`, fullPage: true })
    }
  }
})
