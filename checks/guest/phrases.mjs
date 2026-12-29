import { strict as assert } from 'node:assert'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { phrases, extraNames } from '../../web/assets/phrases.js'
import { NAMES, LANGS } from '../../web/ble.js'

// Exercise the rendered lists in the isolated test page. Only counts and language
// IDs are returned to Node. Do not print the invitation, even on assertion failure.
function matrix(data, start, end) {
    const get = id => document.getElementById('travel-' + id)
    function select(id, value) {
        const picker = get(id)
        picker.value = value
        picker.dispatchEvent(new Event('change'))
    }
    const tags = Object.keys(data)
    for (const name of ['from','to']) {
        const ids = Array.from(get(name).options, x => x.value)
        if (ids.length !== tags.length || tags.some(x => !ids.includes(x))) return name
    }
    let count = 0
    for (const a of tags.slice(start, end)) {
        select('from', a)
        for (const b of tags) {
            if (a === b) continue
            select('to', b)
            const list = get('list').children
            if (list.length !== data[a].length) return a + '/' + b
            for (let i = 0; i < list.length; i++) {
                const [source, target] = list[i].children
                if (source.lang !== a || target.lang !== b ||
                    source.textContent !== data[a][i] || target.textContent !== data[b][i])
                    return a + '/' + b + '/' + i
                count++
            }
        }
    }
    return count
}

// Check the live invite on a narrow phone without copying its fragment or
// changing the separate language selected for the actual Bluetooth chat.
function checkLanding() {
    const ui = document.querySelector('#ui-language')
    const initial = ui.value
    const speak = document.querySelector('#chat-language')
    const selected = speak.value
    const failures = []
    const choose = value => {
        ui.value = value
        ui.dispatchEvent(new Event('change'))
    }
    for (const option of ui.options) {
        choose(option.value)
        if (document.documentElement.scrollWidth > innerWidth + 1 || speak.value !== selected)
            failures.push([ui.value, 'page'])
        for (const id of ['chat-language', 'connect', 'travel-open', 'get-app']) {
            const el = document.getElementById(id)
            const rect = el.getBoundingClientRect()
            if (!rect.width || rect.left < -1 || rect.right > innerWidth + 1 ||
                (id === 'connect' && rect.bottom > innerHeight + 1)) failures.push([ui.value, id])
        }
    }
    choose(initial)
    return {locales:ui.options.length, failures}
}

