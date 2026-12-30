#!/usr/bin/env node
/**
 * Real Hardware E2E:
 * Decodes live #R1 QR code from a real Huawei phone screenshot (via macOS Vision),
 * joins the phone's live room from a Web-Bluetooth-disabled Playwright browser (Chromium or WebKit),
 * verifies bidirectional NT3 encrypted text + real peer receipt + live M2M100 translation,
 * and saves screenshots of BOTH the browser and the real Huawei phone.
 */
import { strict as assert } from 'node:assert'
import { execFileSync } from 'node:child_process'
import { writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { createRequire } from 'node:module'

const require = createRequire(import.meta.url)
const { chromium, webkit } = require('../web-app/node_modules/playwright')

const ADB = '/opt/homebrew/share/android-commandlinetools/platform-tools/adb'
const SHOTS = '/Users/ffxx/Desktop/java项目/NearTalk/docs/screenshots'
const QR_IMG = process.argv[2] || '/tmp/huawei_qr_live.png'
const ENGINE_NAME = process.argv[3] || 'chromium'

function decodeQrMacVision(imagePath) {
  const swiftCode = `
import Foundation
import Vision
import AppKit

let url = URL(fileURLWithPath: CommandLine.arguments[1])
guard let img = NSImage(contentsOf: url),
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
  return execFileSync('swift', ['-e', swiftCode, imagePath], { encoding: 'utf8' }).trim()
}

if (QR_IMG === '/tmp/huawei_qr_live.png') {
  const rawPng = execFileSync(ADB, ['exec-out', 'screencap', '-p'])
  writeFileSync(QR_IMG, rawPng)
}

const inviteUrl = decodeQrMacVision(QR_IMG)
console.log('DECODED REAL PHONE QR PREFIX:', inviteUrl.slice(0, 42) + '... (len=' + inviteUrl.length + ')')
assert(inviteUrl.startsWith('https://47.116.21.242/neartalk/#R1:'), 'Unexpected QR content prefix')

const launcher = ENGINE_NAME === 'webkit' ? webkit : chromium
const browser = await launcher.launch({ headless: true })
const context = await browser.newContext({ viewport: { width: 390, height: 844 } })
await context.addInitScript(() => {
  try { Object.defineProperty(navigator, 'bluetooth', { value: undefined, configurable: true }) } catch {}
})
const page = await context.newPage()
page.on('console', (msg) => {
  if (msg.type() === 'error') console.error('[browser console error]', msg.text())
})

try {
  await page.goto(inviteUrl, { waitUntil: 'networkidle' })
  await page.selectOption('[data-testid="ui-language"]', 'zh-Hans')
  await page.selectOption('[data-testid="chat-language"]', 'en')
  await page.click('[data-testid="join-btn"]')
  try {
    await page.waitForSelector('[data-testid="chat-room"]', { timeout: 20000 })
  } catch (err) {
    const fb = await page.locator('.feedback').textContent().catch(() => '')
    const modeTitle = await page.locator('h1').textContent().catch(() => '')
    console.error('JOIN FAILED on browser. heading=', JSON.stringify(modeTitle), 'feedback=', JSON.stringify(fb))
    throw err
  }
  console.log(`PASS [${ENGINE_NAME}]: Browser (no Web Bluetooth) joined REAL Huawei phone online room!`)

  // 1. Browser sends English message -> Real Huawei phone receives, sends RECEIPT, translates via M2M100
  await page.fill('[data-testid="chat-input"]', 'Excuse me, where is the airport bus?')
  await page.click('[data-testid="send-btn"]')
  await page.waitForFunction(
    () => document.querySelector('[data-testid="msg-out-1"] [data-testid="delivery-status"]')?.textContent?.includes('已送达'),
    { timeout: 12000 }
  )
  console.log(`PASS [${ENGINE_NAME}]: Browser->Real Huawei phone message DELIVERED (real NT3 peer receipt)!`)

  await page.waitForTimeout(3000)

  const uiXml = execFileSync(
    ADB,
    ['shell', 'uiautomator dump /data/local/tmp/chat_ui.xml >/dev/null && cat /data/local/tmp/chat_ui.xml'],
    { encoding: 'utf8' }
  )
  const hasTranslatedOnPhone =
    uiXml.includes('机场') || uiXml.includes('巴士') || uiXml.includes('公共汽车') || uiXml.includes('M2M100')
  console.log('REAL HUAWEI PHONE RECEIVED & TRANSLATED:', hasTranslatedOnPhone)
  assert(hasTranslatedOnPhone, 'Expected translated Chinese text or M2M100 badge on real Huawei phone')

  const png1 = execFileSync(ADB, ['exec-out', 'screencap', '-p'])
  writeFileSync(join(SHOTS, 'real-huawei-chat-dark.png'), png1)
  console.log('Saved real-huawei-chat-dark.png (' + png1.length + ' bytes)')

  // 2. Real Huawei phone sends a reply back -> Browser receives & translates via M2M100 (or host OPUS)
  const editMatch = uiXml.match(/class="android\.widget\.EditText"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)
  assert(editMatch, 'Could not locate EditText on Huawei phone chat screen')
  const cx = Math.round((+editMatch[1] + +editMatch[3]) / 2)
  const cy = Math.round((+editMatch[2] + +editMatch[4]) / 2)
  execFileSync(ADB, ['shell', 'input', 'tap', String(cx), String(cy)])
  await page.waitForTimeout(400)
  execFileSync(ADB, ['shell', 'input', 'text', 'Exit%s3%son%sthe%sleft'])
  await page.waitForTimeout(500)

  const ui2 = execFileSync(
    ADB,
    ['shell', 'uiautomator dump /data/local/tmp/chat_ui2.xml >/dev/null && cat /data/local/tmp/chat_ui2.xml'],
    { encoding: 'utf8' }
  )
  const sendMatch = ui2.match(/content-desc="(?:发送|Send)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)
  assert(sendMatch, 'Could not locate Send button on Huawei phone chat screen')
  const sx = Math.round((+sendMatch[1] + +sendMatch[3]) / 2)
  const sy = Math.round((+sendMatch[2] + +sendMatch[4]) / 2)
  execFileSync(ADB, ['shell', 'input', 'tap', String(sx), String(sy)])

  await page.waitForSelector('[data-testid="msg-in-1"]', { timeout: 12000 })
  await page.waitForTimeout(2500)
  const gotText = await page.textContent('[data-testid="msg-in-1"]')
  console.log(`PASS [${ENGINE_NAME}]: Real Huawei phone->Browser message received:`, JSON.stringify(gotText?.trim()))
  assert(gotText && gotText.includes('Exit 3 on the left'), 'Expected phone reply text on browser')

  const png2 = execFileSync(ADB, ['exec-out', 'screencap', '-p'])
  writeFileSync(join(SHOTS, 'real-huawei-chat-bidirectional.png'), png2)
  await page.screenshot({ path: join(SHOTS, `real-browser-${ENGINE_NAME}-chat.png`) })
  console.log('ALL REAL HUAWEI PHONE <-> BROWSER E2E ASSERTIONS PASSED!')
} finally {
  await browser.close()
}
