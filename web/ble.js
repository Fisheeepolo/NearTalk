// NearTalk guest. The scanner only speaks NT2 / NT3 over BLE, with no translation
// capability of its own. See Wire.java and Conversation.java for the other end.
const PIPE = 'c559c978-1a29-438d-a829-30b6304b7801'
const HELLO = 1, WELCOME = 2, READY = 3, CONFIRM = 4, TEXT = 5,
    RECEIPT = 6, BYE = 7, TRANSLATION = 8, OPUS = 10
const CHUNK = 20, MAX_TEXT = 600, MAX_TRANSLATION = 1800, MAX_RECORD = 33 + MAX_TRANSLATION
const HISTORY = 150
export const LANGS = Object.freeze([
    'zh-Hans','zh-Hant','en','ja','ko','fr','de','es','it','pt','ru','ar',
    'hi','id','th','vi','tr','nl','pl','uk','ms','fa','bn','sv',
    'af','sq','be','bg','ca','hr','cs','da','eo','et','fi','gl',
    'ka','el','gu','ht','he','hu','is','ga','kn','lt','lv','mk',
    'mr','mt','no','ro','sk','sl','sw','tl','ta','te','ur','cy'
])
export const NAMES = Object.freeze([
    '简体中文','繁體中文','English','日本語','한국어','Français',
    'Deutsch','Español','Italiano','Português','Русский','العربية',
    'हिन्दी','Bahasa Indonesia','ไทย','Tiếng Việt','Türkçe','Nederlands',
    'Polski','Українська','Bahasa Melayu','فارسی','বাংলা','Svenska',
    'Afrikaans','Shqip','Беларуская','Български','Català','Hrvatski',
    'Čeština','Dansk','Esperanto','Eesti','Suomi','Galego',
    'ქართული','Ελληνικά','ગુજરાતી','Kreyòl ayisyen','עברית','Magyar',
    'Íslenska','Gaeilge','ಕನ್ನಡ','Lietuvių','Latviešu','Македонски',
    'मराठी','Malti','Norsk','Română','Slovenčina','Slovenščina',
    'Kiswahili','Filipino','தமிழ்','తెలుగు','اردو','Cymraeg'
])

export function supported() {
    try {
        return typeof isSecureContext !== 'undefined' && isSecureContext &&
            typeof navigator.bluetooth.requestDevice === 'function' &&
            typeof crypto.subtle.importKey === 'function' && typeof crypto.getRandomValues === 'function' &&
            typeof TextEncoder !== 'undefined' && typeof TextDecoder !== 'undefined'
    } catch (_) { return false }
}

