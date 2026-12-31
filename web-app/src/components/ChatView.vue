<script setup lang="ts">
import ThemeIcon from './ThemeIcon.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { MAX_TEXT_BYTES, hasText, languageName, utf8Bytes } from '../protocol/constants'
import type { UiStrings } from '../i18n/locales'
import type { VoiceState } from '../services/voice'

export type TranslationSource = 'none' | 'online' | 'opus' | 'standard' | 'host_opus' | 'host_standard'

export interface ChatMessageItem {
  key: string
  id: number
  direction: 'out' | 'in'
  original: string
  delivery?: 'sending' | 'delivered' | 'unknown'
  translation: string | null
  translationSource: TranslationSource
  translationState: 'idle' | 'translating' | 'ready' | 'failed'
  missingDetails?: string
  safetyHint?: 'none' | 'ambiguous' | 'tone' | 'currency'
}

const props = defineProps<{
  transport: 'ble' | 'relay'
  myLang: string
  peerLang: string
  hostRank: number
  disconnected: boolean
  disconnectReason: string
  onlineTransEnabled: boolean
  onlineTransTimedOut: boolean
  messages: ChatMessageItem[]
  draft: string
  pendingCount: number
  voiceState: VoiceState
  theme: 'light' | 'dark'
  t: UiStrings
}>()

const emit = defineEmits<{
  (e: 'update:draft', value: string): void
  (e: 'send'): void
  (e: 'toggleOnlineTrans'): void
  (e: 'retryTranslation', item: ChatMessageItem): void
  (e: 'enlarge', item: ChatMessageItem): void
  (e: 'openDetails'): void
  (e: 'openPhrases'): void
  (e: 'toggleTheme'): void
  (e: 'requestEnd'): void
  (e: 'voiceTap'): void
  (e: 'voiceCancel'): void
  (e: 'voiceConfirmDownload'): void
  (e: 'voiceDismissDownload'): void
}>()

const transcriptRef = ref<HTMLElement | null>(null)
const isNearBottom = ref(true)
const hasUnreadBelow = ref(false)
const composing = ref(false)

const trimmed = computed(() => props.draft.trim())
const byteCount = computed(() => utf8Bytes(trimmed.value))
const isRecording = computed(() => ['asking', 'recording', 'decoding'].includes(props.voiceState.phase))
const isVoiceBusy = computed(() => isRecording.value || ['checking', 'downloading'].includes(props.voiceState.phase))

const composeProblem = computed(() => {
  if (props.disconnected) return props.draft ? props.t.draftKept : ''
  if (byteCount.value > MAX_TEXT_BYTES) return props.t.length
  if (props.pendingCount >= 4) return props.t.wait
  return ''
})

const preferringReducedMotion =
  typeof window !== 'undefined' && typeof window.matchMedia === 'function'
    ? window.matchMedia('(prefers-reduced-motion: reduce)')
    : null

const composerStatusText = computed(() =>
  composeProblem.value || byteCount.value >= 480 ? composeProblem.value || `${byteCount.value} / ${MAX_TEXT_BYTES} B` : ''
)
const composerStatusKey = computed(() => (composeProblem.value ? 'problem' : composerStatusText.value ? 'count' : 'none'))

const voiceBarVisible = computed(
  () => Boolean(props.voiceState.notice) || isVoiceBusy.value || (props.voiceState.phase === 'draft' && Boolean(props.draft))
)
const voiceBarHeading = computed(() => {
  const vs = props.voiceState
  if (vs.phase === 'recording') return `rec:${vs.notice}`
  if (vs.phase === 'downloading') return `dl:${vs.notice}`
  return `${vs.phase}:${vs.notice}`
})

const hudBannerKind = computed(() => (props.disconnected ? 'danger' : props.onlineTransTimedOut ? 'timeout' : 'none'))

function deliveryStatusText(item: ChatMessageItem): string {
  return item.delivery === 'delivered'
    ? props.t.delivered
    : item.delivery === 'unknown'
      ? props.t.deliveryUnknown
      : props.t.sending
}

function deliveryStatusClass(item: ChatMessageItem) {
  return {
    delivered: item.delivery === 'delivered',
    unknown: item.delivery === 'unknown',
  }
}

const canSubmit = computed(
  () =>
    !props.disconnected &&
    !isRecording.value &&
    hasText(trimmed.value) &&
    byteCount.value <= MAX_TEXT_BYTES &&
    props.pendingCount < 4
)

const showSendButton = computed(() => !isRecording.value && Boolean(props.draft))
const showMicButton = computed(() => props.voiceState.phase === 'recording' || (!props.draft && !isVoiceBusy.value))

