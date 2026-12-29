// Offline reference only. The two selectors below never change the Bluetooth session.
import { phrases, extraNames } from './phrases.js'
import { LANGS, NAMES } from '../ble.js'

const labels = {
    en: ['Travel phrases', 'Tap a phrase to enlarge it. Nothing is sent.', 'I speak', 'Show in', 'Swap languages', 'All phrases', 'Close'],
    'zh-Hans': ['旅行短句', '点按放大，短句不会发送。', '我用', '出示为', '交换语言', '全部短句', '关闭'],
    'zh-Hant': ['旅行短句', '點一下放大，短句不會送出。', '我使用', '顯示為', '交換語言', '全部短句', '關閉'],
    ja: ['旅のフレーズ', 'タップで拡大。送信されません。', '使う言語', '見せる言語', '言語を入れ替える', '一覧に戻る', '閉じる'],
    ko: ['여행 표현', '누르면 확대됩니다. 전송되지 않습니다.', '내 언어', '보여 줄 언어', '언어 바꾸기', '모든 문장', '닫기'],
    es: ['Frases de viaje', 'Toca para ampliar. No se envía nada.', 'Hablo', 'Mostrar en', 'Intercambiar idiomas', 'Todas las frases', 'Cerrar'],
    fr: ['Phrases de voyage', 'Touchez pour agrandir. Aucun envoi.', 'Je parle', 'Afficher en', 'Inverser les langues', 'Toutes les phrases', 'Fermer'],
    pt: ['Frases de viagem', 'Toque para ampliar. Nada será enviado.', 'Eu falo', 'Mostrar em', 'Trocar idiomas', 'Todas as frases', 'Fechar'],
    de: ['Reisesätze', 'Zum Vergrößern antippen. Kein Versand.', 'Ich spreche', 'Anzeigen auf', 'Sprachen tauschen', 'Alle Sätze', 'Schließen'],
    ru: ['Фразы в поездке', 'Нажмите, чтобы увеличить. Без отправки.', 'Мой язык', 'Показать на', 'Поменять языки', 'Все фразы', 'Закрыть'],
    id: ['Frasa perjalanan', 'Ketuk untuk memperbesar. Tidak dikirim.', 'Bahasa saya', 'Tampilkan dalam', 'Tukar bahasa', 'Semua frasa', 'Tutup'],
    ar: ['عبارات السفر', 'اضغط للتكبير. لا يتم إرسال شيء.', 'أتحدث', 'العرض بلغة', 'تبديل اللغتين', 'كل العبارات', 'إغلاق']
}

const get = id => document.getElementById('travel-' + id)
const book = document.getElementById('travel')
const ui = document.getElementById('ui-language')
const chat = document.getElementById('chat-language')
const from = get('from')
const to = get('to')
const list = get('list')
const tags = Object.keys(phrases)
const name = tag => NAMES[LANGS.indexOf(tag)] || extraNames[tag] || tag
let lastChoice, source, target, selected

function localize() {
    const [title, note, mine, theirs, flip, all, close] = labels[ui.value] || labels.en
    get('open').querySelector('span').textContent = title
    get('title').textContent = title
    get('note').textContent = note
    get('back').querySelector('span').textContent = all
    get('close').setAttribute('aria-label', close)
    get('swap').setAttribute('aria-label', flip)
    for (const [picker, label] of [[from, mine], [to, theirs]]) {
        picker.setAttribute('aria-label', label)
        picker.parentNode.querySelector('span').textContent = label
    }
}

// Each row uses a single index in the two immutable language lists. No free-form input.
function pair(a, b) {
    source = from.value = a
    target = to.value = b
    for (const picker of [from, to]) {
        const label = picker.parentNode.querySelector('bdi')
        label.lang = picker.value
        label.textContent = name(picker.value)
    }
    list.textContent = ''
    phrases[source].forEach((line, index) => {
        const item = document.createElement('button')
        item.type = 'button'
        for (const tag of [source, target]) {
            const span = document.createElement('bdi')
            span.textContent = phrases[tag][index]
            span.lang = tag
            item.appendChild(span)
        }
        item.addEventListener('click', () => {
            selected = item
            get('target-name').textContent = name(target)
            get('target-line').lang = target
            get('target-line').textContent = phrases[target][index]
            get('source-line').lang = source
            get('source-line').textContent = line
            get('choose').hidden = true
            get('card').hidden = false
            get('card').scrollTop = 0
            get('back').focus()
        })
        list.appendChild(item)
    })
    list.scrollTop = 0
}
function back() {
    get('card').hidden = true
    get('choose').hidden = false
    if (selected && selected.isConnected) selected.focus()
    selected = null
}
function open() {
    // Outside an invitation there is no chat-language selector. Use the
    // language the visitor actually chose on this page to open the phrasebook.
    const choice = document.getElementById('connect-panel').hidden ? ui.value : chat.value
    if (!source || lastChoice !== choice) {
        lastChoice = choice
        const initial = [lastChoice, ui.value, 'en'].find(tag => tags.includes(tag))
        pair(initial, initial === 'en' ? 'zh-Hans' : 'en')
    }
    back()
    if (book.showModal) book.showModal()
    else {
        book.setAttribute('open', '')
        document.getElementById('landing').setAttribute('inert', '')
        get('close').focus()
    }
    document.body.classList.add('reading')
}
function cleanup() {
    document.body.classList.remove('reading')
    document.getElementById('landing').removeAttribute('inert')
    selected = null
}
function close() {
    if (!book.hasAttribute('open')) return
    if (book.close) book.close()
    else {
        book.removeAttribute('open')
        get('open').focus()
    }
    cleanup()
}

// Only enable the optional control once the local data has loaded.
for (const tag of tags) {
    from.add(new Option(name(tag), tag))
    to.add(new Option(name(tag), tag))
}
localize()
ui.addEventListener('change', localize)
from.addEventListener('change', () => pair(from.value, from.value === target ? source : target))
to.addEventListener('change', () => pair(to.value === source ? target : source, to.value))
get('swap').addEventListener('click', () => pair(target, source))
get('open').addEventListener('click', open)
get('back').addEventListener('click', back)
get('close').addEventListener('click', close)
book.addEventListener('close', cleanup)
book.addEventListener('cancel', event => {
    if (!get('card').hidden) {
        event.preventDefault()
        back()
    }
})
window.addEventListener('pagehide', close)
window.addEventListener('hashchange', close)
get('open').hidden = false
