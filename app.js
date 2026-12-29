import { connect, supported, validInvite, LANGS, NAMES } from './ble.js'
import { languages } from './assets/locales.js'

const byId = id => document.getElementById(id)
const set = (id, text) => { byId(id).textContent = text }
const show = (id, yes) => { byId(id).hidden = !yes }
const inside = (id, text) => { byId(id).querySelector('span').textContent = text }
const named = tag => NAMES[LANGS.indexOf(tag)] || tag
const picker = byId('chat-language')
const ui = byId('ui-language')
const field = byId('message')
const list = byId('messages')
const transcript = byId('transcript')
const confirmation = byId('confirmation')
const about = byId('about')
const waiting = new Map()
const pending = new Map()

let raw = '', view, timer, operation, session, peer, rank, controller
let epoch = 0
let text
function choose(tags) {
    for (const locale of navigator.languages || [navigator.language]) {
        const id = locale.toLowerCase()
        let tag = id.split('-')[0]
        if (tag === 'zh') tag = /-(hant|tw|hk|mo)(-|$)/.test(id) ? 'zh-Hant' : 'zh-Hans'
        else if (tag === 'fil') tag = 'tl'
        else if (tag === 'nb' || tag === 'nn') tag = 'no'
        else if (tag === 'in') tag = 'id'
        else if (tag === 'iw') tag = 'he'
        if (tags.includes(tag)) return tag
    }
    return 'en'
}
function fill(select, tags) {
    for (const tag of tags) select.add(new Option(named(tag), tag))
    select.value = choose(tags)
}
function feedback(message = '', problem = false) {
    set('feedback', message)
    byId('feedback').classList.toggle('problem', problem)
    show('feedback', Boolean(message))
}
function display(next, message = '') {
    view = next
    const join = view === 'guest'
    const transfer = view === 'unsupported'
    const download = view === 'download'
    const busy = join && Boolean(operation)
    const compact = join || transfer
    const detail = { guest: 'invite', download: 'choose', unsupported: 'switch', missing: 'scan',
                     expired: 'fresh', left: 'left', lost: 'lost', finished: 'finished' }[view]
    set('title', text[['left', 'lost', 'finished'].includes(view) ? 'ended' : view])
    set('lead', text[detail])
    document.documentElement.dir = ui.value === 'ar' ? 'rtl' : 'ltr'
    document.title = 'NearTalk · ' + byId('title').textContent
    set('ui-label', named(ui.value))
    ui.setAttribute('aria-label', text.ui)
    ui.disabled = busy
    ui.parentNode.hidden = false
    set('lang-caption', text.language)
    set('lang-label', named(picker.value))
    picker.setAttribute('aria-label', text.language)
    picker.disabled = busy
    inside('connect', text.connect)
    inside('transfer', text.transfer)
    set('privacy', text.privacy)
    set('cancel', text.cancel)
    show('connect-panel', join)
    show('connect', !busy)
    show('cancel', busy)
    show('transfer-panel', transfer)
    show('alternatives', !busy)
    byId('alternatives').classList.toggle('compact', compact)
    set('one-phone', text.onePhone)
    show('one-phone', !download)
    set('standard-note', text.standardNote)
    set('full-note', text.fullNote)
    for (const id of ['standard-note', 'full-note', 'full']) show(id, download)
    inside('install', text.install)
    inside('full', text.full)
    show('privacy-note', true)
    inside('privacy-note', download ? text.installNote : text.data)
    feedback(message, true)
    document.body.classList.remove('chat')
    show('room', false)
    show('landing', true)
}
function clearInvitation() {
    raw = ''
    clearTimeout(timer)
}
function reset() {
    epoch++
    clearInvitation()
    if (confirmation.open) confirmation.close()
    if (about.open) about.close()
    for (const id of ['my-language','their-language','capability']) set(id, '')
    const active = session
    session = operation = undefined
    if (active) active.close()
    else if (controller) controller.abort()
    controller = peer = rank = undefined
    pending.clear()
    waiting.clear()
    field.value = ''
    list.textContent = ''
    set('compose-status', '')
}
function route() {
    const hash = location.hash.slice(1)
    const download = hash === 'download'
    const clean = location.pathname + (download ? '#download' : '')
    if (location.search || (hash && !download)) {
        try { history.replaceState(null, '', clean) }
        catch (_) {
            // Do not keep an invitation in the visible address or the back stack.
            location.replace(clean)
            return
        }
    }
    if (!text) {
        fill(ui, Object.keys(languages))
        fill(picker, LANGS)
        text = languages[ui.value]
        document.documentElement.lang = ui.value
    }
    reset()
    if (download) return display('download')
    if (hash.length <= 256) {
        try { raw = decodeURIComponent(hash) } catch (_) {}
    }
    if (!validInvite(raw) || window.self !== window.top) {
        clearInvitation()
        return display(hash ? 'expired' : 'missing')
    }
    timer = setTimeout(() => {
        if (session || operation === 'handshake') return
        reset()
        display('expired')
    }, 90000)
    display(supported() ? 'guest' : 'unsupported')
}
async function transfer() {
    if (!raw || !window.confirm(text.confirmCopy)) return
    const attempt = epoch
    try {
        // Never auto-copy, put the invitation in a query, or add it to a share sheet.
        const link = location.origin + location.pathname + '#' + raw
        if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
            await navigator.clipboard.writeText(link)
        } else {
            // A few embedded browsers only expose the legacy copy event.
            // Supply the link only to that event, never to an input field or DOM attribute.
            let copied = false
            function provide(event) {
                if (!event.clipboardData) return
                event.preventDefault()
                event.clipboardData.setData('text/plain', link)
                copied = true
            }
            document.addEventListener('copy', provide)
            try {
                if (!document.execCommand('copy') || !copied) throw new Error('Copy unavailable')
            } finally { document.removeEventListener('copy', provide) }
        }
        if (attempt === epoch) feedback(text.copied)
    } catch (_) {
        if (attempt === epoch) feedback(text.copyFail, true)
    }
}

