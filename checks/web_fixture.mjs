// Optionally serve this checkout's production files under the real guest origin.
// No API requests, WebSockets, user links or third-party origins are intercepted.
import { readdirSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { strict as assert } from 'node:assert'

export async function openGuest(page, inviteUrl, webBase) {
  const root = new URL(webBase.replace(/\/$/, '') + '/')
  const dist = process.env.NT_WEB_DIST
  let served = false
  if (dist) {
    const files = new Map([[root.pathname, resolve(dist, 'index.html')]])
    for (const file of readdirSync(join(dist, 'assets'), { withFileTypes: true })) {
      if (file.isFile()) files.set(root.pathname + 'assets/' + file.name, resolve(dist, 'assets', file.name))
    }
    await page.route(url => url.origin === root.origin && files.has(url.pathname), route => {
      const path = new URL(route.request().url()).pathname
      if (path === root.pathname) served = true
      return route.fulfill({ path: files.get(path) })
    })
  }
  try {
    await page.goto(inviteUrl, { waitUntil: 'domcontentloaded', timeout: 20000 })
  } catch (e) {
    throw new Error('Guest navigation failed: ' + e.message.split('\n')[0].replace(/https?:\S+/g, '[redacted]'))
  }
  if (dist) assert(served, 'Local guest build was not served')
  await page.waitForFunction(() => !location.hash && !!document.querySelector('.shell'))
}

export async function recordMotion(page) {
  const errors = []
  page.on('pageerror', e => errors.push(e.name))
  await page.addInitScript(() => {
    const samples = { long: [], transitions: [], start: Infinity }
    window.motionSamples = samples
    if (PerformanceObserver.supportedEntryTypes.includes('longtask')) {
      new PerformanceObserver(list => {
        for (const task of list.getEntries()) {
          if (task.startTime >= samples.start && task.duration > 50) samples.long.push(Math.round(task.duration))
        }
      }).observe({ type: 'longtask' })
    }
    document.addEventListener('transitionstart', e => {
      // SVGElement.className is an SVGAnimatedString, unlike HTMLElement.className.
      if (e.propertyName === 'transform') samples.transitions.push(e.target.getAttribute('class') ?? '')
    }, true)
  })
  return errors
}

// Scale computed text only, so layout dimensions stay at the requested CSS pixels.
// This is a browser stress test, not a system accessibility setting.
export async function checkSmallLayout(page, label) {
  const issues = await page.evaluate(() => {
    const nodes = [...document.querySelectorAll('main *, .modal-sheet *')]
    const sizes = nodes.map(el => parseFloat(getComputedStyle(el).fontSize))
    const inline = nodes.map(el => el.style.fontSize)
    nodes.forEach((el, i) => { el.style.fontSize = sizes[i] * 1.3 + 'px' })
    const issues = []
    for (const el of document.querySelectorAll('main, .topbar, .landing-body, .field-row, .chat-header, .chat-toolbar, .chat-sub, .composer-form, button, .modal-sheet, .large-controls, .large-stage, .phrase-row')) {
      const rect = el.getBoundingClientRect()
      if (rect.width && (rect.left < -1 || rect.right > innerWidth + 1 || el.scrollWidth > el.clientWidth + 1)) {
        issues.push([el.className, Math.round(rect.left), Math.round(rect.right), el.scrollWidth - el.clientWidth])
      }
    }
    const input = document.querySelector('.composer-form')
    if (input && input.getBoundingClientRect().bottom > innerHeight + 1) issues.push('composer below viewport')
    nodes.forEach((el, i) => { el.style.fontSize = inline[i] })
    return issues
  })
  assert.deepEqual(issues, [], label)
}

export async function checkReducedMotion(page) {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  const start = await page.evaluate(() => window.motionSamples.transitions.length)
  const travel = page.getByTestId('travel-open')
  await travel.hover()
  await page.mouse.down()
  assert.equal(await travel.evaluate(el => getComputedStyle(el).transform), 'none')
  await page.mouse.up()
  await page.locator('.phrase-row').first().click()
  await page.locator('.rotate-btn').click()
  assert(await page.locator('.large-stage').evaluate(el => getComputedStyle(el).transform.startsWith('matrix(-1')))
  await page.locator('.large-sheet .btn-icon').click()
  await page.locator('.modal-backdrop').waitFor({ state: 'detached' })
  assert.deepEqual(await page.evaluate(n => window.motionSamples.transitions.slice(n), start), [])
  await page.emulateMedia({ reducedMotion: 'no-preference' })
}
