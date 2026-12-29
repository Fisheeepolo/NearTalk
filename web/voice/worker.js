// A single worker per invitation. Only the two immutable public files below can
// be downloaded, and only after an explicit request. No invitation, chat history,
// BLE object or draft is passed to this worker.
'use strict'
importScripts('./runtime.js')

const files = [
    ['whisper-v1.wasm', 1424314, 'a711be646de616395373c081acf5e1de1a64279547c3fa26d7a6d67bb1f548c7'],
    ['ggml-tiny-q5_1.bin', 32152673, '818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7']
].map(([name, size, sha]) => ({url: new URL(name, self.location.href).href, size, sha}))
const total = files.reduce((sum, item) => sum + item.size, 0)
const cacheName = 'neartalk-whisper-v1'
let engine, preparing, persistent = true

async function verified(bytes, item) {
    if (bytes.byteLength !== item.size) return false
    const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))
    return item.sha === Array.from(digest, b => b.toString(16).padStart(2, '0')).join('')
}

async function cached(cache, item) {
    if (!cache) return
    try {
        const response = await cache.match(item.url)
        if (!response) return
        const bytes = new Uint8Array(await response.arrayBuffer())
        if (await verified(bytes, item)) return bytes
        await cache.delete(item.url)
    } catch (_) { /* A private tab may deny storage. */ }
}

async function download(job, item, offset) {
    const { id, controller } = job
    const stale = () => controller.abort()
    let timer = setTimeout(stale, 30000)
    try {
        const response = await fetch(item.url, {
            method: 'GET', mode: 'same-origin', credentials: 'omit', redirect: 'error',
            referrerPolicy: 'no-referrer', cache: 'no-store', signal: controller.signal
        })
        if (!response.ok || !response.body) throw Error()
        const reader = response.body.getReader()
        const bytes = new Uint8Array(item.size)
        let used = 0, last = -1
        for (;;) {
            const {value, done} = await reader.read()
            if (done) break
            clearTimeout(timer)
            timer = setTimeout(stale, 30000)
            if (used + value.length > item.size) throw Error()
            bytes.set(value, used)
            used += value.length
            const progress = Math.floor(100 * (offset + used) / total)
            if (last !== progress) postMessage({id, type:'progress', progress})
            last = progress
        }
        if (used !== item.size || !await verified(bytes, item)) throw Error()
        return bytes
    } finally { clearTimeout(timer) }
}

async function prepare(id, allowDownload) {
    if (engine) return postMessage({id, type:'ready', persistent})
    if (preparing) preparing.controller.abort()
    const job = preparing = {id, controller:new AbortController()}
    let error = 'voiceNetwork'
    try {
        let cache
        try { cache = await caches.open(cacheName) } catch (_) {}
        let offset = 0
        const data = []
        for (const item of files) {
            if (preparing !== job) return
            let bytes = await cached(cache, item)
            if (preparing !== job) return
            if (!bytes) {
                if (!allowDownload) return postMessage({id, type:'needed', size:Math.ceil(total / 1e6)})
                bytes = await download(job, item, offset)
                if (preparing !== job) return
                try { await cache.put(item.url, new Response(bytes)) }
                catch (_) { persistent = false }
            }
            data.push(bytes)
            offset += item.size
        }
        if (preparing !== job) return
        error = 'voiceError'
        postMessage({id, type:'loading'})
        const module = await nearTalkEngine({wasmBinary:data[0], print:() => {}, printErr:() => {}})
        if (preparing !== job) return
        const weights = data[1]
        const p = module._malloc(weights.byteLength)
        if (!p) throw Error()
        try {
            module.HEAPU8.set(weights, p)
            if (!module._load_model(p, weights.byteLength)) throw Error()
        } finally { module._free(p) }
        engine = module
        postMessage({id, type:'ready', persistent})
    } catch (_) {
        job.controller.abort()
        if (preparing === job) postMessage({id, type:'error', error})
    } finally { if (preparing === job) preparing = undefined }
}

// Reject very short, silent or steady-noise clips before decoding. This is
// intentionally a coarse gate. Only the speaker can approve the resulting text.
function speech(pcm) {
    const levels = []
    for (let i = 0; i + 320 <= pcm.length; i += 320) {
        let sum = 0, squares = 0
        for (let j = i; j < i + 320; j++) {
            sum += pcm[j]
            squares += pcm[j] * pcm[j]
        }
        levels.push(Math.sqrt(Math.max(0, squares / 320 - (sum / 320) ** 2)))
    }
    if (levels.length < 10) return false
    levels.sort((a,b) => a - b)
    const floor = levels[Math.floor(levels.length * .15)]
    return levels[levels.length - 6] > Math.max(.003, floor * 1.7)
}
function transcribe({id, pcm, lang, traditional}) {
    let p
    try {
        if (!engine || !(pcm instanceof Float32Array) || pcm.length > 240000 || !/^[a-z]{2}$/.test(lang)) throw Error()
        if (!speech(pcm)) return postMessage({id, type:'error', error:'voiceQuiet'})
        p = engine._malloc(pcm.byteLength)
        if (!p) throw Error()
        engine.HEAPF32.set(pcm, p / 4)
        const result = engine._transcribe(p, pcm.length, lang.charCodeAt(0), lang.charCodeAt(1), Number(traditional === true))
        if (!result) throw Error()
        const text = engine.UTF8ToString(result).trim()
        const loop = /(.{2,48}?)\1{3,}/u.test(text.replace(/\s/g, ''))
        if (!text || loop || /^以下是普通[话話][简繁簡][体體]中文。?$/.test(text)) postMessage({id, type:'error', error:'voiceQuiet'})
        else postMessage({id, type:'draft', text})
    } catch (_) {
        engine = undefined
        postMessage({id, type:'error', error:'voiceError', reload:true})
    } finally {
        if (p && engine) {
            engine.HEAPF32.fill(0, p / 4, p / 4 + pcm.length)
            engine._free(p)
        }
        if (pcm instanceof Float32Array) pcm.fill(0)
    }
}
onmessage = ({data}) => {
    if (data.type === 'prepare') prepare(data.id, data.download === true)
    else if (data.type === 'decode') transcribe(data)
    else if (data.type === 'cancel' && preparing?.id === data.id) {
        preparing.controller.abort()
        preparing = undefined
    }
}
// i8x16.splat requires WebAssembly SIMD. Probe before offering a download.
const simd = typeof WebAssembly !== 'undefined' &&
    WebAssembly.validate(Uint8Array.of(0,97,115,109,1,0,0,0,1,5,1,96,0,1,123,3,2,1,0,10,8,1,6,0,65,0,253,15,11))
postMessage({type:'boot', supported:simd})
