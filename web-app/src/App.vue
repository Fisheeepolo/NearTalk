<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  HISTORY_LIMIT,
  LANGS,
  ONLINE_TRANSLATION_LANGS,
  languageName,
  missingDetails,
  modelCode,
  safetyWarning,
} from './protocol/constants'
import {
  bleSupported,
  parseInvite,
  relaySupported,
  type ParsedInvite,
} from './protocol/invite'
import type { ChatSession, SessionEvent } from './protocol/nt3'
import { openSession } from './protocol/session'
import { fetchCapabilities, resolveApiBase, resolveRelayWsUrl, translateOnline } from './services/api'
import { createVoiceController } from './services/voice'
import { locales, RTL_LANGS, UI_LANGS, type UiLang } from './i18n/locales'
import LandingView, { type LandingViewMode } from './components/LandingView.vue'
import ChatView, { type ChatMessageItem } from './components/ChatView.vue'
import LargeDisplayModal from './components/LargeDisplayModal.vue'
import PhraseBookModal from './components/PhraseBookModal.vue'
import DetailsModal from './components/DetailsModal.vue'

function detectUiLang(): UiLang {
  for (const locale of navigator.languages || [navigator.language || 'en']) {
    const id = locale.toLowerCase()
    let tag = id.split('-')[0]
    if (tag === 'zh') tag = /-(hant|tw|hk|mo)(-|$)/.test(id) ? 'zh-Hant' : 'zh-Hans'
    else if (tag === 'in') tag = 'id'
    if ((UI_LANGS as readonly string[]).includes(tag)) return tag as UiLang
  }
  return 'en'
}

function detectChatLang(): string {
  for (const locale of navigator.languages || [navigator.language || 'en']) {
    const id = locale.toLowerCase()
    let tag = id.split('-')[0]
    if (tag === 'zh') tag = /-(hant|tw|hk|mo)(-|$)/.test(id) ? 'zh-Hant' : 'zh-Hans'
    else if (tag === 'fil') tag = 'tl'
    else if (tag === 'nb' || tag === 'nn') tag = 'no'
    else if (tag === 'in') tag = 'id'
    else if (tag === 'iw') tag = 'he'
    if ((LANGS as readonly string[]).includes(tag)) return tag
  }
  return 'en'
}

const uiLang = ref<UiLang>(detectUiLang())
const chatLang = ref<string>(detectChatLang())
const theme = ref<'light' | 'dark'>(
  window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
)
let nextTheme = theme.value
let themeTransition: ViewTransition | undefined
let themeTimer: number | undefined

function toggleTheme() {
  nextTheme = nextTheme === 'light' ? 'dark' : 'light'
  themeTransition?.skipTransition()
  const root = document.documentElement
  window.clearTimeout(themeTimer)
  root.classList.remove('theme-fade')
  if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) {
    theme.value = nextTheme
    return
  }
  if (document.startViewTransition) {
    // Read the latest choice inside the callback so rapid taps cannot replay a stale change.
    const transition = document.startViewTransition(() => {
      theme.value = nextTheme
      return nextTick()
    })
    themeTransition = transition
    // Skipping an in-flight transition rejects ready, but the update still runs.
    void transition.ready.catch(() => {})
    void transition.finished.then(() => {
      if (themeTransition === transition) themeTransition = undefined
    })
  } else {
    root.classList.add('theme-fade')
    theme.value = nextTheme
    themeTimer = window.setTimeout(() => root.classList.remove('theme-fade'), 240)
  }
}
const t = computed(() => locales[uiLang.value])

watch(
  [uiLang, theme],
  () => {
    document.documentElement.lang = uiLang.value
    document.documentElement.dir = RTL_LANGS.has(uiLang.value) ? 'rtl' : 'ltr'
    document.documentElement.dataset.theme = theme.value
  },
  { immediate: true }
)

const inChat = ref(false)
const landingMode = ref<LandingViewMode>('missing')
const busyStage = ref('')
const feedback = ref('')
const feedbackProblem = ref(false)
const onlineTransEnabled = ref(true)
const onlineTransTimedOut = ref(false)
const serverOnline = ref<boolean | null>(null)

