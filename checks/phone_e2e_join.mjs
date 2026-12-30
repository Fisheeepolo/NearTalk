#!/usr/bin/env node
/**
 * Android E2E (set ANDROID_SERIAL to target a specific device):
 * Decodes live #R1 QR code from a test device screenshot (via macOS Vision),
 * joins the phone's live room from a Web-Bluetooth-disabled Playwright browser (Chromium or WebKit),
 * verifies bidirectional NT3 encrypted text + real peer receipt + live M2M100 translation,
 * and saves screenshots of BOTH the browser and the test device.
 */
import { strict as assert } from 'node:assert'
import { execFileSync } from 'node:child_process'
import { mkdirSync, writeFileSync } from 'node:fs'
import { openGuest } from './web_fixture.mjs'
import { join } from 'node:path'
import { createRequire } from 'node:module'

const require = createRequire(import.meta.url)
const { chromium, webkit } = require('../web-app/node_modules/playwright')

const ADB = process.env.ADB || 'adb'
const device = execFileSync(ADB, ['shell', 'getprop', 'ro.kernel.qemu'], {encoding: 'utf8'}).trim() === '1'
  ? 'emulator' : 'phone'
console.log('Testing Android ' + device)
const SHOTS = process.env.NT_SCREENSHOT_DIR || 'output/playwright/phone'
mkdirSync(SHOTS, {recursive:true})
const QR_IMG = process.argv[2] || '-'
const ENGINE_NAME = process.argv[3] || 'chromium'

function decodeQrMacVision(imagePath) {
  const swiftCode = `
import Foundation
import Vision
import AppKit

let data = CommandLine.arguments[1] == "-" ? FileHandle.standardInput.readDataToEndOfFile()
    : try Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[1]))
guard let img = NSImage(data: data),
      let cg = img.cgImage(forProposedRect: nil, context: nil, hints: nil) else {
    fputs("Failed to load image\\n", stderr); exit(1)
}
let req = VNDetectBarcodesRequest()
req.symbologies = [.qr]
let handler = VNImageRequestHandler(cgImage: cg, options: [:])
try handler.perform([req])
for obs in req.results ?? [] {
    if let s = obs.payloadStringValue {
        print(s)
        exit(0)
    }
}
fputs("No QR code found\\n", stderr)
exit(2)
`
  const input = imagePath === '-' ? capture() : undefined
  return execFileSync('swift', ['-e', swiftCode, imagePath], { input, encoding: 'utf8' }).trim()
}

function phone(...args) {
  const focus = execFileSync(ADB, ['shell', 'dumpsys window | grep mCurrentFocus'], {encoding: 'utf8'})
  assert(focus.includes('app.neartalk.offline.debug/'), 'NearTalk must be in the foreground')
  return execFileSync(ADB, args, { maxBuffer: 12 * 1024 * 1024 })
}
const capture = () => phone('exec-out', 'screencap', '-p')
const ui = () => phone('exec-out', 'uiautomator', 'dump', '/dev/tty').toString()
if (QR_IMG === '-') {
  // UI Automator clips the bounds of a partially scrolled-off square to the viewport.
  const qr = ui().match(/resource-id="[^"]+:id\/invite_qr_image"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)
  assert(qr, 'Live invitation image missing on the first screen')
  const width = +qr[3] - qr[1]
  const height = +qr[4] - qr[2]
  assert(width > 0 && height > 0 && Math.abs(width - height) <= 1, 'Live invitation image clipped')
  console.log(`PASS: full QR image visible (${width}x${height})`)
}
const inviteUrl = decodeQrMacVision(QR_IMG)
const webBase = process.env.NT_WEB_BASE || 'https://47.116.21.242/neartalk'
assert(inviteUrl.startsWith(webBase + '/#R1:'), 'Unexpected QR content prefix')
assert(['webkit', 'chromium'].includes(ENGINE_NAME))

const launcher = ENGINE_NAME === 'webkit' ? webkit : chromium
const browser = await launcher.launch({ headless: true })
const context = await browser.newContext({ viewport: { width: 390, height: 844 } })
await context.addInitScript(() => {
  try { Object.defineProperty(navigator, 'bluetooth', { value: undefined, configurable: true }) } catch {}
})
const page = await context.newPage()
const errors = []
page.on('pageerror', e => errors.push(e.name))

