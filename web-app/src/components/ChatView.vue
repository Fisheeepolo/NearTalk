<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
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
  el.scrollTop = el.scrollHeight
  isNearBottom.value = true
  hasUnreadBelow.value = false
}

watch(
  () => props.messages.length,
  async (len, oldLen) => {
    if (len > oldLen) {
      const last = props.messages[len - 1]
      if (last?.direction === 'out' || isNearBottom.value) {
        await nextTick()
        scrollToBottom()
      } else {
        hasUnreadBelow.value = true
      }
    }
  }
)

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

        <button type="button" class="btn-pill" data-testid="end-chat-btn" @click="emit('requestEnd')">
          {{ disconnected ? t.clearAndExit : t.end }}
        </button>
      </div>

      <div class="chat-toolbar">
        <button
          v-if="transport === 'relay' && !disconnected"
          type="button"
          class="btn-pill"
          :class="{ 'pill-active': onlineTransEnabled }"
          data-testid="chat-online-trans-toggle"
          @click="emit('toggleOnlineTrans')"
        >
          {{ onlineTransEnabled ? '🌐 ' + t.onlineTransToggle : '📱 ' + t.onlineTransToggle }}
        </button>

        <button type="button" class="btn-pill" :aria-label="t.travelPhrases" @click="emit('openPhrases')">
          📖 {{ t.travelPhrases }}
        </button>

        <button
          type="button"
          class="btn-icon"
          :aria-label="theme === 'dark' ? t.themeLight : t.themeDark"
          data-testid="chat-theme-toggle"
          @click="emit('toggleTheme')"
        >
          {{ theme === 'dark' ? '☀️' : '🌙' }}
        </button>
      </div>

      <div v-if="disconnected" class="chat-banner danger" role="alert" data-testid="disconnected-banner">
        <span>{{ t.disconnectedBanner }}</span>
        <button type="button" @click="emit('openPhrases')">{{ t.travelPhrases }}</button>
      </div>

      <div v-else-if="onlineTransTimedOut" class="chat-banner" role="status" data-testid="timeout-banner">
        <span>{{ t.transTimeoutBanner }}</span>
        <button type="button" @click="emit('openPhrases')">{{ t.travelPhrases }}</button>
      </div>
    </header>

    <section
      ref="transcriptRef"
      class="transcript"
      role="log"
      aria-live="polite"
      :aria-label="t.messages"
      @scroll="handleScroll"
    >
      <div v-if="messages.length === 0" class="session-pill">
        🔒 {{ t.clear }}
      </div>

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

          <p v-if="item.direction === 'in' && item.translationState === 'translating'" class="bubble-actions">
            {{ t.translating }}
          </p>

          <div
            v-if="item.direction === 'in' && item.translationState === 'failed'"
            class="bubble-actions"
          >
            <span>{{ t.unavailable }}</span>
            <button
              v-if="transport === 'relay' && !disconnected"
              type="button"
              data-testid="retry-trans-btn"
              @click="emit('retryTranslation', item)"
            >
              {{ t.transRetry }}
            </button>
          </div>

          <div v-if="item.direction === 'in' && item.translation" class="bubble-actions">
            <span data-testid="trans-source">{{ sourceLabel(item.translationSource) }}</span>
            <button type="button" @click="emit('enlarge', item)">{{ t.largeDisplay }}</button>
          </div>

          <p v-if="item.missingDetails" class="bubble-warn">
            {{ t.details }} · <bdi dir="ltr">{{ item.missingDetails }}</bdi>
          </p>
          <p v-if="item.safetyHint === 'ambiguous'" class="bubble-warn">{{ t.ambiguous }}</p>
          <p v-else-if="item.safetyHint === 'tone'" class="bubble-warn">{{ t.tone }}</p>
          <p v-else-if="item.safetyHint === 'currency'" class="bubble-warn">{{ t.check }}</p>
        </div>

        <div v-if="item.direction === 'out'" class="msg-meta">
          <span
            :class="{
              delivered: item.delivery === 'delivered',
              unknown: item.delivery === 'unknown',
            }"
            data-testid="delivery-status"
          >
            {{
              item.delivery === 'delivered'
                ? t.delivered
                : item.delivery === 'unknown'
                  ? t.deliveryUnknown
                  : t.sending
            }}
          </span>
        </div>
      </article>

      <button v-if="hasUnreadBelow" type="button" class="jump-bottom" @click="scrollToBottom">
        ↓ {{ t.newMessages }}
      </button>
    </section>

    <div class="composer-wrap">
      <div
        v-if="voiceState.notice || isVoiceBusy || (voiceState.phase === 'draft' && draft)"
        class="voice-bar"
        role="status"
      >
        <span>
          {{ voiceState.notice }}
          <strong v-if="voiceState.phase === 'recording'" dir="ltr" style="margin-inline-start: 6px">
            0:{{ String(voiceState.remainingSec).padStart(2, '0') }}
          </strong>
          <strong v-else-if="voiceState.phase === 'downloading'" dir="ltr" style="margin-inline-start: 6px">
            {{ voiceState.progress }}%
          </strong>
        </span>
        <button type="button" style="font-weight: 650" @click="emit('voiceCancel')">
          {{ voiceState.phase === 'draft' ? t.voiceDiscard : t.cancel }}
        </button>
      </div>

      <p
        v-if="composeProblem || byteCount >= 480"
        class="composer-status"
        :class="{ problem: Boolean(composeProblem) }"
        role="status"
      >
        {{ composeProblem || `${byteCount} / ${MAX_TEXT_BYTES} B` }}
      </p>

      <form class="composer-form" autocomplete="off" @submit.prevent="canSubmit && emit('send')">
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

        <button
          v-if="showMicButton"
          type="button"
          class="composer-btn mic"
          :class="{ recording: voiceState.phase === 'recording' }"
          :aria-pressed="voiceState.phase === 'recording'"
          :aria-label="voiceState.phase === 'recording' ? t.voiceStop : t.dictate"
          :disabled="disconnected"
          data-testid="voice-btn"
          @click="emit('voiceTap')"
        >
          {{ voiceState.phase === 'recording' ? '■' : '🎤' }}
        </button>

        <button
          v-if="showSendButton"
          type="submit"
          class="composer-btn"
          :disabled="!canSubmit"
          :aria-label="t.send"
          data-testid="send-btn"
        >
          ↑
        </button>
      </form>
    </div>

    <!-- Whisper offline speech pack confirmation dialog -->
    <div v-if="voiceState.needConfirmSize" class="modal-backdrop" @click.self="emit('voiceDismissDownload')">
      <div class="modal-sheet" role="dialog" aria-modal="true">
        <div class="modal-head">
          <h2>{{ t.voiceHeading }}</h2>
          <button type="button" class="btn-icon" :aria-label="t.close" @click="emit('voiceDismissDownload')">✕</button>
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
  </main>
</template>