const transport = ref<'ble' | 'relay'>('relay')
const peerLang = ref('zh-Hans')
const hostRank = ref(0)
const disconnected = ref(false)
const disconnectReason = ref('')
const draft = ref('')
const messages = ref<ChatMessageItem[]>([])
const pendingIds = reactive(new Set<number>())

// Modals
const showPhrases = ref(false)
const showDetails = ref(false)
const showEndConfirm = ref(false)
const largeDisplay = reactive({
  open: false,
  primary: '',
  secondary: '',
  langLabel: '',
})

let currentInvite: ParsedInvite | null = null
let inviteExpireTimer: ReturnType<typeof setTimeout> | null = null
let session: ChatSession | null = null
let serviceToken = ''
let connectAbort: AbortController | null = null
let epoch = 0
let transSeq = 0
const transAborts = new Map<string, AbortController>()
const hostWaitTimers = new Map<number, ReturnType<typeof setTimeout>>()

const voice = createVoiceController({
  getDraft: () => draft.value,
  setDraft: (v) => {
    draft.value = v
  },
})

function clearInvite() {
  currentInvite = null
  if (inviteExpireTimer) {
    clearTimeout(inviteExpireTimer)
    inviteExpireTimer = null
  }
}

function abortAllTranslations() {
  for (const ctrl of transAborts.values()) ctrl.abort()
  transAborts.clear()
  for (const timer of hostWaitTimers.values()) clearTimeout(timer)
  hostWaitTimers.clear()
}

function resetAll() {
  epoch++
  clearInvite()
  abortAllTranslations()
  voice.close()
  if (connectAbort) {
    connectAbort.abort()
    connectAbort = null
  }
  const active = session
  session = null
  serviceToken = ''
  if (active) active.close()
  inChat.value = false
  busyStage.value = ''
  disconnected.value = false
  disconnectReason.value = ''
  onlineTransTimedOut.value = false
  pendingIds.clear()
  messages.value = []
  draft.value = ''
  returnFocus = null
  showEndConfirm.value = false
  showDetails.value = false
  showPhrases.value = false
  Object.assign(largeDisplay, { open: false, primary: '', secondary: '', langLabel: '' })
}

function showLanding(mode: LandingViewMode, msg = '', problem = false) {
  landingMode.value = mode
  feedback.value = msg
  feedbackProblem.value = problem
  inChat.value = false
}

function routeFromHash() {
  const hash = location.hash.slice(1)
  const isDownload = hash === 'download'
  const cleanUrl = location.pathname + (isDownload ? '#download' : '')
  if (location.search || (hash && !isDownload)) {
    try {
      history.replaceState(null, '', cleanUrl)
    } catch {
      location.replace(cleanUrl)
      return
    }
  }
  resetAll()
  if (isDownload) {
    return showLanding('download')
  }
  let decoded = ''
  if (hash.length <= 256) {
    try {
      decoded = decodeURIComponent(hash)
    } catch {
      decoded = ''
    }
  }
  const parsed = parseInvite(decoded)
  if (!parsed || window.self !== window.top) {
    return showLanding(hash ? 'expired' : 'missing')
  }

  currentInvite = parsed
  inviteExpireTimer = setTimeout(() => {
    if (session || busyStage.value === 'handshake') return
    resetAll()
    showLanding('expired', parsed.kind === 'relay' ? t.value.roomExpired : '', true)
  }, 90000)

  if (parsed.kind === 'relay') {
    if (!relaySupported()) {
      return showLanding('unsupported', t.value.serverUnreachable, true)
    }
    voice.warm()
    showLanding('relay')
    void fetchCapabilities(resolveApiBase())
      .then((cap) => {
        serverOnline.value = cap.relay.enabled
        if (!cap.translation.available) {
          onlineTransTimedOut.value = false
        }
      })
      .catch(() => {
        serverOnline.value = false
      })
    return
  }

  const bleOk = bleSupported()
  if (bleOk) voice.warm()
  showLanding(bleOk ? 'guest' : 'unsupported')
}