export async function checkPhrases({root, code, evaluate, expect, tap, send}) {
    const rows = readFileSync(join(root, 'shared', 'travel.tsv'), 'utf8').trimEnd().split(/\r?\n/)
    const book = Object.fromEntries(rows.map(row => {
        const [tag, ...lines] = row.split('\t')
        assert(LANGS.includes(tag) && lines.length === 12 && new Set(lines).size === 12 && lines.every(Boolean))
        return [tag, lines]
    }))
    assert.equal(Object.keys(book).length, rows.length)
    assert.equal(rows.length, LANGS.length)
    const regions = readFileSync(join(root, 'shared', 'phrase-only.tsv'), 'utf8').trimEnd().split(/\r?\n/)
    for (const row of regions) {
        const [area, tag, name, ...lines] = row.split('\t')
        assert(area && !LANGS.includes(tag) && name && name === extraNames[tag] && lines.length === 12)
        book[tag] = lines
    }
    assert.deepEqual(phrases, book, 'Web and Android phrase tables differ')
    const entry = "document.querySelector('#travel-open').getClientRects().length"
    async function choose(id, value) {
        await evaluate(`{ const picker=document.getElementById('${id}'); picker.value='${value}';
            picker.dispatchEvent(new Event('change')) }`)
    }
    async function show(selector) {
        await evaluate(`document.querySelector('${selector}').scrollIntoView({block:'center',behavior:'instant'})`)
        await tap(selector)
    }
    const invite = async () => evaluate("void(location.hash=" + JSON.stringify(code) + ")")
    async function privateAddress() {
        // Ignore the in-memory data needed for the handshake; it must stay out
        // of the DOM, the address bar and persistent or tab-scoped storage.
        assert(await evaluate(`!location.search && !location.hash && localStorage.length === 0 &&
            sessionStorage.length === 0 && !document.documentElement.outerHTML.includes(${JSON.stringify(code.slice(41))})`))
    }
    async function open() {
        await show('#travel-open')
        await expect("document.querySelector('#travel').open && !document.querySelector('#travel-choose').hidden")
    }
    async function close() {
        await tap('#travel-close')
        await expect("!document.querySelector('#travel').open && !document.body.classList.contains('reading') && !document.querySelector('#landing').inert")
    }
    assert(await evaluate(`document.querySelector('#get-app').target === '_blank' &&
        document.querySelector('#get-app').href === location.origin + location.pathname + '#download' &&
        document.querySelector('#downloads').hidden`), 'The optional download must keep the invitation private and active')
    await send('Emulation.setDeviceMetricsOverride', {width:320, height:568, deviceScaleFactor:2, mobile:true})
    assert.deepEqual(await evaluate('(' + checkLanding + ')()'), {locales:12, failures:[]})
    await send('Emulation.setDeviceMetricsOverride', {width:390, height:844, deviceScaleFactor:2, mobile:true})
    await choose('ui-language', 'ar')
    await choose('chat-language', 'ja')
    await open()
    await expect("document.documentElement.dir === 'rtl' && document.querySelector('#travel-from').value === 'ja'")
    const total = Object.keys(book).length * (Object.keys(book).length - 1) * 12
    // Keep each browser task short on slower test machines.
    let count = 0
    for (let i = 0; i < Object.keys(book).length; i += 6) {
        const n = await evaluate('(' + matrix + ')(' + JSON.stringify(book) + ',' + i + ',' + (i + 6) + ')')
        assert.equal(typeof n, 'number', 'Phrasebook mismatch at ' + n)
        count += n
    }
    assert.equal(count, total)
    await choose('travel-from', 'th')
    await choose('travel-to', 'ar')
    await tap('#travel-swap')
    await expect("document.querySelector('#travel-from').value === 'ar' && document.querySelector('#travel-to').value === 'th'")
    // Selecting the other person's language in either control swaps the pair.
    await choose('travel-to', 'ar')
    await expect("document.querySelector('#travel-from').value === 'th' && document.querySelector('#travel-to').value === 'ar'")
    await show('#travel-list button:nth-child(10)')
    await expect("!document.querySelector('#travel-card').hidden && document.querySelector('#travel-choose').hidden")
    assert.deepEqual(await evaluate(`['source-line','target-line','target-name'].map(
        id => document.getElementById('travel-' + id).textContent)`),
        [book.th[9], book.ar[9], NAMES[LANGS.indexOf('ar')]])
    await tap('#travel-back')
    await expect("document.querySelector('#travel-card').hidden && document.activeElement === document.querySelector('#travel-list button:nth-child(10)')")
    await close()
    await privateAddress()
    assert(await evaluate("document.querySelector('#chat-language').value === 'ja' && document.querySelector('#ui-language').value === 'ar'"))

    // A language offered for live translation may not have a phrase table.
    // Fall back to the UI language for display without changing the join choice.
    const other = LANGS.find(tag => !(tag in book))
    if (other) {
        await choose('chat-language', other)
        await open()
        await expect("document.querySelector('#travel-from').value === 'ar' && document.querySelector('#travel-to').value === 'en'")
        await close()
        assert.equal(await evaluate("document.querySelector('#chat-language').value"), other)
    }

    // Navigate by fragment offline, just like opening a second QR while the
    // static guest page is still loaded. The download view has no invitation.
    await open()
    await evaluate("void(location.hash='download')")
    await expect("!document.querySelector('#full').hidden && !document.querySelector('#travel').open && !document.body.classList.contains('reading') && !" + entry)
    assert(await evaluate(`(() => {
        const url = document.querySelector('#release').href
        const version = url.split('/tag/v').pop()
        const path = url.replace('/tag/', '/download/') + '/NearTalk-' + version
        return document.querySelector('#full').href === path + '-Voice.apk' &&
            document.querySelector('#install').href === path + '.apk' &&
            !document.querySelector('#downloads').hidden && document.querySelector('#alternatives').hidden
    })()`), 'Both builds must belong to the displayed release')
    await evaluate("void(location.hash='')")
    await expect("document.querySelector('#full').hidden && document.querySelector('#connect-panel').hidden && " + entry)
    await choose('ui-language','en')
    await open()
    assert.equal(await evaluate("document.querySelector('#travel-from').value"), 'en')
    await close()

    // Simulate an embedded scanner missing Bluetooth and dialog methods.
    // Keep the test isolated from the operating system clipboard.
    await evaluate(`
        Object.defineProperty(navigator, 'bluetooth', {configurable:true, value:undefined})
        window.testCopy = { asks:0, writes:0, valid:false, allow:false, oldConfirm:window.confirm }
        window.confirm = () => { testCopy.asks++; return testCopy.allow }
        Object.defineProperty(navigator, 'clipboard', {configurable:true, value:{writeText(value) {
            testCopy.writes++
            testCopy.valid = value === location.origin + location.pathname + '#' + ${JSON.stringify(code)}
        }}})
        document.querySelector('#travel').showModal = undefined
        document.querySelector('#travel').close = undefined
    `)
    await invite()
    await expect("!document.querySelector('#transfer-panel').hidden && document.querySelector('#connect-panel').hidden && " + entry)
    await open()
    await expect("document.querySelector('#landing').inert")
    await show('#travel-list button')
    await expect("!document.querySelector('#travel-card').hidden")
    await close()
    await privateAddress()
    assert(await evaluate('!testCopy.asks && !testCopy.writes'))
    await show('#transfer')
    await expect('testCopy.asks === 1 && !testCopy.writes')
    await evaluate('testCopy.allow = true')
    await show('#transfer')
    await expect('testCopy.asks === 2 && testCopy.writes === 1 && testCopy.valid')
    await privateAddress()
    await evaluate(`
        window.confirm = testCopy.oldConfirm
        delete window.testCopy
        delete navigator.bluetooth
        delete navigator.clipboard
        delete document.querySelector('#travel').showModal
        delete document.querySelector('#travel').close
    `)
    await invite()
    await expect("!document.querySelector('#connect-panel').hidden && document.querySelector('#transfer-panel').hidden")
    await privateAddress()
    await open()
    await close()
    await evaluate("window.scrollTo(0,0)")
    console.log('PASS offline travel UI, ' + total + ' rendered pairs, swap, RTL, large print, no Bluetooth, download, invitation privacy and copy consent')
}
