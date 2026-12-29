import { strict as assert } from 'node:assert'
import { setTimeout as delay } from 'node:timers/promises'
import { languages } from '../../web/assets/locales.js'

// Uses a fresh Chromium profile with a simulated microphone. NT_GUEST_WAV
// optionally supplies an English train-ticket request to the browser's real
// MediaRecorder. Without it, exercise the microphone but cancel before decoding.
export async function checkVoice({tap, evaluate, expect, host, send, packRequests, allow}) {
    const t = languages.en
    const mark = () => host.filter(item => item.startsWith('text ')).length
    const status = key => "document.querySelector('#voice-status').textContent === " + JSON.stringify(t[key])
    const recording = "document.querySelector('#voice-button').getAttribute('aria-pressed') === 'true'"
    const dialog = "document.querySelector('#voice-pack').open"
    const network = offline => send('Network.emulateNetworkConditions', {
        offline, latency:0, downloadThroughput:0, uploadThroughput:0
    })
    assert.equal(packRequests.length, 0)
    assert.equal(mark(), 1)
    await tap('#voice-button')
    await expect(dialog)
    assert(await evaluate("document.querySelector('#voice-intro').textContent.includes('34 MB')"))
    await tap('#voice-later')
    await expect('!' + dialog)
    assert.equal(packRequests.length, 0)
    await network(false)
    await tap('#voice-button')
    await expect(dialog)
    allow(true)
    await tap('#voice-get')
    await expect(status('voiceNetwork'), 500)
    assert.equal(packRequests.length, 1, 'Reject a same-size file with an incorrect hash')
    await tap('#voice-button')
    await expect(dialog)
    await tap('#voice-get')
    await expect(status('voiceReady'), 1200)
    allow(false)
    assert.deepEqual(packRequests, [
        '/NearTalk/voice/whisper-v1.wasm', '/NearTalk/voice/whisper-v1.wasm',
        '/NearTalk/voice/ggml-tiny-q5_1.bin'
    ])
    assert(!await evaluate(recording), 'Preparing a model must never start a microphone')
    await network(true)
    await evaluate(`(() => {
        const media = navigator.mediaDevices
        const real = media.getUserMedia.bind(media)
        window.qaTracks = []
        media.getUserMedia = async opts => {
            if (window.qaDeny) throw new DOMException('', 'NotAllowedError')
            const stream = await real(opts)
            window.qaTracks.push(...stream.getTracks())
            if (window.qaLate) await new Promise(r => window.qaResolve = r)
            return stream
        }
        window.qaDeny = true
    })()`)
    await tap('#voice-button')
    await expect(status('voiceDenied'))
    assert(await evaluate("!document.querySelector('#message').readOnly && !document.querySelector('#message').value"))
    await evaluate('window.qaDeny=false; window.qaLate=true')
    await tap('#voice-button')
    await expect("typeof window.qaResolve === 'function'")
    await tap('#voice-cancel')
    await evaluate('window.qaResolve(); window.qaLate=false')
    await expect("qaTracks.length && qaTracks.every(t => t.readyState==='ended')")
    assert.equal(mark(), 1)
    await tap('#voice-button')
    await expect(recording)
    await tap('#voice-cancel')
    await expect("qaTracks.length >= 2 && qaTracks.every(t => t.readyState==='ended')")
    assert.equal(mark(), 1)
    if (process.env.NT_GUEST_WAV) {
        await tap('#voice-button')
        await expect(recording)
        await delay(Number(process.env.NT_GUEST_MS || 3300))
        await tap('#voice-button')
        await expect(status('voiceCheck'), 1200)
        const draft = await evaluate("document.querySelector('#message').value")
        assert.match(draft, /train ticket/i)
        assert.equal(mark(), 1, 'A draft must never send itself')
        assert(await evaluate("!document.querySelector('#message').readOnly && !document.querySelector('#send').hidden && !document.querySelector('#send').disabled"))
        assert(await evaluate("qaTracks.every(t => t.readyState==='ended')"))
        await evaluate("document.querySelector('#message').value='A checked draft'; document.querySelector('#message').dispatchEvent(new Event('input'))")
        await tap('#send')
        await expect("document.querySelector('#messages .mine:last-child .delivery')?.textContent === " + JSON.stringify(t.delivered))
        assert.equal(mark(), 2)
        assert(await evaluate("!document.querySelector('#voice-button').hidden && document.querySelector('#send').hidden"))
        console.log('PASS real offline speech, edited draft sent once through Java peer')
    }
    assert.equal(packRequests.length, 3)
    console.log('PASS model consent/integrity, offline microphone, refusal, late grant and cancellation')
}