function startJoin() {
  if (!currentInvite || session || busyStage.value) return
  const invite = currentInvite
  const attempt = ++epoch
  busyStage.value = invite.kind === 'ble' ? 'choosing' : 'connecting'
  feedback.value = invite.kind === 'ble' ? t.value.choosing : t.value.connectingRelay
  feedbackProblem.value = false
  connectAbort = new AbortController()

  const wsUrl = resolveRelayWsUrl(resolveApiBase())
  openSession(
    invite,
    chatLang.value,
    (ev) => {
      if (epoch === attempt) handleSessionEvent(ev, attempt)
    },
    connectAbort.signal,
    wsUrl
  )
    .then((link) => {
      if (attempt !== epoch) {
        link.close()
        return
      }
      session = link
      busyStage.value = ''
      connectAbort = null
    })
    .catch((err: unknown) => {
      if (attempt !== epoch) return
      busyStage.value = ''
      connectAbort = null
      const name = err instanceof Error ? err.name : ''
      if (invite.kind === 'relay') {
        if (name === 'AbortError') {
          showLanding('relay')
        } else if (name === 'ROOM_FULL') {
          resetAll()
          showLanding('expired', t.value.roomFull, true)
        } else if (name === 'ROOM_EXPIRED' || name === 'ROOM_NOT_FOUND' || name === 'INVALID_TICKET') {
          resetAll()
          showLanding('expired', t.value.roomExpired, true)
        } else if (name === 'HOST_NOT_READY') {
          showLanding('relay', t.value.hostNotReady, true)
        } else {
          showLanding('relay', t.value.serverUnreachable, true)
        }
        return
      }
      switch (name) {
        case 'NotSupportedError':
          showLanding('unsupported')
          break
        case 'SecurityError':
        case 'NotAllowedError':
          showLanding('unsupported', t.value.denied, true)
          break
        case 'NotFoundError':
        case 'AbortError':
          showLanding('guest', t.value.cancelled, true)
          break
        case 'DataError':
        case 'OperationError':
        case 'TimeoutError':
          resetAll()
          showLanding('expired')
          break
        default:
          showLanding('guest', t.value.retry, true)
      }
    })
}

function cancelJoin() {
  if (inChat.value || !busyStage.value || !connectAbort) return
  epoch++
  connectAbort?.abort()
  connectAbort = null
  busyStage.value = ''
  feedback.value = ''
  if (currentInvite) {
    showLanding(currentInvite.kind === 'relay' ? 'relay' : 'guest')
  }
}

function handleSessionEvent(ev: SessionEvent, attempt: number) {
  switch (ev.type) {
    case 'stage':
      busyStage.value = ev.stage
      feedback.value =
        ev.stage === 'choosing'
          ? t.value.choosing
          : ev.stage === 'connecting'
            ? currentInvite?.kind === 'relay'
              ? t.value.connectingRelay
              : t.value.connecting
            : t.value.handshake
      feedbackProblem.value = false
      break

    case 'ready':
      clearInvite()
      transport.value = ev.transport
      peerLang.value = ev.language
      hostRank.value = ev.rank
      serviceToken = ev.serviceToken || ''
      disconnected.value = false
      onlineTransTimedOut.value = false
      inChat.value = true
      voice.start(t.value, chatLang.value)
      break

    case 'text':
      onIncomingText(ev.id, ev.text, attempt)
      break

    case 'receipt': {
      pendingIds.delete(ev.id)
      const row = messages.value.find((m) => m.direction === 'out' && m.id === ev.id)
      if (row) row.delivery = 'delivered'
      break
    }

    case 'translation':
      onHostTranslation(ev.id, ev.text, ev.opus)
      break

    case 'close':
      onSessionClosed(ev.reason)
      break
  }
}

function canUseOnlineForPair(): boolean {
  return (
    transport.value === 'relay' &&
    onlineTransEnabled.value &&
    !disconnected.value &&
    Boolean(serviceToken) &&
    ONLINE_TRANSLATION_LANGS.has(peerLang.value) &&
    ONLINE_TRANSLATION_LANGS.has(chatLang.value) &&
    modelCode(peerLang.value) !== modelCode(chatLang.value)
  )
}

