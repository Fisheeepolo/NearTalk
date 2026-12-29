// Only the reviewed textarea joins the existing TEXT send path. The speech
// controller cannot send, access the BLE session or see the invitation.
const el = id => document.getElementById(id)
const field = el('message')
const button = el('voice-button')
const cancel = el('voice-cancel')
const pack = el('voice-pack')
const progress = el('pack-progress')
const clock = el('voice-time')
const limit = 15
const stopTracks = stream => stream?.getTracks().forEach(track => track.stop())

export function dictation(changed) {
    let worker, supported, prepared, open, words, lang, traditional, phase = 'idle', notice = ''
    let sequence = 0, timer, ticker, capture
    const active = id => open && sequence === id
    const recording = () => ['asking','recording','decoding'].includes(phase)
    const busy = () => recording() || ['checking','downloading'].includes(phase)
    function render() {
        if (!open) return
        const draft = phase === 'draft' && !!field.value
        const showButton = phase === 'recording' || (!field.value && !busy())
        button.hidden = !showButton
        button.setAttribute('aria-pressed', String(phase === 'recording'))
        button.querySelector('span').textContent = phase === 'recording' ? words.voiceStop : words.dictate
        cancel.hidden = !busy() && !draft
        cancel.textContent = draft ? words.voiceDiscard : words.cancel
        progress.hidden = phase !== 'downloading'
        clock.hidden = phase !== 'recording'
        el('voice-status').textContent = notice
        el('voice-feedback').hidden = !notice && cancel.hidden
        el('dictation').hidden = !showButton && !notice && cancel.hidden
        field.readOnly = recording()
        changed()
    }
    function transition(next, message = '') {
        phase = next
        notice = message
        render()
    }
    function release() {
        clearInterval(ticker)
        clearTimeout(timer)
        if (!capture) return
        const {stream, recorder, chunks} = capture
        capture = undefined
        chunks.length = 0
        if (recorder) {
            recorder.onstop = recorder.onerror = recorder.ondataavailable = null
            if (recorder.state !== 'inactive') {
                try { recorder.stop() } catch (_) {}
            }
        }
        stopTracks(stream)
    }
    function abort(message = '') {
        const id = sequence++
        if (busy()) worker?.postMessage({type:'cancel', id})
        release()
        if (pack.open) pack.close()
        transition('idle', message)
    }
    function close(force = false) {
        // While navigating between the invite and the phrasebook/download
        // screen, keep only a never-used worker that holds public code.
        if (!open && !force) return
        open = false
        abort()
        worker?.terminate()
        worker = supported = prepared = undefined
        el('dictation').hidden = true
        el('voice-status').textContent = clock.textContent = ''
        field.readOnly = false
    }
    function broken() {
        supported = prepared = false
        worker?.terminate()
        worker = undefined
        if (open && busy()) abort(words.voiceUnsupported)
    }
    function warm() {
        // Load the small JS worker while the invitation page is online. Static
        // weights, WebAssembly and microphone access all wait for user action.
        if (worker || !navigator.mediaDevices?.getUserMedia || !window.MediaRecorder ||
            !window.OfflineAudioContext || !window.Worker || !pack.showModal) {
            if (!worker) supported = false
            return
        }
        try {
            const instance = worker = new Worker(new URL('./voice/worker.js', import.meta.url))
            instance.onerror = () => { if (instance === worker) broken() }
            instance.onmessage = e => { if (instance === worker) receive(e.data) }
        } catch (_) { broken() }
    }
    function start(strings, language) {
        words = strings
        lang = language.startsWith('zh-') ? 'zh' : language
        traditional = language === 'zh-Hant'
        open = true
        el('voice-title').textContent = words.voiceHeading
        el('voice-get').textContent = words.voiceGet
        el('voice-later').textContent = words.cancel
        progress.setAttribute('aria-label', words.voiceLoad)
        transition('idle')
    }
    function prepare(download) {
        if (!open || !worker || supported === false) return abort(words.voiceUnsupported)
        const id = ++sequence
        progress.value = 0
        transition(download ? 'downloading' : 'checking', download ? words.voiceLoad : words.voiceInit)
        clearTimeout(timer)
        timer = setTimeout(() => {
            if (active(id)) abort(download ? words.voiceNetwork : words.voiceError)
        }, download ? 180000 : 30000)
        worker.postMessage({type:'prepare', id, download})
    }
    function receive(event) {
        if (event.type === 'boot') {
            supported = event.supported
            if (!supported) broken()
            return
        }
        if (!active(event.id)) return
        if (event.type === 'progress') {
            progress.value = event.progress
            return
        }
        if (event.type === 'loading') {
            notice = words.voiceInit
            render()
            return
        }
        clearTimeout(timer)
        switch (event.type) {
            case 'needed':
                transition('idle')
                if (field.value || document.hidden) return
                el('voice-intro').textContent = words.voiceIntro.replace('{size}', event.size)
                pack.showModal()
                break
            case 'ready':
                prepared = true
                // After a fresh download require another tap. Never start
                // listening by surprise when a slow download finally completes.
                if (phase === 'checking' && !document.hidden && !field.value) return listen()
                transition('idle', field.value ? '' : event.persistent ? words.voiceReady : words.voiceCache)
                break
            case 'draft':
                if (phase !== 'decoding' || field.value || document.hidden) return abort()
                field.value = event.text
                transition('draft', words.voiceCheck)
                break
            case 'error':
                if (event.reload) prepared = false
                abort(words[event.error] || words.voiceError)
                break
        }
    }
    async function listen() {
        if (!open || !prepared || document.hidden || field.value || !worker) return
        const id = ++sequence
        transition('asking', words.voiceAllow)
        let stream
        try {
            stream = await navigator.mediaDevices.getUserMedia({
                audio:{channelCount:1, echoCancellation:true, noiseSuppression:true}, video:false
            })
            if (!active(id) || document.hidden) {
                stopTracks(stream)
                if (active(id)) abort()
                return
            }
            const chunks = []
            const recorder = new MediaRecorder(stream, {audioBitsPerSecond:48000})
            capture = {recorder, stream, chunks}
            const failed = () => { if (active(id)) abort(words.voiceMic) }
            stream.getAudioTracks().forEach(track => { track.onended = failed })
            recorder.onerror = failed
            recorder.ondataavailable = event => {
                if (active(id) && event.data.size) chunks.push(event.data)
            }
            recorder.onstop = () => {
                if (!active(id)) return
                if (phase !== 'decoding') return failed()
                const blob = new Blob(chunks, {type:recorder.mimeType})
                release()
                decode(id, blob)
            }
            recorder.start()
            const started = performance.now()
            const tick = () => {
                const left = Math.max(0, limit - Math.floor((performance.now() - started) / 1000))
                clock.textContent = '0:' + String(left).padStart(2, '0')
            }
            tick()
            ticker = setInterval(tick, 250)
            timer = setTimeout(stop, limit * 1000)
            transition('recording', words.voiceRecording)
        } catch (error) {
            stopTracks(stream)
            if (!active(id)) return
            abort(['NotAllowedError','SecurityError'].includes(error.name) ? words.voiceDenied : words.voiceMic)
        }
    }
    function stop() {
        if (phase !== 'recording' || !capture) return
        clearTimeout(timer)
        clearInterval(ticker)
        transition('decoding', words.voiceTranscribe)
        const id = sequence
        timer = setTimeout(() => { if (active(id)) abort(words.voiceMic) }, 5000)
        try {
            capture.recorder.stop()
            stopTracks(capture.stream)
        } catch (_) { abort(words.voiceMic) }
    }
    async function decode(id, blob) {
        if (!blob.size) return abort(words.voiceQuiet)
        timer = setTimeout(() => { if (active(id)) abort(words.voiceError) }, 75000)
        try {
            const decoder = new OfflineAudioContext(1, 1, 16000)
            const buffer = await decoder.decodeAudioData(await blob.arrayBuffer())
            if (!active(id)) return
            if (document.hidden) return abort()
            const pcm = buffer.getChannelData(0).slice(0, 16000 * limit)
            worker.postMessage({type:'decode', id, pcm, lang, traditional}, [pcm.buffer])
        } catch (_) { if (active(id)) abort(words.voiceError) }
    }
    button.addEventListener('click', () => {
        if (!open) return
        if (phase === 'recording') return stop()
        if (busy() || field.value) return
        if (['eo','ga'].includes(lang)) return abort(words.voiceLanguage)
        if (supported === false) return abort(words.voiceUnsupported)
        if (prepared) listen()
        else prepare(false)
    })
    cancel.addEventListener('click', () => {
        if (phase === 'draft') field.value = ''
        abort()
    })
    el('voice-get').addEventListener('click', () => {
        if (!open || !pack.open) return
        pack.close()
        prepare(true)
    })
    el('voice-later').addEventListener('click', () => pack.close())
    function interrupt() {
        if (recording() || phase === 'checking' || pack.open) abort()
    }
    document.addEventListener('visibilitychange', () => { if (document.hidden) interrupt() })
    window.addEventListener('blur', () => { if (phase === 'recording') abort() })
    function edit() {
        if (!open) return
        if (phase === 'checking' || recording() || (!busy() && (phase !== 'draft' || !field.value))) abort()
        else render()
    }
    function submitted() {
        const wasVoice = phase === 'draft'
        edit()
        // Avoid popping up the software keyboard after every spoken message.
        if (wasVoice) button.focus({preventScroll:true})
        else field.focus()
    }
    return {warm, start, close, interrupt, edit, submitted}
}