function handleScroll() {
  const el = transcriptRef.value
  if (!el) return
  const near = el.scrollHeight - el.scrollTop - el.clientHeight < 64
  isNearBottom.value = near
  if (near) hasUnreadBelow.value = false
}

function scrollToBottom() {
  const el = transcriptRef.value
  if (!el) return
  const behavior: ScrollBehavior = preferringReducedMotion?.matches ? 'auto' : 'smooth'
  if (typeof el.scrollTo === 'function') {
    try {
      el.scrollTo({ top: el.scrollHeight, behavior })
    } catch {
      el.scrollTop = el.scrollHeight
    }
  } else {
    el.scrollTop = el.scrollHeight
  }
  isNearBottom.value = true
  hasUnreadBelow.value = false
}

// The history cap can replace a row without changing the length.
watch(
  () => props.messages.at(-1)?.key,
  async (key) => {
    if (!key) return
    if (props.messages.at(-1)?.direction === 'out' || isNearBottom.value) {
      await nextTick()
      scrollToBottom()
    } else {
      hasUnreadBelow.value = true
    }
  }
)

// Late translations and the soft keyboard can change either side of the scroll area.
let resize: ResizeObserver | undefined
onMounted(() => {
  const el = transcriptRef.value
  const list = el?.querySelector('.bubble-list')
  if (!el || !list || typeof ResizeObserver === 'undefined') return
  resize = new ResizeObserver(() => {
    if (isNearBottom.value && el.scrollHeight > el.clientHeight) scrollToBottom()
  })
  resize.observe(el)
  resize.observe(list)
})
onBeforeUnmount(() => resize?.disconnect())

function sourceLabel(src: TranslationSource): string {
  switch (src) {
    case 'online':
      return props.t.sourceOnline
    case 'opus':
      return props.t.sourceOpus
    case 'standard':
      return props.t.sourceStandard
    case 'host_opus':
      return `${props.t.sourceHostLocal} · OPUS-MT`
    case 'host_standard':
      return `${props.t.sourceHostLocal} · ML Kit`
    default:
      return ''
  }
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.shiftKey && !composing.value && !e.isComposing && e.keyCode !== 229) {
    e.preventDefault()
    if (canSubmit.value) emit('send')
  }
}
</script>