function start() {
    if (operation || !raw || session) return
    const attempt = ++epoch
    operation = 'choosing'
    controller = typeof AbortController === 'function' ? new AbortController() : null
    // Keep the browser's transient user activation: no async step before requestDevice.
    connect(raw, picker.value, event => {
        if (epoch === attempt) receive(event)
    }, controller && controller.signal).then(link => {
        if (attempt !== epoch) return link.close()
        session = link
        operation = controller = undefined
        composer()
    }).catch(error => {
        if (attempt !== epoch) return
        operation = controller = undefined
        switch (error.name) {
            case 'NotSupportedError': display('unsupported'); break
            case 'SecurityError':
            case 'NotAllowedError': display('unsupported', text.denied); break
            case 'NotFoundError':
            case 'AbortError': display('guest', text.cancelled); break
            case 'DataError':
            case 'OperationError':
            case 'TimeoutError': reset(); display('expired'); break
            default: display('guest', text.retry)
        }
    })
}
function cancel() {
    epoch++
    if (controller) controller.abort()
    operation = controller = undefined
    display('guest')
}
function openRoom(event) {
    clearInvitation()
    peer = event.language
    rank = event.rank
    view = 'chat'
    const same = picker.value.replace(/^zh-.+$/, 'zh') === peer.replace(/^zh-.+$/, 'zh')
    document.title = 'NearTalk · ' + text.connected
    set('connected', text.connected)
    set('my-language', named(picker.value))
    set('their-language', named(peer))
    set('capability', rank === 0 ? (same ? text.same : text.noPack) :
        text.capability + (rank === 2 ? ' · OPUS-MT' : ' · ML Kit'))
    byId('info').disabled = !rank
    byId('info').title = rank ? text.about : ''
    show('info-icon', Boolean(rank))
    show('opus-credit', rank === 2)
    set('about-title', text.about)
    set('about-note', text.note)
    inside('conversation-note', text.clear)
    transcript.setAttribute('aria-label', text.messages)
    set('end', text.end)
    set('stay', text.cancel)
    set('leave', text.end)
    set('end-question', text.endQuestion)
    field.lang = picker.value
    field.placeholder = text.input
    field.setAttribute('aria-label', text.input)
    byId('send').setAttribute('aria-label', text.send)
    show('landing', false)
    show('room', true)
    document.body.classList.add('chat')
    transcript.scrollTop = 0
    composer()
}
function receive(e) {
    switch (e.type) {
        case 'stage':
            operation = e.stage
            display('guest')
            feedback(text[operation])
            break
        case 'ready': openRoom(e); break
        case 'text': append(e.id, e.text, false); break
        case 'translation': translate(e); break
        case 'receipt':
            if (pending.has(e.id)) pending.get(e.id).textContent = text.delivered
            pending.delete(e.id)
            composer()
            break
        case 'close':
            reset()
            display(e.reason === 'local' ? 'finished' : e.reason === 'left' ? 'left' : 'lost')
            break
    }
}

