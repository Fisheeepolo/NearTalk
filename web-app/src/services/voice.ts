import { reactive } from 'vue'
import type { UiStrings } from '../i18n/locales'

export type VoicePhase =
  | 'idle'
  | 'checking'
  | 'downloading'
  | 'asking'
  | 'recording'
  | 'decoding'
  | 'draft'

export interface VoiceState {
  phase: VoicePhase
  notice: string
  progress: number
  remainingSec: number
  needConfirmSize: string | null
  supported: boolean
  prepared: boolean
}

const MAX_RECORD_SEC = 15

/**
 * Offline browser dictation controller backed by ./voice/worker.js (Whisper Tiny Q5_1).
 * Never sends messages automatically; only populates the editable composer draft.
 */
export function createVoiceController(opts: {
  getDraft: () => string
  setDraft: (value: string) => void
  onDraftReady?: () => void
}) {
  const state = reactive<VoiceState>({
    phase: 'idle',
    notice: '',
    progress: 0,
    remainingSec: MAX_RECORD_SEC,
    needConfirmSize: null,
    supported: true,
    prepared: false,
  })

  let worker: Worker | null = null
  let open = false
  let words: UiStrings | null = null
  let lang = 'en'
  let traditional = false
  let sequence = 0
  let timer: ReturnType<typeof setTimeout> | null = null
  let ticker: ReturnType<typeof setInterval> | null = null
  let capture: { stream: MediaStream; recorder: MediaRecorder; chunks: Blob[] } | null = null

  const active = (id: number) => open && sequence === id
  const isRecording = () => ['asking', 'recording', 'decoding'].includes(state.phase)
  const isBusy = () => isRecording() || ['checking', 'downloading'].includes(state.phase)

  function stopTracks(stream?: MediaStream) {
    stream?.getTracks().forEach((t) => t.stop())
  }

  function releaseCapture() {
    if (ticker) clearInterval(ticker)
    if (timer) clearTimeout(timer)
    ticker = null
    timer = null
    if (!capture) return
    const { stream, recorder, chunks } = capture
    capture = null
    chunks.length = 0
    recorder.onstop = recorder.onerror = recorder.ondataavailable = null
    if (recorder.state !== 'inactive') {
      try {
        recorder.stop()
      } catch {
        // ignore
      }
    }
    stopTracks(stream)
  }

  function transition(next: VoicePhase, message = '') {
    state.phase = next
    state.notice = message
    if (next !== 'idle') state.needConfirmSize = null
  }

  function abort(message = '') {
    const id = sequence++
    if (isBusy()) worker?.postMessage({ type: 'cancel', id })
    releaseCapture()
    state.needConfirmSize = null
    transition('idle', message)
  }

  function broken() {
    state.supported = false
    state.prepared = false
    worker?.terminate()
    worker = null
    if (open && isBusy()) abort(words?.voiceUnsupported || '')
  }

  function warm() {
    if (
      worker ||
      typeof navigator === 'undefined' ||
      !navigator.mediaDevices?.getUserMedia ||
      typeof MediaRecorder === 'undefined' ||
      typeof OfflineAudioContext === 'undefined' ||
      typeof Worker === 'undefined'
    ) {
      if (!worker) state.supported = false
      return
    }
    try {
      const workerUrl = new URL('./voice/worker.js', location.href)
      const instance = (worker = new Worker(workerUrl))
      instance.onerror = () => {
        if (instance === worker) broken()
      }
      instance.onmessage = (e) => {
        if (instance === worker) onWorkerMessage(e.data)
      }
    } catch {
      broken()
    }
  }

  function start(strings: UiStrings, chatLang: string) {
    words = strings
    lang = chatLang.startsWith('zh-') ? 'zh' : chatLang
    traditional = chatLang === 'zh-Hant'
    open = true
    warm()
    transition('idle')
  }

  function updateLanguage(strings: UiStrings, chatLang: string) {
    words = strings
    lang = chatLang.startsWith('zh-') ? 'zh' : chatLang
    traditional = chatLang === 'zh-Hant'
  }

  function prepare(download: boolean) {
    if (!open || !worker || !state.supported) return abort(words?.voiceUnsupported || '')
    const id = ++sequence
    state.progress = 0
    transition(download ? 'downloading' : 'checking', download ? words!.voiceLoad : words!.voiceInit)
    if (timer) clearTimeout(timer)
    timer = setTimeout(() => {
      if (active(id)) abort(download ? words!.voiceNetwork : words!.voiceError)
    }, download ? 180000 : 30000)
    worker.postMessage({ type: 'prepare', id, download })
  }

  function onWorkerMessage(ev: {
    type: string
    id?: number
    supported?: boolean
    progress?: number
    size?: string
    persistent?: boolean
    text?: string
    error?: keyof UiStrings
    reload?: boolean
  }) {
    if (ev.type === 'boot') {
      state.supported = Boolean(ev.supported)
      if (!state.supported) broken()
      return
    }
    if (ev.id === undefined || !active(ev.id)) return
    if (ev.type === 'progress') {
      state.progress = ev.progress ?? 0
      return
    }
    if (ev.type === 'loading') {
      state.notice = words?.voiceInit || ''
      return
    }
    if (timer) clearTimeout(timer)
    switch (ev.type) {
      case 'needed':
        transition('idle')
        if (opts.getDraft() || document.hidden) return
        state.needConfirmSize = ev.size || '34'
        break
      case 'ready':
        state.prepared = true
        if (state.phase === 'checking' && !document.hidden && !opts.getDraft()) {
          void listen()
          return
        }
        transition(
          'idle',
          opts.getDraft() ? '' : ev.persistent ? words!.voiceReady : words!.voiceCache
        )
        break
      case 'draft':
        if (state.phase !== 'decoding' || opts.getDraft() || document.hidden) {
          abort()
          return
        }
        opts.setDraft(ev.text || '')
        transition('draft', words!.voiceCheck)
        opts.onDraftReady?.()
        break
      case 'error':
        if (ev.reload) state.prepared = false
        abort((ev.error && words?.[ev.error]) || words?.voiceError || '')
        break
    }
  }

  async function listen() {
    if (!open || !state.prepared || document.hidden || opts.getDraft() || !worker) return
    const id = ++sequence
    transition('asking', words!.voiceAllow)
    let stream: MediaStream | undefined
    try {
      stream = await navigator.mediaDevices.getUserMedia({
        audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true },
        video: false,
      })
      if (!active(id) || document.hidden) {
        stopTracks(stream)
        if (active(id)) abort()
        return
      }
      const chunks: Blob[] = []
      const recorder = new MediaRecorder(stream, { audioBitsPerSecond: 48000 })
      capture = { stream, recorder, chunks }
      const failed = () => {
        if (active(id)) abort(words!.voiceMic)
      }
      stream.getAudioTracks().forEach((track) => {
        track.onended = failed
      })
      recorder.onerror = failed
      recorder.ondataavailable = (event) => {
        if (active(id) && event.data.size) chunks.push(event.data)
      }
      recorder.onstop = () => {
        if (!active(id)) return
        if (state.phase !== 'decoding') return failed()
        const blob = new Blob(chunks, { type: recorder.mimeType })
        releaseCapture()
        void decode(id, blob)
      }
      recorder.start()
      const startedAt = performance.now()
      const tick = () => {
        state.remainingSec = Math.max(0, MAX_RECORD_SEC - Math.floor((performance.now() - startedAt) / 1000))
      }
      tick()
      ticker = setInterval(tick, 250)
      timer = setTimeout(stopRecording, MAX_RECORD_SEC * 1000)
      transition('recording', words!.voiceRecording)
    } catch (err) {
      stopTracks(stream)
      if (!active(id)) return
      const name = err instanceof Error ? err.name : ''
      abort(['NotAllowedError', 'SecurityError'].includes(name) ? words!.voiceDenied : words!.voiceMic)
    }
  }

  function stopRecording() {
    if (state.phase !== 'recording' || !capture) return
    if (timer) clearTimeout(timer)
    if (ticker) clearInterval(ticker)
    transition('decoding', words!.voiceTranscribe)
    const id = sequence
    timer = setTimeout(() => {
      if (active(id)) abort(words!.voiceMic)
    }, 5000)
    try {
      capture.recorder.stop()
      stopTracks(capture.stream)
    } catch {
      abort(words!.voiceMic)
    }
  }

  async function decode(id: number, blob: Blob) {
    if (!blob.size) return abort(words!.voiceQuiet)
    timer = setTimeout(() => {
      if (active(id)) abort(words!.voiceError)
    }, 75000)
    try {
      const decoder = new OfflineAudioContext(1, 1, 16000)
      const buffer = await decoder.decodeAudioData(await blob.arrayBuffer())
      if (!active(id)) return
      if (document.hidden) return abort()
      const pcm = buffer.getChannelData(0).slice(0, 16000 * MAX_RECORD_SEC)
      worker!.postMessage({ type: 'decode', id, pcm, lang, traditional }, [pcm.buffer])
    } catch {
      if (active(id)) abort(words!.voiceError)
    }
  }

  function toggleRecord() {
    if (!open || !words) return
    if (state.phase === 'recording') {
      stopRecording()
      return
    }
    if (isBusy() || opts.getDraft()) return
    if (['eo', 'ga'].includes(lang)) return abort(words.voiceLanguage)
    if (!state.supported) return abort(words.voiceUnsupported)
    if (state.prepared) void listen()
    else prepare(false)
  }

  function confirmDownload() {
    if (!open) return
    state.needConfirmSize = null
    prepare(true)
  }

  function dismissDownload() {
    state.needConfirmSize = null
  }

  function discardOrCancel() {
    if (state.phase === 'draft') opts.setDraft('')
    abort()
  }

  function onDraftEdited() {
    if (!open) return
    if (state.phase === 'checking' || isRecording()) {
      abort()
    } else if (state.phase === 'draft' && !opts.getDraft()) {
      abort()
    }
  }

  function interrupt() {
    if (isRecording() || state.phase === 'checking' || state.needConfirmSize) abort()
  }

  function close() {
    open = false
    abort()
    worker?.terminate()
    worker = null
    state.prepared = false
  }

  return {
    state,
    warm,
    start,
    updateLanguage,
    toggleRecord,
    confirmDownload,
    dismissDownload,
    discardOrCancel,
    onDraftEdited,
    interrupt,
    close,
  }
}