function onIncomingText(id: number, text: string, attempt: number) {
  const sameLang = modelCode(peerLang.value) === modelCode(chatLang.value)
  const useOnline = canUseOnlineForPair()
  const expectHost = hostRank.value > 0 && !sameLang
  const item = reactive<ChatMessageItem>({
    key: `${attempt}:in:${id}`,
    id,
    direction: 'in',
    original: text,
    translation: null,
    translationSource: 'none',
    translationState: useOnline || expectHost ? 'translating' : 'idle',
  })
  messages.value.push(item)
  trimHistory()

  if (useOnline) {
    void requestOnlineTranslation(item, attempt)
  } else if (expectHost) {
    const timer = setTimeout(() => {
      hostWaitTimers.delete(id)
      if (item.translationState === 'translating') {
        item.translationState = 'failed'
      }
    }, 35000)
    hostWaitTimers.set(id, timer)
  }
}

async function requestOnlineTranslation(item: ChatMessageItem, attempt: number) {
  if (attempt !== epoch || !canUseOnlineForPair()) return
  const reqId = `w-${attempt}-${item.id}-${++transSeq}`
  const existing = transAborts.get(item.key)
  if (existing) existing.abort()
  const ctrl = new AbortController()
  transAborts.set(item.key, ctrl)
  item.translationState = 'translating'

  try {
    const res = await translateOnline({
      apiBase: resolveApiBase(),
      serviceToken,
      requestId: reqId,
      source: peerLang.value,
      target: chatLang.value,
      text: item.original,
      consent: true,
      timeoutMs: 9000,
      signal: ctrl.signal,
    })
    if (attempt !== epoch || ctrl.signal.aborted || !onlineTransEnabled.value) return
    onlineTransTimedOut.value = false
    applyTranslation(item, res.text, 'online')
  } catch (err) {
    if (attempt !== epoch || ctrl.signal.aborted) return
    onlineTransTimedOut.value = true
    // If host already sent a local fallback translation while we waited, keep it!
    if (item.translation && item.translationSource !== 'none') {
      item.translationState = 'ready'
      return
    }
    // If host has local packs (rank > 0), give host local translation a window before marking failed
    if (hostRank.value > 0) {
      const timer = setTimeout(() => {
        hostWaitTimers.delete(item.id)
        if (item.translationState === 'translating') {
          item.translationState = 'failed'
        }
      }, 15000)
      hostWaitTimers.set(item.id, timer)
    } else {
      item.translationState = 'failed'
    }
  } finally {
    if (transAborts.get(item.key) === ctrl) transAborts.delete(item.key)
  }
}

function onHostTranslation(id: number, text: string | null, opus: boolean) {
  const timer = hostWaitTimers.get(id)
  if (timer) {
    clearTimeout(timer)
    hostWaitTimers.delete(id)
  }
  const item = messages.value.find((m) => m.direction === 'in' && m.id === id)
  if (!item) return
  // Never overwrite an already-succeeded online translation with a late host fallback.
  if (item.translation && item.translationSource === 'online') return
  if (!text) {
    if (item.translationState !== 'ready') {
      item.translationState = 'failed'
    }
    return
  }
  const src =
    transport.value === 'relay'
      ? opus
        ? 'host_opus'
        : 'host_standard'
      : opus
        ? 'opus'
        : 'standard'
  applyTranslation(item, text, src)
}

function applyTranslation(
  item: ChatMessageItem,
  translated: string,
  source: ChatMessageItem['translationSource']
) {
  item.translation = translated
  item.translationSource = source
  item.translationState = 'ready'
  item.missingDetails = missingDetails(item.original, translated)
  item.safetyHint = safetyWarning(item.original, translated)
}

function onSessionClosed(reason: 'local' | 'left' | 'lost' | 'timeout' | 'protocol' | 'error') {
  abortAllTranslations()
  session = null
  serviceToken = ''
  if (reason === 'local') {
    resetAll()
    showLanding('finished')
    return
  }
  if (transport.value === 'relay' && reason !== 'left') {
    // Red-line rule for WSS disconnect: pause sending, keep messages & draft, mark unconfirmed as unknown!
    disconnected.value = true
    disconnectReason.value = reason
    for (const item of messages.value) {
      if (item.direction === 'out' && item.delivery === 'sending') {
        item.delivery = 'unknown'
      } else if (item.translationState === 'translating') {
        item.translationState = 'idle'
      }
    }
    pendingIds.clear()
    return
  }
  resetAll()
  showLanding(reason === 'left' ? 'left' : 'lost')
}

