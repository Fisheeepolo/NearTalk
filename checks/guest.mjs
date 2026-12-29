// Run: node checks/guest.mjs with Node 24 and JDK 17 (PATH or JAVA_HOME).
// WebCrypto and the Java peer are real. Only the browser's BLE interface is simulated.
import { strict as assert } from 'node:assert'
import { spawn, execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, dirname, resolve } from 'node:path'
import { createInterface } from 'node:readline'
import { fileURLToPath } from 'node:url'
import { setTimeout as wait } from 'node:timers/promises'
import { LANGS, NAMES, supported, validInvite, connect } from '../web/ble.js'

const root = fileURLToPath(new URL('../', import.meta.url))
const src = 'android/app/src/main/java/app/neartalk/'
const jdk = name => process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', name) : name
const output = mkdtempSync(join(tmpdir(), 'neartalk-guest-'))
const encode = s => Buffer.from(s).toString('base64')
const decode = s => Buffer.from(s, 'base64')
const deviceEvent = 'gattserverdisconnected'
const changed = 'characteristicvaluechanged'
const noop = () => {}
let picker, child, stdout, offset = 0
Object.defineProperty(globalThis, 'navigator', {
    value: { bluetooth: { requestDevice(options) { return picker(options) } } }
})
Object.defineProperty(globalThis, 'performance', { value: { now: () => Date.now() + offset } })
globalThis.isSecureContext = true
async function until(condition) {
    for (let i = 0; i < 500; i++) {
        if (condition()) return
        await wait(5)
    }
    throw Error('Timed out waiting for event')
}
let last = Promise.resolve()
function execute(command) {
    const job = last.then(async () => {
        const lines = []
        child.stdin.write(command + '\n')
        while (true) {
            const { value, done } = await stdout.next()
            assert(!done, 'Java peer exited')
            if (value === 'done') return lines
            lines.push(value)
        }
    })
    last = job
    return job
}

class Link {
    constructor(legacyWrite) {
        this.events = []
        this.host = []
        this.activeWrite = false
        this.subscribed = false
        this.picked = false
        this.connected = false
        this.pipe = new EventTarget()
        this.device = new EventTarget()
        this.pipe.properties = { write: true, notify: true }
        this.pipe.startNotifications = async () => { this.subscribed = true }
        this.pipe[legacyWrite ? 'writeValue' : 'writeValueWithResponse'] = async part => {
            assert(this.subscribed && this.connected)
            assert(!this.activeWrite, 'Overlapping GATT operations')
            assert(part.length > 0 && part.length <= 20)
            this.activeWrite = true
            if (!this.dropWrites) await this.request('in ' + encode(part))
            this.activeWrite = false
        }
        const gatt = this.device.gatt = {
            connect: async () => { this.connected = true; return gatt },
            disconnect: () => { this.connected = false; this.device.dispatchEvent(new Event(deviceEvent)) },
            getPrimaryService: async uuid => {
                assert(uuid === this.uuid, 'Wrong GATT service')
                return { getCharacteristic: async id => {
                    assert.equal(id, 'c559c978-1a29-438d-a829-30b6304b7801')
                    return this.pipe
                }}
            }
        }
    }
    notify(part) {
        // Reuse a nonzero-offset buffer. Any missed synchronous copy corrupts the next frame.
        const memory = new Uint8Array(30)
        memory.set(part, 3)
        this.pipe.value = new DataView(memory.buffer, 3, part.length)
        this.pipe.dispatchEvent(new Event(changed))
        memory.fill(0)
    }
    async request(command) {
        for (const line of await execute(command)) {
            if (line.startsWith('part ')) this.notify(decode(line.slice(5)))
            else this.host.push(line)
        }
    }
    async begin({ version='NT3', rank=2, guest='en', host='zh-Hans', expected=rank, old=false } = {}) {
        const [line] = await execute(['start', version, rank, host].join(' ') + (old ? ' old' : ''))
        const raw = line.slice(5)
        assert(validInvite(raw))
        this.uuid = raw.slice(4, 40)
        picker = options => {
            this.picked = true
            assert.deepEqual(options, { filters: [{ services: [this.uuid] }] })
            return Promise.resolve(this.device)
        }
        this.abort = new AbortController()
        const pending = connect(raw, guest, ev => this.events.push(ev), this.abort.signal)
        assert(this.picked, 'requestDevice must happen in the click handler')
        this.session = await pending
        assert.deepEqual(this.events.splice(0), [
            { type: 'stage', stage: 'choosing' },
            { type: 'stage', stage: 'connecting' },
            { type: 'stage', stage: 'handshake' },
            { type: 'ready', language: host, rank: expected }
        ])
        assert.deepEqual(this.host.splice(0), ['ready ' + guest + (expected ? ' LOCAL' : ' NONE')])
        return this
    }
    async ended(reason) {
        await until(() => this.events.some(e => e.type === 'close'))
        assert.equal(this.connected, false)
        assert.deepEqual(this.events.filter(e => e.type === 'close'), [{ type: 'close', reason }])
        assert.throws(() => this.session.send('a'), { name: 'InvalidStateError' })
        this.session.close()
    }
}