<template>
  <main class="chat-shell" data-testid="chat-room">
    <header class="chat-header">
      <div class="chat-header-row">
        <button type="button" class="chat-peer-btn" data-testid="chat-details-btn" @click="emit('openDetails')">
          <strong class="chat-pair">
            <bdi>{{ languageName(myLang) }}</bdi>
            <span aria-hidden="true">⇄</span>
            <bdi>{{ languageName(peerLang) }}</bdi>
          </strong>
          <span class="chat-sub">
            <span class="dot" :class="{ warn: disconnected }" />
            <span>{{ disconnected ? t.ended : t.connected }}</span>
            <span>·</span>
            <span>{{ transport === 'relay' ? t.relayBadge : t.bleBadge }}</span>
          </span>
        </button>

        <button type="button" class="btn-pill end-chat-btn" data-testid="end-chat-btn" @click="emit('requestEnd')">
          <span class="pill-content">
            <span class="pill-label">{{ disconnected ? t.clearAndExit : t.end }}</span>
          </span>
        </button>
      </div>

      <div class="chat-toolbar">
        <button
          v-if="transport === 'relay' && !disconnected"
          type="button"
          class="btn-pill"
          :class="{ 'pill-active': onlineTransEnabled }"
          :aria-pressed="onlineTransEnabled"
          data-testid="chat-online-trans-toggle"
          @click="emit('toggleOnlineTrans')"
        >
          <span class="pill-content">
            <svg width="16" height="16" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" style="flex:none">
              <path v-if="onlineTransEnabled" d="M18 10h-1.26A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z" />
              <rect v-else x="6" y="3" width="12" height="18" rx="2" />
            </svg>
            <span class="pill-label">{{ t.onlineTransToggle }}</span>
          </span>
        </button>

        <button type="button" class="btn-pill phrase-btn" :aria-label="t.travelPhrases" @click="emit('openPhrases')">
          <span class="pill-content">
            <svg width="16" height="16" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" style="flex:none">
              <path d="M2.5 5.5Q7 4 12 6.5Q17 4 21.5 5.5V18.5Q17 17 12 19.5Q7 17 2.5 18.5Z" />
              <path d="M12 6.5V19.5" />
            </svg>
            <span class="pill-label">{{ t.travelPhrases }}</span>
          </span>
        </button>

        <button
          type="button"
          class="btn-icon sm reset-control"
          :aria-label="theme === 'dark' ? t.themeLight : t.themeDark"
          data-testid="chat-theme-toggle"
          @click="emit('toggleTheme')"
        >
          <ThemeIcon :dark="theme === 'dark'" />
        </button>
      </div>

      <!-- 横幅：互相切换走 mode="out-in"，高度用 grid 0fr ↔ 1fr 展开 -->
      <Transition name="banner" mode="out-in">
        <div v-if="hudBannerKind === 'danger'" key="danger" class="banner-slot">
          <div class="chat-banner danger" role="alert" data-testid="disconnected-banner">
            <span class="chat-banner-text">{{ t.disconnectedBanner }}</span>
            <button type="button" @click="emit('openPhrases')">{{ t.travelPhrases }}</button>
          </div>
        </div>
        <div v-else-if="hudBannerKind === 'timeout'" key="timeout" class="banner-slot">
          <div class="chat-banner" role="status" data-testid="timeout-banner">
            <span class="chat-banner-text">{{ t.transTimeoutBanner }}</span>
            <button type="button" @click="emit('openPhrases')">{{ t.travelPhrases }}</button>
          </div>
        </div>
      </Transition>
    </header>

    <section
      ref="transcriptRef"
      class="transcript"
      role="log"
      aria-live="polite"
      :aria-label="t.messages"
      @scroll="handleScroll"
    >
      <Transition name="fade-up">
        <div v-if="messages.length === 0" class="session-pill">
          <svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" style="flex:none">
            <rect x="5" y="10" width="14" height="11" rx="3" />
            <path d="M8 10V7a4 4 0 0 1 8 0v3" />
          </svg>
          <span>{{ t.clear }}</span>
        </div>
      </Transition>

      <!-- 新消息入场；初次渲染已有历史不播放（不加 appear） -->
      <TransitionGroup name="bubble" tag="div" class="bubble-list">
        <article
          v-for="item in messages"
          :key="item.key"
          class="msg-row"
          :class="{ mine: item.direction === 'out' }"
          :data-testid="'msg-' + item.direction + '-' + item.id"
        >
          <div class="bubble">
            <template v-if="item.direction === 'in' && item.translation">
              <p class="bubble-translated" :lang="myLang" dir="auto">{{ item.translation }}</p>
              <p class="bubble-original secondary" :lang="peerLang" dir="auto">{{ item.original }}</p>
            </template>
            <template v-else>
              <p class="bubble-original" :lang="item.direction === 'out' ? myLang : peerLang" dir="auto">
                {{ item.original }}
              </p>
            </template>

            <Transition name="swap-fade" mode="out-in">
              <p
                v-if="item.direction === 'in' && item.translationState === 'translating'"
                key="translating"
                class="bubble-actions"
              >
                {{ t.translating }}
                <span class="translating-dots" aria-hidden="true"><i /><i /><i /></span>
              </p>
              <div
                v-else-if="item.direction === 'in' && item.translationState === 'failed'"
                key="failed"
                class="bubble-actions"
              >
                <span>{{ t.unavailable }}</span>
                <button
                  v-if="transport === 'relay' && onlineTransEnabled && !disconnected"
                  type="button"
                  data-testid="retry-trans-btn"
                  @click="emit('retryTranslation', item)"
                >
                  {{ t.transRetry }}
                </button>
              </div>
              <div v-else-if="item.direction === 'in' && item.translation" key="ready" class="bubble-actions">
                <span data-testid="trans-source">{{ sourceLabel(item.translationSource) }}</span>
                <button type="button" @click="emit('enlarge', item)">{{ t.largeDisplay }}</button>
              </div>
            </Transition>

            <p v-if="item.missingDetails" class="bubble-warn">
              {{ t.details }} · <bdi dir="ltr">{{ item.missingDetails }}</bdi>
            </p>
            <p v-if="item.safetyHint === 'ambiguous'" class="bubble-warn">{{ t.ambiguous }}</p>
            <p v-else-if="item.safetyHint === 'tone'" class="bubble-warn">{{ t.tone }}</p>
            <p v-else-if="item.safetyHint === 'currency'" class="bubble-warn">{{ t.check }}</p>
          </div>

          <div v-if="item.direction === 'out'" class="msg-meta">
            <span :class="deliveryStatusClass(item)" data-testid="delivery-status">
              <svg v-if="item.delivery === 'delivered'" width="13" height="13" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" style="flex:none">
                <path d="M2 13l4 4L16 7M9 13l4 4 9-10" />
              </svg>
              <span class="status-text" :key="item.delivery ?? 'sending'">{{ deliveryStatusText(item) }}</span>
            </span>
          </div>
        </article>
      </TransitionGroup>

      <Transition name="jump">
        <div v-if="hasUnreadBelow" class="jump-wrap">
          <button type="button" class="jump-bottom" @click="scrollToBottom">
            ↓ {{ t.newMessages }}
          </button>
        </div>
      </Transition>
    </section>

    <div class="composer-wrap">
      <Transition name="expand">
        <div v-if="voiceBarVisible" class="voice-slot">
          <div class="voice-bar" role="status">
            <span>
              <span class="status-text" :key="'voice-' + voiceBarHeading">{{ voiceState.notice }}</span>
              <strong
                v-if="voiceState.phase === 'recording'"
                :key="'rec-' + voiceState.remainingSec"
                dir="ltr"
                style="margin-inline-start: 6px"
              >
                0:{{ String(voiceState.remainingSec).padStart(2, '0') }}
              </strong>
              <strong
                v-else-if="voiceState.phase === 'downloading'"
                :key="'dl-' + voiceState.progress"
                dir="ltr"
                style="margin-inline-start: 6px"
              >
                {{ voiceState.progress }}%
              </strong>
            </span>
            <button type="button" @click="emit('voiceCancel')">
              {{ voiceState.phase === 'draft' ? t.voiceDiscard : t.cancel }}
            </button>
          </div>
        </div>
      </Transition>

      <Transition name="expand">
        <p
          v-if="composerStatusText"
          :key="composerStatusKey"
          class="composer-status"
          :class="{ problem: Boolean(composeProblem) }"
          role="status"
        >
          <span class="status-text" :key="'status-' + composerStatusText">{{ composerStatusText }}</span>
        </p>
      </Transition>

      <form class="composer-form" autocomplete="off" @submit.prevent="canSubmit && emit('send')">
        <button
          type="button"
          class="composer-book-btn"
          :aria-label="t.travelPhrases"
          @click="emit('openPhrases')"
        >
          <svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round">
            <path d="M2.5 5.5Q7 4 12 6.5Q17 4 21.5 5.5V18.5Q17 17 12 19.5Q7 17 2.5 18.5Z" />
            <path d="M12 6.5V19.5" />
          </svg>
        </button>

        <textarea
          :value="draft"
          rows="1"
          dir="auto"
          :lang="myLang"
          :placeholder="t.input"
          :aria-label="t.input"
          :readonly="isRecording"
          spellcheck="false"
          data-testid="chat-input"
          @input="emit('update:draft', ($event.target as HTMLTextAreaElement).value)"
          @compositionstart="composing = true"
          @compositionend="composing = false"
          @keydown="onKeydown"
        />

        <!-- 麦克风 ↔ 发送：同格叠放，不引起输入框宽度跳动 -->
        <div class="composer-toggle">
          <Transition name="swap">
            <button
              v-if="showMicButton"
              key="mic"
              type="button"
              class="composer-btn mic"
              :class="{ recording: voiceState.phase === 'recording' }"
              :aria-pressed="voiceState.phase === 'recording'"
              :aria-label="voiceState.phase === 'recording' ? t.voiceStop : t.dictate"
              :disabled="disconnected"
              data-testid="voice-btn"
              @click="emit('voiceTap')"
            >
              <svg width="22" height="22" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
                <rect v-if="voiceState.phase === 'recording'" x="6" y="6" width="12" height="12" rx="2" fill="currentColor" />
                <g v-else>
                  <rect x="9" y="2" width="6" height="13" rx="3" />
                  <path d="M5 11a7 7 0 0 0 14 0M12 18v4" />
                </g>
              </svg>
            </button>
            <button
              v-else-if="showSendButton"
              key="send"
              type="submit"
              class="composer-btn"
              :disabled="!canSubmit"
              :aria-label="t.send"
              data-testid="send-btn"
            >
              <svg width="22" height="22" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">
                <path d="M12 20V4m-7 7 7-7 7 7" />
              </svg>
            </button>
          </Transition>
        </div>
      </form>
    </div>

    <!-- Whisper offline speech pack confirmation dialog -->
    <Transition name="modal" appear>
      <div v-if="voiceState.needConfirmSize" class="modal-backdrop" @click.self="emit('voiceDismissDownload')">
        <div class="modal-sheet" role="dialog" aria-modal="true">
          <div class="modal-head">
            <h2>{{ t.voiceHeading }}</h2>
            <button type="button" class="btn-icon sm" :aria-label="t.close" @click="emit('voiceDismissDownload')"><span aria-hidden="true">×</span></button>
          </div>
          <p style="font-size: 14.5px; color: var(--soft); line-height: 1.55">
            {{ t.voiceIntro.replace('{size}', voiceState.needConfirmSize) }}
          </p>
          <button type="button" class="btn-primary" @click="emit('voiceConfirmDownload')">
            {{ t.voiceGet }}
          </button>
          <button type="button" class="btn-secondary" @click="emit('voiceDismissDownload')">
            {{ t.cancel }}
          </button>
        </div>
      </div>
    </Transition>
  </main>
</template>
