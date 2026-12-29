// Node 24. Run the same dedicated worker with a memory-only cache and
// immutable local assets. No browser profile, network or microphone is used.
import {strict as assert} from 'node:assert'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'
import {languages} from '../../web/assets/locales.js'

const base = 'https://example.invalid/NearTalk/voice/'
const source = name => readFileSync(new URL('../../web/voice/' + name, import.meta.url))
const messages = []
const stored = new Map()
const requests = []
const cache = {
    async match(key) { if (stored.has(key)) return new Response(stored.get(key)) },
    async put(key, response) { stored.set(key, await response.arrayBuffer()) },
    async delete(key) { stored.delete(key) }
}
const files = ['whisper-v1.wasm', 'ggml-tiny-q5_1.bin']
function spawnWorker() {
    const ctx = {
        location: {href:base+'worker.js'}, crypto, URL, Response, AbortController,
        TextEncoder, TextDecoder, performance, console, setTimeout, clearTimeout,
        Uint8Array, Float32Array, WebAssembly, caches: {open: async () => cache},
        postMessage: message => messages.push(message),
        importScripts(name) {
            assert.equal(name, './runtime.js')
            runInNewContext(source('runtime.js').toString(), ctx)
        },
        async fetch(url, opts) {
            assert(files.some(name => url === base+name))
            assert.equal(opts.method, 'GET')
            assert.equal(opts.body, undefined)
            assert.equal(opts.credentials, 'omit')
            assert.equal(opts.redirect, 'error')
            assert.equal(opts.referrerPolicy, 'no-referrer')
            requests.push(url)
            return new Response(source(url.slice(base.length)))
        }
    }
    ctx.self = ctx
    runInNewContext(source('worker.js').toString(), ctx)
    assert.equal(messages.pop().supported, true)
    return ctx
}
const {setTimeout:delay} = await import('node:timers/promises')
let serial = 0
async function dispatch(worker, data) {
    const id = ++serial
    worker.onmessage({data:{...data, id}})
    for (let i=0; i<500; ++i) {
        const result = messages.find(m => m.id === id && !['loading','progress'].includes(m.type))
        if (result) return result
        await delay(10)
    }
    throw Error('Timed out waiting for worker')
}
const first = spawnWorker()
assert.equal((await dispatch(first, {type:'prepare'})).type,'needed')
assert.equal(requests.length,0)
assert.equal((await dispatch(first, {type:'prepare', download:true})).type,'ready')
assert.deepEqual(requests, files.map(name => base+name))
assert.deepEqual([...stored.keys()], requests)
const next = spawnWorker()
assert.equal((await dispatch(next, {type:'prepare'})).type,'ready')
for (const lang of ['zh','en']) {
    for (const seconds of [0, .08, 1, 2, 3, 15]) {
        const pcm = new Float32Array(16000 * seconds)
        if (seconds === .08) pcm.fill(.5)
        assert.equal((await dispatch(next, {type:'decode', lang, pcm})).error,'voiceQuiet')
    }
    const tone = Float32Array.from({length:32000}, (_,i) => .08 * Math.sin(i * Math.PI / 8))
    assert.equal((await dispatch(next, {type:'decode', lang, pcm:tone})).error,'voiceQuiet')
}
assert.equal(requests.length,2)
assert.deepEqual([...stored.keys()],requests)
const corrupt = spawnWorker()
new Uint8Array(stored.get(requests[1]))[45] ^= 1
assert.equal((await dispatch(corrupt,{type:'prepare'})).type,'needed')
assert(!stored.has(requests[1]))
assert.equal(requests.length,2, 'Cache errors must not initiate a download')
const ephemeral = spawnWorker()
ephemeral.caches.open = async () => { throw Error('No storage') }
assert.equal((await dispatch(ephemeral, {type:'prepare'})).type,'needed')
const ready = await dispatch(ephemeral, {type:'prepare',download:true})
assert.equal(ready.type,'ready')
assert.equal(ready.persistent,false)
const fields = Object.keys(languages.en).filter(s => s==='dictate' || s.startsWith('voice'))
assert.equal(Object.keys(languages).length,12)
for (const value of Object.values(languages)) {
    for (const key of fields) assert(value[key]?.trim())
    assert.equal(value.voiceIntro.match(/\{size\}/g)?.length, 1)
}
console.log('PASS consent, verified offline reuse, corruption, private tab, 14 quiet/short/tone clips, 12 languages')