async function validation() {
    const java = readFileSync(join(root, src, 'Wire.java'), 'utf8')
    for (const [name, values] of [['LANGS', LANGS], ['NAMES', NAMES]]) {
        const array = java.split(name + '={')[1].split('};')[0]
        assert.deepEqual(values, JSON.parse('[' + array + ']'))
    }
    const raw = 'NT3:12345678-abcd-4567-89ab-123456789abc:' + 'A'.repeat(43)
    assert(validInvite(raw))
    for (const bad of ['', null, ' ' + raw, raw.slice(1), raw.replace('NT3','NT1'),
        raw.replace('abcd','ABCD'), raw.replace('-4567','-5567'), raw.replace('-89ab','-79ab'),
        raw.slice(0, -1) + 'B']) assert(!validInvite(bad))
    assert(supported())
    globalThis.isSecureContext = false
    assert(!supported())
    await assert.rejects(connect(raw, 'en', noop), { name: 'NotSupportedError' })
    globalThis.isSecureContext = true
    await assert.rejects(connect(raw, 'xx', noop), { name: 'DataError' })
    await assert.rejects(connect('', 'en', noop), { name: 'DataError' })
    picker = () => Promise.reject(new DOMException('', 'NotFoundError'))
    await assert.rejects(connect(raw, 'en', noop), { name: 'NotFoundError' })
    const abort = new AbortController()
    let choose
    picker = () => new Promise(r => { choose = r })
    const cancelled = connect(raw, 'en', noop, abort.signal)
    abort.abort()
    await assert.rejects(cancelled, { name: 'AbortError' })
    const late = new Link()
    choose(late.device)
    await wait(0)
    assert(!late.connected)
    console.log('PASS 60 languages, invitation, secure context, synchronous picker and cancellation')
}

const blank = String.fromCharCode(...Array.from({length:33}, (_,i) => i), 0x85, 0xa0, 0x1680,
    ...Array.from({length:12}, (_,i) => 0x2000+i), 0x2028, 0x2029, 0x202f, 0x205f, 0x3000, 0xfeff)
async function chat() {
    const link = await new Link().begin()
    const { send, close } = link.session
    for (const bad of ['', blank, ...blank, ' '.repeat(600), 'x'.repeat(601),
        '🌍'.repeat(150)+'x', '世界'.repeat(101), '\ud800'])
        assert.throws(() => send(bad), { name: 'DataError' })
    const guestTexts = ['\u3000Hello 🇨🇳\u3000', '你好！', '🌍'.repeat(150), '日本語 / العربية']
    assert.deepEqual(guestTexts.map(send), [1,2,3,4])
    assert.throws(() => send('fifth'), { name: 'QuotaExceededError' })
    await until(() => link.events.length >= 4)
    assert.deepEqual(link.events.splice(0), guestTexts.map((_,i) => ({ type: 'receipt', id: i + 1 })))
    assert.deepEqual(link.host.splice(0), guestTexts.map((s,i) => 'text ' + (i+1) + ' ' + encode(s)))
    const hostTexts = ['到了 👋', '中'.repeat(200), '再见']
    await Promise.all(hostTexts.map(text => link.request('text ' + encode(text))))
    await until(() => link.host.length >= 3)
    assert.deepEqual(link.host.splice(0), ['ack 1','ack 2','ack 3'])
    assert.deepEqual(link.events.splice(0), hostTexts.map((text, i) => ({ type:'text', id:i+1, text })))
    const patch = '界'.repeat(600)
    await link.request('translation 2 opus ' + encode(patch))
    await link.request('translation 1 standard ' + encode('Arrived 👋'))
    await link.request('translation 3 standard -')
    await until(() => link.events.length >= 3)
    assert.deepEqual(link.events.splice(0), [
        { type: 'translation', id: 2, text: patch, opus: true },
        { type: 'translation', id: 1, text: 'Arrived 👋', opus: false },
        { type: 'translation', id: 3, text: null, opus: false }
    ])
    close()
    await link.ended('local')
    assert.deepEqual(link.host, ['left'])
    console.log('PASS Java ↔ WebCrypto, GATT ordering, 600/1800 bytes, quota, emoji, receipts, OPUS, fallback, empty translation, guest closes')
}