try {
  await openGuest(page, inviteUrl, webBase)
  await page.selectOption('[data-testid="ui-language"]', 'zh-Hans')
  await page.selectOption('[data-testid="chat-language"]', 'en')
  await page.click('[data-testid="join-btn"]')
  try {
    await page.waitForSelector('[data-testid="chat-room"]', { timeout: 20000 })
  } catch (err) {
    const fb = await page.getByTestId('feedback').textContent().catch(() => '')
    const modeTitle = await page.locator('h1').textContent().catch(() => '')
    console.error('JOIN FAILED on browser. heading=', JSON.stringify(modeTitle), 'feedback=', JSON.stringify(fb))
    throw err
  }
  console.log(`PASS [${ENGINE_NAME}]: Browser (no Web Bluetooth) joined Android online room!`)

  // 1. Browser sends English message -> Android receives, sends RECEIPT, translates via M2M100
  await page.fill('[data-testid="chat-input"]', 'Excuse me, where is the airport bus?')
  await page.click('[data-testid="send-btn"]')
  await page.waitForFunction(
    () => document.querySelector('[data-testid="msg-out-1"] [data-testid="delivery-status"]')?.textContent?.includes('已送达'),
    undefined, { timeout: 12000 }
  )
  console.log(`PASS [${ENGINE_NAME}]: Browser->Android message DELIVERED (real NT3 peer receipt)!`)

  await page.waitForTimeout(3000)

  const uiXml = ui()
  assert(uiXml.includes('where is the airport bus?'), 'Phone missing original')
  assert(/机场|巴士|公共汽车/.test(uiXml), 'Phone missing translation')
  assert(uiXml.includes('M2M100'), 'Phone missing online source')
  writeFileSync(join(SHOTS, `${device}-received.png`), capture())
  console.log('PASS: original, Chinese translation and M2M100 source on phone')

  // 2. Android sends a reply back -> Browser receives & translates via M2M100 (or host OPUS)
  const editMatch = uiXml.match(/class="android\.widget\.EditText"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)
  assert(editMatch, 'Could not locate EditText on Android chat screen')
  const cx = Math.round((+editMatch[1] + +editMatch[3]) / 2)
  const cy = Math.round((+editMatch[2] + +editMatch[4]) / 2)
  phone('shell', 'input', 'tap', String(cx), String(cy))
  await page.waitForTimeout(400)
  phone('shell', 'input', 'text', 'Exit%s3%son%sthe%sleft')
  await page.waitForTimeout(500)

  const ui2 = ui()
  const secondEdit = ui2.match(/class="android\.widget\.EditText"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)
  assert(secondEdit && +editMatch[3] - editMatch[1] === +secondEdit[3] - secondEdit[1], 'Phone editor width shifted')
  writeFileSync(join(SHOTS, `${device}-composer.png`), capture())
  const sendMatch = ui2.match(/content-desc="(?:发送|Send)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)
  assert(sendMatch, 'Could not locate Send button on Android chat screen')
  const dpi = Number(phone('shell', 'wm', 'density').toString().match(/density: (\d+)/gi)?.at(-1)?.split(' ').at(-1))
  assert(dpi > 0, 'Phone display density unavailable')
  const sendWidth = (+sendMatch[3] - sendMatch[1]) * 160 / dpi
  assert(sendWidth >= 48, 'Send button is narrower than 48dp')
  console.log('PASS: stable editor width and ' + sendWidth.toFixed(1) + 'dp send button')
  const sx = Math.round((+sendMatch[1] + +sendMatch[3]) / 2)
  const sy = Math.round((+sendMatch[2] + +sendMatch[4]) / 2)
  phone('shell', 'input', 'tap', String(sx), String(sy))

  await page.waitForSelector('[data-testid="msg-in-1"]', { timeout: 12000 })
  await page.waitForTimeout(2500)
  const gotText = await page.textContent('[data-testid="msg-in-1"]')
  console.log(`PASS [${ENGINE_NAME}]: Android->Browser message received`)
  assert(gotText && gotText.includes('Exit 3 on the left'), 'Expected phone reply text on browser')

  assert(/text="(?:已送达|Delivered)"/.test(ui()), 'Android did not display guest receipt')
  await page.locator('[data-testid="msg-in-1"] [data-testid="trans-source"]').filter({hasText:'M2M100'}).waitFor({ timeout: 12000 })
  writeFileSync(join(SHOTS, `${device}-chat-bidirectional.png`), capture())
  await page.screenshot({ path: join(SHOTS, `real-browser-${ENGINE_NAME}-chat.png`) })
  await page.getByTestId('end-chat-btn').click()
  await page.getByTestId('confirm-leave-btn').click()
  await page.locator('.shell[data-view="finished"]').waitFor()
  await page.locator('.chat-shell').waitFor({state:'detached'})
  assert.deepEqual(errors, [])
  console.log('ALL ANDROID <-> BROWSER E2E ASSERTIONS PASSED!')
} finally {
  await browser.close()
}