function child(parent, tag, name, value = '') {
    const item = document.createElement(tag)
    item.className = name
    item.textContent = value
    parent.appendChild(item)
    return item
}
function nearBottom() {
    return transcript.scrollHeight - transcript.scrollTop - transcript.clientHeight < 60
}
function bottom() { transcript.scrollTop = transcript.scrollHeight }
function append(id, value, mine) {
    const scroll = mine || nearBottom()
    const row = child(list, 'article', mine ? 'row mine' : 'row')
    const bubble = child(row, 'div', 'bubble')
    const original = child(bubble, 'p', '', value)
    original.lang = mine ? picker.value : peer
    original.dir = 'auto'
    if (mine) pending.set(id, child(row, 'small', 'delivery', text.sending))
    else if (rank) {
        waiting.set(id, { original, bubble, status: child(bubble, 'small', 'delivery', text.translating) })
        row.dataset.translation = String(id)
    }
    if (list.childElementCount > 150) {
        const old = list.firstElementChild
        if (old.dataset.translation) waiting.delete(Number(old.dataset.translation))
        old.remove()
    }
    if (scroll) bottom()
}
function translate(e) {
    const row = waiting.get(e.id)
    if (!row) return
    waiting.delete(e.id)
    const scroll = nearBottom()
    const { bubble, original, status } = row
    if (!e.text) status.textContent = text.unavailable
    else {
        status.remove()
        original.className = 'original'
        const translated = child(bubble, 'p', 'translated', e.text)
        translated.lang = picker.value
        translated.dir = 'auto'
        bubble.insertBefore(translated, original)
        if (e.opus) child(bubble, 'small', 'source', 'OPUS-MT · Helsinki-NLP')
        else {
            const link = child(bubble, 'a', 'badge')
            link.href = 'https://translate.google.com/'
            link.rel = 'noreferrer noopener'
            link.target = '_blank'
            const image = byId('badge').cloneNode()
            image.removeAttribute('id')
            image.hidden = false
            link.appendChild(image)
        }
        const src = original.textContent
        if (/^excuse\s+me[.!?\s。！？…]*$/i.test(src.trim())) child(bubble, 'small', 'note', text.ambiguous)
        else if (/傻[逼比]|你有病吧|\b(idiot|asshole|dumbass|dickhead)\b/i.test(src + ' ' + e.text)) {
            child(bubble, 'small', 'note', text.tone)
        } else if (/[¥$€£元]|\b(?:cny|usd|eur|gbp|dollars?|yuan|rmb)\b/i.test(src + ' ' + e.text)) {
            child(bubble, 'small', 'note', text.check)
        }
    }
    if (scroll) bottom()
}
function composer(problem = '') {
    const value = field.value.trim()
    const count = new TextEncoder().encode(value).length
    if (count > 600) problem = text.length
    else if (pending.size >= 4) problem = text.wait
    byId('send').disabled = !session || !value || count > 600 || pending.size >= 4
    byId('compose-status').classList.toggle('problem', Boolean(problem))
    show('compose-status', Boolean(problem) || count >= 480)
    set('compose-status', problem || (count + ' / 600 B'))
}
function submit() {
    if (!session || byId('send').disabled) return
    const value = field.value.trim()
    let id
    try { id = session.send(value) }
    catch (error) {
        if (error.name === 'QuotaExceededError') return composer(text.wait)
        if (error.name === 'DataError') return composer(text.length)
        reset()
        display('lost')
        return
    }
    field.value = ''
    append(id, value, true)
    composer()
    field.focus()
}
function leave() {
    reset()
    display('finished')
}
function boot() {
    route()
    ui.addEventListener('change', () => {
        text = languages[ui.value]
        document.documentElement.lang = ui.value
        display(view)
    })
    picker.addEventListener('change', () => set('lang-label', named(picker.value)))
    byId('transfer').addEventListener('click', transfer)
    byId('connect').addEventListener('click', start)
    byId('cancel').addEventListener('click', cancel)
    field.addEventListener('input', () => composer())
    field.addEventListener('keydown', event => {
        if (event.key === 'Enter' && !event.isComposing && !event.shiftKey && event.keyCode !== 229) {
            event.preventDefault()
            submit()
        }
    })
    byId('compose').addEventListener('submit', event => { event.preventDefault(); submit() })
    byId('info').addEventListener('click', () => {
        if (about.showModal) about.showModal()
        else window.alert(about.innerText || text.note)
    })
    byId('close-info').addEventListener('click', () => about.close())
    byId('end').addEventListener('click', () => {
        if (confirmation.showModal) confirmation.showModal()
        else if (window.confirm(text.endQuestion)) leave()
    })
    byId('stay').addEventListener('click', () => confirmation.close())
    byId('leave').addEventListener('click', leave)
    window.addEventListener('hashchange', route)
    window.addEventListener('pagehide', () => {
        reset()
        display(view === 'download' ? 'download' : 'finished')
    })
    window.addEventListener('pageshow', event => { if (event.persisted) route() })
    window.addEventListener('resize', () => {
        if (session && document.activeElement === field) bottom()
    })
}
boot()