function trimHistory() {
  while (messages.value.length > HISTORY_LIMIT) {
    const removed = messages.value.shift()
    if (removed) {
      transAborts.get(removed.key)?.abort()
      transAborts.delete(removed.key)
    }
  }
}

function sendDraft() {
  if (!session || disconnected.value) return
  const text = draft.value.trim()
  if (!text) return
  let id: number
  try {
    id = session.send(text)
  } catch {
    return
  }
  draft.value = ''
  pendingIds.add(id)
  messages.value.push(
    reactive<ChatMessageItem>({
      key: `${epoch}:out:${id}`,
      id,
      direction: 'out',
      original: text,
      delivery: 'sending',
      translation: null,
      translationSource: 'none',
      translationState: 'idle',
    })
  )
  trimHistory()
  voice.onDraftEdited()
}

function toggleOnlineTranslationInChat() {
  onlineTransEnabled.value = !onlineTransEnabled.value
  if (!onlineTransEnabled.value) {
    // Cancel in-flight online translations so late responses never populate bubbles
    abortAllTranslations()
    onlineTransTimedOut.value = false
    for (const item of messages.value) {
      if (item.direction === 'in' && item.translationState === 'translating') {
        item.translationState = 'idle'
      }
    }
  }
}

function leaveScreen(el: Element) {
  // Keep a scrolled invitation at its current offset while the chat takes its place.
  if (el instanceof HTMLElement) {
    el.style.top = `-${window.scrollY}px`
    el.inert = true
  }
}

const cancelEndButton = ref<HTMLButtonElement>()
const confirmEndButton = ref<HTMLButtonElement>()
let returnFocus: HTMLElement | null = null

function cancelEnd() {
  showEndConfirm.value = false
  const target = returnFocus
  returnFocus = null
  void nextTick(() => target?.focus({ preventScroll: true }))
}

function handleRequestEnd() {
  voice.interrupt()
  if (disconnected.value) {
    resetAll()
    showLanding('finished')
    return
  }
  returnFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null
  showEndConfirm.value = true
  void nextTick(() => cancelEndButton.value?.focus({ preventScroll: true }))
}

function confirmEndChat() {
  showEndConfirm.value = false
  resetAll()
  showLanding('finished')
}

async function copyPrivateLink() {
  if (!currentInvite || !window.confirm(t.value.confirmCopy)) return
  const link = `${location.origin}${location.pathname}#${currentInvite.raw}`
  try {
    await navigator.clipboard.writeText(link)
    feedback.value = t.value.copied
    feedbackProblem.value = false
  } catch {
    feedback.value = t.value.copyFail
    feedbackProblem.value = true
  }
}

function openLargeForMessage(item: ChatMessageItem) {
  largeDisplay.primary = item.translation || item.original
  largeDisplay.secondary = item.translation ? item.original : ''
  largeDisplay.langLabel = languageName(item.translation ? chatLang.value : peerLang.value)
  largeDisplay.open = true
}

function openLargeFromPhrase(payload: { primary: string; secondary: string; langLabel: string }) {
  showPhrases.value = false
  largeDisplay.primary = payload.primary
  largeDisplay.secondary = payload.secondary
  largeDisplay.langLabel = payload.langLabel
  largeDisplay.open = true
}

function onVisibilityChange() {
  if (document.hidden) voice.interrupt()
}

onMounted(() => {
  routeFromHash()
  window.addEventListener('hashchange', routeFromHash)
  document.addEventListener('visibilitychange', onVisibilityChange)
})

onBeforeUnmount(() => {
  themeTransition?.skipTransition()
  window.clearTimeout(themeTimer)
  document.documentElement.classList.remove('theme-fade')
  window.removeEventListener('hashchange', routeFromHash)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  resetAll()
})
</script>