async function whitespace() {
    for (const [version, rank] of [['NT2', 1], ['NT3', 2]]) {
        const link = await new Link().begin({version, rank, old:true})
        const type = rank === 2 ? 'opus' : 'standard'
        for (const [index, content] of ['\u3000', '\u00a0', '\u2003', blank, '\u3000A\u3000'].entries()) {
            const id = index + 1
            await link.request('legacy text ' + id + ' ' + encode(content))
            await link.request('legacy ' + type + ' ' + id + ' ' + encode(content))
            await until(() => link.events.length >= 2 && link.host.length > 0)
            const visible = id === 5 ? content : null
            assert.deepEqual(link.host.splice(0), ['ack ' + id])
            assert.deepEqual(link.events.splice(0), [
                {type:'text', id, text:visible || '…'},
                {type:'translation', id, text:visible, opus:rank===2}
            ])
        }
        await link.request('legacy text 6 -')
        await link.ended('protocol') // Length zero is not a legacy blank message.
    }
    console.log('PASS fixed whitespace table, continuous IDs, NT2/NT3 placeholders, receipts and blank translations')
}

async function rest() {
    for (const args of [
        { rank: 0 }, { rank: 1 }, { guest: 'zh-Hant', expected: 0 },
        { guest: 'ja', expected: 1 }, { version: 'NT2', expected: 1 }
    ]) {
        const link = await new Link(true).begin(args)
        await link.request('end')
        await link.ended('left')
    }
    const invalid = await new Link().begin()
    invalid.notify(Uint8Array.of(0, 1))
    await invalid.ended('protocol')
    const partial = await new Link().begin()
    partial.notify(Uint8Array.of(0, 29, 1))
    offset += 7000
    await partial.ended('timeout')
    const duplicate = await new Link().begin()
    const notification = await execute('text ' + encode('Once'))
    // A duplicated notification must not add another row to the conversation.
    for (let i = 0; i < 2; i++) {
        for (const line of notification) duplicate.notify(decode(line.slice(5)))
    }
    await duplicate.ended('protocol')
    assert.deepEqual(duplicate.events.filter(e => e.type === 'text'), [{type:'text',id:1,text:'Once'}])
    const lost = await new Link().begin()
    lost.device.gatt.disconnect()
    await lost.ended('lost')
    const timeout = await new Link().begin()
    timeout.dropWrites = true
    timeout.session.send('dropped')
    offset += 17000
    await timeout.ended('timeout')
    const aborted = await new Link().begin()
    aborted.abort.abort()
    await aborted.ended('local')
    console.log('PASS no/standard packs, same model, Japanese, NT2, legacy write, peer closes, malformed/duplicate notifications, disconnect, fragment/ACK timeouts, abort')
}

try {
    execFileSync(jdk('javac'), ['-encoding', 'UTF-8', '-d', output, src+'Wire.java', src+'Conversation.java',
        'checks/guest/Host.java'], {cwd:root})
    child = spawn(jdk('java'), ['-cp', output, 'app.neartalk.Host'], { cwd:root, stdio:['pipe','pipe','inherit'] })
    stdout = createInterface({ input: child.stdout })[Symbol.asyncIterator]()
    await validation()
    await chat()
    await whitespace()
    await rest()
    if (process.env.NT_CHROMIUM) {
        const {runBrowser} = await import('./guest/chromium.mjs')
        await runBrowser(root, output, execute)
    }
} finally {
    if (child) {
        if (child.exitCode === null) {
            const exit = new Promise(resolve => child.once('exit', resolve))
            child.stdin.end()
            await exit
        }
        assert.equal(child.exitCode, 0)
    }
    if (dirname(resolve(output)) === resolve(tmpdir()) && output.startsWith(join(tmpdir(),'neartalk-guest-')))
        rmSync(output, { recursive:true, force:true, maxRetries:10, retryDelay:200 })
}