// Canonical UUIDv4 and 32 unpadded base64url bytes (last two bits must be zero).
const invite = /^NT[23]:[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}:[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$/
export function validInvite(raw) {
    return typeof raw === 'string' && raw.length === 84 && invite.test(raw)
}

function error(name) { return new DOMException(name, name) }
function check(valid) { if (!valid) throw error('DataError') }
// Fixed across the Java, Swift and web clients. Platform trim() rules differ.
export function hasText(s) {
    return /[^\x00-\x20\u0085\u00a0\u1680\u2000-\u200b\u2028\u2029\u202f\u205f\u3000\ufeff]/.test(s)
}
function model(lang) { return lang.startsWith('zh-') ? 'zh' : lang }
function isOpus(a, b) {
    return (a === 'zh-Hans' && b === 'en') || (a === 'en' && b === 'zh-Hans')
}

export function connect(raw, lang, onEvent, signal) {
    return new Promise((resolve, reject) => {
        if (signal && signal.aborted) throw error('AbortError')
        if (!supported()) throw error('NotSupportedError')
        check(validInvite(raw) && LANGS.includes(lang) && typeof onEvent === 'function')
        const service = raw.slice(4, 40)
        const keyBytes = Uint8Array.from(atob(raw.slice(41).replace(/-/g, '+').replace(/_/g, '/') + '='),
            c => c.charCodeAt(0))
        const client = new Guest(raw.slice(0, 3), service, lang, onEvent, signal, resolve, reject)
        client.open(keyBytes)
    })
}

class Guest {
    constructor(version, service, lang, emit, signal, resolve, reject) {
        this.version = version
        this.service = service
        this.aad = version + '|' + service + '|'
        this.lang = lang
        this.emit = emit
        this.signal = signal
        this.resolve = resolve
        this.reject = reject
        this.encoder = new TextEncoder()
        this.decoder = new TextDecoder('utf-8', { fatal: true, ignoreBOM: true })
        this.buffer = new Uint8Array(2 + MAX_RECORD)
        this.size = this.sent = this.received = this.pending = this.queued = 0
        this.tx = this.rx = Promise.resolve()
        this.outstanding = new Map()
        this.waiting = new Set()
        this.inId = this.outId = 1
        this.abort = () => this.stop('local', 'AbortError')
        this.lost = () => this.stop('lost', 'NetworkError')
        this.notify = e => {
            if (this.stopped || this.closing) return
            try { this.receive(e.target.value) } catch (_) { this.stop('protocol', 'DataError') }
        }
    }

    async open(bytes) {
        this.unimported = bytes
        try {
            if (this.signal) this.signal.addEventListener('abort', this.abort)
            this.deadline = performance.now() + 90000
            this.timer = setInterval(() => this.tick(), 300)
            this.emit({ type: 'stage', stage: 'choosing' })
            if (this.stopped) return
            // The call needs transient user activation. No await before requestDevice!
            const device = await navigator.bluetooth.requestDevice({ filters: [{ services: [this.service] }] })
            if (this.stopped) return
            this.device = device
            this.deadline = performance.now() + 15000
            device.addEventListener('gattserverdisconnected', this.lost)
            this.emit({ type: 'stage', stage: 'connecting' })
            if (this.stopped) return
            const key = await crypto.subtle.importKey('raw', bytes, 'AES-GCM', false, ['encrypt', 'decrypt'])
            bytes.fill(0)
            if (this.stopped) return
            this.key = key
            const server = await device.gatt.connect()
            if (this.stopped) { server.disconnect(); return }
            const service = await server.getPrimaryService(this.service)
            if (this.stopped) return
            const pipe = await service.getCharacteristic(PIPE)
            if (this.stopped) return
            this.pipe = pipe
            // Older Chromium only has writeValue. This characteristic supports
            // write-with-response and NOTIFY; it never offers write-without-response.
            if (!pipe.properties.write || !pipe.properties.notify ||
                !(pipe.writeValueWithResponse || pipe.writeValue)) throw error('NotSupportedError')
            pipe.addEventListener('characteristicvaluechanged', this.notify)
            await pipe.startNotifications()
            if (this.stopped) return
            this.emit({ type: 'stage', stage: 'handshake' })
            this.expect = WELCOME
            this.enqueue(HELLO, this.encoder.encode(this.lang))
        } catch (e) {
            this.stop('error', e && e.name ? e.name : 'NetworkError')
        } finally {
            bytes.fill(0)
            this.unimported = null
        }
    }

    tick() {
        const now = performance.now()
        if (this.stopped) return
        if (this.ready && this.device.gatt.connected === false) { this.lost(); return }
        if (now >= this.deadline ||
            (this.writing != null && now - this.writing > 6000) ||
            (this.size > 0 && now - this.fragmentAt > 6000) ||
            (this.outstanding.size && now - this.outstanding.values().next().value > 16000))
            this.stop('timeout', 'TimeoutError')
    }

    params(iv, direction, counter) {
        const additionalData = this.encoder.encode(this.aad + direction + '|' + counter)
        return { name: 'AES-GCM', iv, additionalData, tagLength: 128 }
    }

    // Serialize encryption AND every write. A later receipt cannot overtake text.
    enqueue(type, payload) {
        if (this.stopped) return
        const count = Math.ceil((31 + payload.length) / CHUNK)
        this.queued += count
        if (this.queued > 640) { this.stop('error', 'OperationError'); return }
        this.tx = this.tx.then(async () => {
            if (this.stopped) { payload.fill(0); return }
            const plain = new Uint8Array(payload.length + 1)
            plain[0] = type
            plain.set(payload, 1)
            payload.fill(0)
            const iv = crypto.getRandomValues(new Uint8Array(12))
            const cipher = await crypto.subtle.encrypt(this.params(iv, 'C', this.sent++), this.key, plain)
            plain.fill(0)
            const frame = new Uint8Array(14 + cipher.byteLength)
            new DataView(frame.buffer).setUint16(0, frame.length - 2)
            frame.set(iv, 2)
            frame.set(new Uint8Array(cipher), 14)
            for (let start = 0; start < frame.length; start += CHUNK) {
                if (this.stopped) return
                this.writing = performance.now()
                const part = frame.slice(start, start + CHUNK)
                if (this.pipe.writeValueWithResponse) await this.pipe.writeValueWithResponse(part)
                else await this.pipe.writeValue(part)
                this.writing = null
                this.queued--
            }
            if (type === BYE && !this.stopped)
                this.linger = setTimeout(() => this.stop('local'), 150)
        }).catch(() => this.stop('lost', 'NetworkError'))
    }

    receive(value) {
        // Copy immediately. A characteristic's cached DataView may be reused.
        check(value.byteLength > 0 && value.byteLength <= CHUNK)
        check(this.size + value.byteLength <= this.buffer.length)
        this.buffer.set(new Uint8Array(value.buffer, value.byteOffset, value.byteLength), this.size)
        this.size += value.byteLength
        this.fragmentAt = performance.now()
        if (this.size < 2) return
        const length = new DataView(this.buffer.buffer).getUint16(0)
        check(length >= 29 && length <= MAX_RECORD && this.size <= length + 2)
        if (this.size < length + 2) return
        check(++this.pending <= 160)
        const frame = this.buffer.slice(2, this.size)
        this.size = 0
        this.rx = this.rx.then(async () => {
            if (this.stopped || this.closing) return
            const params = this.params(frame.subarray(0, 12), 'H', this.received++)
            const plain = await crypto.subtle.decrypt(params, this.key, frame.subarray(12))
            this.pending--
            if (!this.stopped && !this.closing) this.consume(new Uint8Array(plain))
        }).catch(() => this.stop('protocol', 'OperationError'))
    }

    consume(plain) {
        const type = plain[0], data = plain.subarray(1)
        if (!this.ready) {
            check(type === this.expect)
            if (type === WELCOME) {
                this.peer = this.decoder.decode(data)
                check(LANGS.includes(this.peer))
                this.expect = CONFIRM
                this.enqueue(READY, Uint8Array.of(0))
                return
            }
            const rank = data[0]
            check(data.length === 1 && rank <= 2)
            check(rank !== 2 || (this.version === 'NT3' && isOpus(this.lang, this.peer)))
            check(rank === 0 || model(this.lang) !== model(this.peer))
            this.rank = rank
            this.deadline = Infinity
            this.ready = true
            this.resolve(Object.freeze({ send: text => this.send(text), close: () => this.leave() }))
            this.resolve = this.reject = null
            this.emit({ type: 'ready', language: this.peer, rank })
            return
        }
        if (type === BYE) {
            check(data.length === 0)
            this.stop('left')
            return
        }
        check(data.length >= 4)
        const id = new DataView(data.buffer, data.byteOffset, 4).getInt32(0)
        check(id > 0)
        if (type === RECEIPT) {
            check(data.length === 4 && this.outstanding.delete(id))
            this.emit({ type: 'receipt', id })
        } else if (type === TEXT) {
            check(id === this.inId && data.length > 4 && data.length <= MAX_TEXT + 4)
            // Older peers may send a nonempty, all-whitespace payload. Keep
            // acknowledging its ID and show a placeholder rather than disconnect.
            const raw = this.decoder.decode(data.subarray(4))
            const text = hasText(raw) ? raw : '…'
            this.inId++
            if (this.rank) {
                this.waiting.add(id)
                this.waiting.delete(id - HISTORY)
            }
            this.enqueue(RECEIPT, data.slice(0, 4))
            this.emit({ type: 'text', id, text })
        } else if (type === TRANSLATION || type === OPUS) {
            const opus = type === OPUS
            check(!opus || (this.rank === 2 && data.length > 4))
            check(id < this.inId && data.length <= MAX_TRANSLATION + 4)
            if (this.inId - id > HISTORY) return
            check(this.waiting.delete(id))
            const text = this.decoder.decode(data.subarray(4))
            this.emit({ type: 'translation', id, text: hasText(text) ? text : null, opus })
        } else throw error('DataError')
    }

    send(text) {
        if (!this.ready || this.stopped || this.closing) throw error('InvalidStateError')
        if (this.outstanding.size >= 4) throw error('QuotaExceededError')
        check(typeof text === 'string' && text.length <= MAX_TEXT && hasText(text))
        check(!/[\ud800-\udfff]/u.test(text))
        const bytes = this.encoder.encode(text)
        check(bytes.length <= MAX_TEXT)
        const id = this.outId++
        const data = new Uint8Array(4 + bytes.length)
        new DataView(data.buffer).setInt32(0, id)
        data.set(bytes, 4)
        this.outstanding.set(id, performance.now())
        this.enqueue(TEXT, data)
        return id
    }

    leave() {
        if (this.stopped || this.closing) return
        this.closing = true
        this.deadline = performance.now() + 1200
        this.enqueue(BYE, new Uint8Array())
    }

    stop(reason, name) {
        if (this.stopped) return
        this.stopped = true
        // requestDevice has no cancellation method. Clear pending key bytes even
        // if the platform picker is still open when the user leaves the page.
        if (this.unimported) this.unimported.fill(0)
        clearInterval(this.timer)
        clearTimeout(this.linger)
        if (this.signal) this.signal.removeEventListener('abort', this.abort)
        if (this.pipe) this.pipe.removeEventListener('characteristicvaluechanged', this.notify)
        if (this.device) {
            this.device.removeEventListener('gattserverdisconnected', this.lost)
            try { this.device.gatt.disconnect() } catch (_) { /* already gone */ }
        }
        const emit = this.emit, reject = this.reject
        this.key = this.pipe = this.device = this.signal = this.emit = this.resolve = this.reject = null
        this.buffer.fill(0)
        this.outstanding.clear()
        this.waiting.clear()
        if (this.ready) emit({ type: 'close', reason: this.closing ? 'local' : reason })
        else reject(error(name || 'NetworkError'))
    }
}