<template>
  <Transition name="screen" @before-leave="leaveScreen">
    <LandingView
      v-if="!inChat"
      :mode="landingMode"
      :ui-lang="uiLang"
      :chat-lang="chatLang"
      :theme="theme"
      :busy-stage="busyStage"
      :feedback="feedback"
      :feedback-problem="feedbackProblem"
      :online-trans-enabled="onlineTransEnabled"
      :server-online="serverOnline"
      :t="t"
      @update:ui-lang="uiLang = $event"
      @update:chat-lang="chatLang = $event"
      @update:online-trans-enabled="onlineTransEnabled = $event"
      @toggle-theme="toggleTheme"
      @connect="startJoin"
      @cancel="cancelJoin"
      @copy-link="copyPrivateLink"
      @open-phrases="showPhrases = true"
      @open-download="showLanding('download')"
    />

    <ChatView
      v-else
      :inert="showEndConfirm"
      :transport="transport"
      :my-lang="chatLang"
      :peer-lang="peerLang"
      :host-rank="hostRank"
      :disconnected="disconnected"
      :disconnect-reason="disconnectReason"
      :online-trans-enabled="onlineTransEnabled"
      :online-trans-timed-out="onlineTransTimedOut"
      :messages="messages"
      :draft="draft"
      :pending-count="pendingIds.size"
      :voice-state="voice.state"
      :theme="theme"
      :t="t"
      @update:draft="draft = $event; voice.onDraftEdited()"
      @send="sendDraft"
      @toggle-online-trans="toggleOnlineTranslationInChat"
      @retry-translation="requestOnlineTranslation($event, epoch)"
      @enlarge="openLargeForMessage"
      @open-details="showDetails = true"
      @open-phrases="showPhrases = true"
      @toggle-theme="toggleTheme"
      @request-end="handleRequestEnd"
      @voice-tap="voice.toggleRecord()"
      @voice-cancel="voice.discardOrCancel()"
      @voice-confirm-download="voice.confirmDownload()"
      @voice-dismiss-download="voice.dismissDownload()"
    />
  </Transition>

  <PhraseBookModal
    :open="showPhrases"
    :initial-from="chatLang"
    :initial-to="inChat ? peerLang : (chatLang === 'en' ? 'zh-Hans' : 'en')"
    :t="t"
    @close="showPhrases = false"
    @select-large="openLargeFromPhrase"
  />

  <LargeDisplayModal
    :open="largeDisplay.open"
    :primary-text="largeDisplay.primary"
    :secondary-text="largeDisplay.secondary"
    :lang-label="largeDisplay.langLabel"
    :t="t"
    @close="largeDisplay.open = false"
  />

  <DetailsModal
    :open="showDetails"
    :transport="transport"
    :my-language-name="languageName(chatLang)"
    :peer-language-name="languageName(peerLang)"
    :online-translation-enabled="onlineTransEnabled"
    :host-rank="hostRank"
    :t="t"
    @close="showDetails = false"
  />

  <Transition name="modal">
    <div v-if="showEndConfirm" class="modal-backdrop" @click.self="cancelEnd" @keydown.esc="cancelEnd">
      <section class="modal-sheet" role="alertdialog" aria-modal="true" aria-labelledby="end-question">
        <div class="modal-head">
          <h2 id="end-question">{{ t.endQuestion }}</h2>
        </div>
        <div class="end-actions">
          <button ref="cancelEndButton" type="button" class="btn-secondary"
            @keydown.tab.prevent="confirmEndButton?.focus()" @click="cancelEnd">{{ t.cancel }}</button>
          <button ref="confirmEndButton" type="button" class="btn-danger" data-testid="confirm-leave-btn"
            @keydown.tab.prevent="cancelEndButton?.focus()" @click="confirmEndChat">{{ t.end }}</button>
        </div>
      </section>
    </div>
  </Transition>
</template>

<style>
/* Only the theme switch uses same-document view transitions. No scale or slide. */
::view-transition-group(root),
::view-transition-old(root),
::view-transition-new(root) {
  animation-duration: 240ms;
  animation-timing-function: cubic-bezier(0.2, 0, 0, 1);
  pointer-events: none;
}
::view-transition { pointer-events: none; }
@media (prefers-reduced-motion: no-preference) {
  html.theme-fade, html.theme-fade :where(body, #app, .shell, .card, .chat-header, .composer, .bubble, select, textarea) {
    transition: background-color 240ms ease, color 240ms ease, border-color 240ms ease;
  }
}
</style>
