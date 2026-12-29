// Optional browser check for Node 24. Point NT_CHROMIUM at Chromium's
// chrome-headless-shell executable, then run node checks/guest.mjs.
// The browser talks to a simulated peripheral via the DevTools BluetoothEmulation
// domain. CDP has no notify operation, so the test delivers host notifications
// to the subscribed characteristic as local events. No adapter or browser profile
// from the user's live session is used.
import { strict as assert } from 'node:assert'
import { spawn } from 'node:child_process'
import { createServer } from 'node:http'
import { readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { setTimeout as delay } from 'node:timers/promises'
import { languages } from '../../web/assets/locales.js'
import { checkPhrases } from './phrases.mjs'
import { checkVoice } from './voice.mjs'

// Chromium supplies the chooser, device, service, characteristic, subscription,
// writes and WebCrypto. The only shim delivers Java's notification values.
function installNotifications() {
    const proto = BluetoothRemoteGATTCharacteristic.prototype
    const original = proto.startNotifications
    let pipe
    proto.startNotifications = function() { pipe = this; return original.call(this) }
    globalThis.deliver = parts => {
        for (const b of parts) {
            const bytes = Uint8Array.from(atob(b), c => c.charCodeAt(0))
            Object.defineProperty(pipe, 'value', {configurable:true, value:new DataView(bytes.buffer)})
            pipe.dispatchEvent(new Event('characteristicvaluechanged'))
            delete pipe.value
        }
    }
}

export async function runBrowser(root, output, execute) {
    const sources = new Map()
    const types = { html:'text/html', js:'text/javascript', css:'text/css', svg:'image/svg+xml', png:'image/png',
        wasm:'application/wasm', bin:'application/octet-stream' }
    for (const file of ['index.html','style.css','app.js','ble.js','assets/locales.js','assets/phrases.js','assets/phrase-ui.js',
            'dictation.js','voice/worker.js','voice/runtime.js','voice/whisper-v1.wasm','voice/ggml-tiny-q5_1.bin',
            'assets/nearby.svg','assets/mark.svg','assets/powered_by_google_translate.png']) {
        const route = '/NearTalk/' + (file === 'index.html' ? '' : file)
        sources.set(route, [types[file.split('.').pop()], readFileSync(join(root, 'web', file))])
    }
    let leaked = false, allowPack = false, corrupt = true
    const packRequests = []
    const http = createServer((req, res) => {
        const path = req.url.replace(/\?v=042$/, '')
        const publicWorker = path === '/NearTalk/voice/runtime.js' &&
            req.headers.referer === 'http://' + req.headers.host + '/NearTalk/voice/worker.js'
        if (/[?#]|NT[23]:/.test(path) || req.method !== 'GET' || (req.headers.referer && !publicWorker)) leaked = true
        const source = sources.get(path)
        if (!source) { res.writeHead(404); res.end(); return }
        if (/\.(wasm|bin)$/.test(path)) {
            packRequests.push(path)
            if (!allowPack || req.headers.cookie || req.headers.referer) {
                leaked = true
                res.writeHead(403); res.end(); return
            }
            if (corrupt) {
                corrupt = false
                res.writeHead(200, { 'Content-Type':source[0] })
                res.end(Buffer.alloc(source[1].length))
                return
            }
        }
        res.writeHead(200, { 'Content-Type': source[0] })
        res.end(source[1])
    })
    await new Promise(r => http.listen(0, '127.0.0.1', r))
    const browser = spawn(process.env.NT_CHROMIUM, [
        '--headless', '--remote-debugging-pipe', '--no-first-run', '--disable-background-networking',
        '--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream',
        ...(process.env.NT_GUEST_WAV ? ['--use-file-for-fake-audio-capture=' + process.env.NT_GUEST_WAV] : []),
        '--disable-extensions', '--user-data-dir=' + join(output, 'browser'), 'about:blank'
    ], { windowsHide: true, stdio: ['ignore','ignore','ignore','pipe','pipe'] })
    const exited = new Promise(r => { browser.once('exit', r); browser.once('error', r) })
    let failed, sessionId, serial = 0, selected = false, writes = 0, subscribed = false
    let requests = 0, prompts = 0
    const pending = new Map()
    const host = []
    const address = 'FA:A0:FA:12:00:11'
    const [line] = await execute('start NT3 2 zh-Hans')
    const code = line.slice(5)
    const uuid = code.slice(4, 40)
    function send(method, params = {}, target = sessionId) {
        return new Promise((resolve, reject) => {
            const id = ++serial
            const timer = setTimeout(() => reject(Error('CDP timed out at ' + method)), 12000)
            pending.set(id, reply => {
                clearTimeout(timer)
                if (reply.error) reject(Error('CDP ' + method + ' ' + reply.error.code))
                else resolve(reply.result)
            })
            const request = {id, method, params}
            if (target) request.sessionId = target
            browser.stdio[3].write(JSON.stringify(request) + '\0')
        })
    }
    const bt = (name, params) => send('BluetoothEmulation.' + name, params, null)
    async function evaluate(expression) {
        const result = await send('Runtime.evaluate', {
            expression, awaitPromise: true, returnByValue: true
        })
        if (result.exceptionDetails) throw Error('Browser exception in integration test')
        return result.result.value
    }
    async function tap(selector) {
        const target = "document.querySelector(" + JSON.stringify(selector) + ")"
        const {x, y} = await evaluate("(() => { const rect=" + target +
            ".getBoundingClientRect();return {x:rect.left + rect.width/2, y:rect.top + rect.height/2} })()")
        assert(x > 0 && x < 390 && y > 0 && y < 844)
        await send('Input.dispatchTouchEvent', { type:'touchStart', touchPoints:[{x, y}] })
        await send('Input.dispatchTouchEvent', { type:'touchEnd', touchPoints:[] })
    }
    async function expect(expression, attempts = 180) {
        for (let i = 0; i < attempts; i++) {
            if (failed) throw failed
            if (await evaluate(expression)) return
            await delay(25)
        }
        throw Error('Browser condition timed out: ' + expression)
    }
    async function deliver(lines) {
        const parts = []
        for (const l of lines) {
            if (l.startsWith('part ')) parts.push(l.slice(5))
            else host.push(l)
        }
        if (parts.length) await evaluate('deliver(' + JSON.stringify(parts) + ')')
    }
    async function dispatch({id, result, error, method, params}) {
        if (id) {
            const receive = pending.get(id)
            pending.delete(id)
            if (receive) receive({result, error})
        } else if (method === 'Network.requestWillBeSent') {
            requests++
        } else if (method === 'DeviceAccess.deviceRequestPrompted' && !selected) {
            prompts++
            if (params.devices.length) {
                assert.equal(params.devices.length, 1)
                selected = true
                const {serviceId} = await bt('addService', {address, serviceUuid: uuid})
                const {characteristicId} = await bt('addCharacteristic', {serviceId,
                    characteristicUuid:'c559c978-1a29-438d-a829-30b6304b7801', properties:{write:true, notify:true}})
                await bt('addDescriptor', {characteristicId, descriptorUuid:'00002902-0000-1000-8000-00805f9b34fb'})
                await send('DeviceAccess.selectPrompt', {id: params.id, deviceId: params.devices[0].id})
            }
        } else if (method === 'BluetoothEmulation.gattOperationReceived') {
            await bt('simulateGATTOperationResponse', {address, type: params.type, code: 0})
        } else if (method === 'BluetoothEmulation.descriptorOperationReceived') {
            const {descriptorId, type} = params
            await bt('simulateDescriptorOperationResponse', {descriptorId, type, code: 0})
        } else if (method === 'BluetoothEmulation.characteristicOperationReceived') {
            const {characteristicId, type, writeType, data} = params
            if (type === 'subscribe-to-notifications') subscribed = true
            let lines = []
            if (type === 'write') {
                assert(subscribed)
                assert.equal(writeType, 'write-with-response')
                assert(Buffer.from(data, 'base64').length <= 20)
                writes++
                lines = await execute('in ' + data)
            }
            await bt('simulateCharacteristicOperationResponse', {characteristicId, type, code: 0})
            await deliver(lines)
        }
    }
    let buffer = ''
    browser.stdio[3].on('error', e => { failed = e })
    browser.stdio[4].setEncoding('utf8').on('data', chunk => {
        const records = (buffer + chunk).split('\0')
        buffer = records.pop()
        for (const part of records) if (part)
            dispatch(JSON.parse(part)).catch(e => { failed = e })
    })
    try {
        const {targetId} = await send('Target.createTarget', {url:'about:blank'})
        sessionId = (await send('Target.attachToTarget', {targetId, flatten:true})).sessionId
        await send('DeviceAccess.enable')
        await send('Network.enable')
        await send('Emulation.setTouchEmulationEnabled', {enabled:true})
        await send('Emulation.setDeviceMetricsOverride', {width:390, height:844, deviceScaleFactor:2, mobile:true})
        await send('Page.navigate', {url:'http://127.0.0.1:' + http.address().port + '/NearTalk/#' + code})
        await expect("document.querySelector('#chat-language')?.options.length === 60 && !document.querySelector('#connect-panel').hidden")
        assert(await evaluate("!location.hash && !location.search"))
        assert(!leaked, 'A URL disclosed the invitation')
        await evaluate('(' + installNotifications + ')()')
        await expect("document.readyState === 'complete' && !document.querySelector('#travel-open').hidden")
        await send('Network.emulateNetworkConditions', {
            offline:true, latency:0, downloadThroughput:0, uploadThroughput:0
        })
        assert(await evaluate("navigator.onLine === false"))
        const before = requests
        await checkPhrases({ root, code, evaluate, expect, tap, send })
        assert.equal(requests, before, 'Offline phrasebook attempted a request')
        assert.equal(prompts + writes, 0, 'Phrasebook attempted to pair or transmit a message')
        assert.deepEqual(host, [])
        await bt('enable', {state:'powered-on', leSupported:true})
        // A device with no service UUID must not match. The desired peripheral
        // advertises only the per-session service, with no identifying name.
        await bt('simulatePreconnectedPeripheral', {
            address:'FA:A0:FA:12:00:22', name:'Other', manufacturerData:[], knownServiceUuids:[]
        })
        for (const id of ['#ui-language', '#chat-language']) {
            await evaluate("document.querySelector('" + id + "').value='en';" +
                "document.querySelector('" + id + "').dispatchEvent(new Event('change'))")
        }
        await tap('#connect')
        await expect("!document.querySelector('#cancel').hidden && !document.querySelector('#travel-open').getClientRects().length")
        for (let i = 0; i < 20 && !selected; i++) {
            await delay(75)
            if (selected) break
            await bt('simulateAdvertisement', {entry: {
                deviceAddress: address, rssi: -48, scanRecord: {uuids: [uuid], manufacturerData:[], appearance:0, txPower:0}
            }})
        }
        await expect("!document.querySelector('#room').hidden")
        assert(await evaluate("!document.querySelector('#travel-open').getClientRects().length && !document.querySelector('#travel').open"))
        assert.deepEqual(host, ['ready en LOCAL'])
        await expect("!document.querySelector('#voice-button').hidden && document.querySelector('#send').hidden")
        assert(await evaluate("document.querySelector('#my-language').textContent === 'English' && !document.querySelector('#no-pack').getClientRects().length"))
        await tap('#info')
        await expect("document.querySelector('#about').open && document.querySelector('#opus-credit').getClientRects().length")
        assert(await evaluate("document.querySelector('#opus-credit').textContent.includes('OPUS-MT') && document.querySelector('#google-credit').hidden"))
        await tap('#close-info')
        await expect("!document.querySelector('#about').open")
        const inputWidth = "document.querySelector('#message').getBoundingClientRect().width"
        const width = await evaluate(inputWidth)
        await evaluate("document.querySelector('#message').value='Hello 👋';" +
            "document.querySelector('#message').dispatchEvent(new Event('input'))")
        await expect("document.querySelector('#voice-button').hidden && !document.querySelector('#send').hidden && !document.querySelector('#send').disabled")
        assert.equal(await evaluate(inputWidth), width, 'Switching from the mic to Send must not move the input')
        await tap('#send')
        await expect("document.querySelector('#messages .delivery')?.textContent === " + JSON.stringify(languages.en.delivered))
        assert.equal(host[1], 'text 1 ' + Buffer.from('Hello 👋').toString('base64'))
        await deliver(await execute('text ' + Buffer.from('你好').toString('base64')))
        await deliver(await execute('translation 1 opus ' + Buffer.from('Hello').toString('base64')))
        await expect("document.querySelector('#messages .translated')?.textContent === 'Hello'")
        assert(await evaluate("!document.querySelector('#messages').textContent.includes('OPUS-MT') && document.querySelector('#conversation-note').hidden"))
        if (process.env.NT_GUEST_PREVIEW) {
            assert(await evaluate("!location.hash && !location.search && !document.body.innerText.includes('NT3:')"))
            const image = await send('Page.captureScreenshot', {format:'png'})
            writeFileSync(process.env.NT_GUEST_PREVIEW, Buffer.from(image.data,'base64'))
        }
        await deliver(await execute('text ' + Buffer.from('<b>明天见</b>').toString('base64')))
        await deliver(await execute('translation 2 standard ' + Buffer.from('See you tomorrow').toString('base64')))
        await expect("!!document.querySelector('#messages .badge img')")
        assert(await evaluate("!document.querySelector('#google-credit').hidden"))
        assert(await evaluate("!document.querySelector('#messages b') && document.querySelector('#messages').textContent.includes('<b>明天见</b>')"))
        await deliver(await execute('text ' + Buffer.from('早上07:45在B12登机口见。').toString('base64')))
        await deliver(await execute('translation 3 standard ' + Buffer.from('Meet at the gate at 7:45.').toString('base64')))
        await expect("document.querySelector('#messages .note')?.textContent.includes('B12')")
        assert(await evaluate("!document.querySelector('#messages .note').textContent.includes('07:45')"))
        await checkVoice({tap, evaluate, expect, host, send, packRequests,
            allow: value => {allowPack = value}})
        await tap('#end')
        await expect("document.querySelector('#confirmation').open")
        await tap('#leave')
        await expect("document.querySelector('#room').hidden && !document.querySelector('#messages').childElementCount")
        for (let i = 0; i < 100 && !host.includes('left'); i++) await delay(20)
        assert(selected && subscribed && writes > 5)
        assert.deepEqual(host.slice(2), ['ack 1', 'ack 2', 'ack 3',
            ...(process.env.NT_GUEST_WAV ? ['text 2 ' + Buffer.from('A checked draft').toString('base64')] : []), 'left'])
        if (failed) throw failed
        assert(!leaked)
        console.log('PASS offline guest UI in Chromium, chooser, simulated GATT, OPUS/standard, exit, ' + writes + ' acknowledged writes')
    } finally {
        if (browser.exitCode === null) browser.kill()
        await exited
        http.closeAllConnections()
        http.close()
    }
}
