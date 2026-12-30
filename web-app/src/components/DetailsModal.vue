<script setup lang="ts">
import { computed } from 'vue'
import type { UiStrings } from '../i18n/locales'

const props = defineProps<{
  open: boolean
  transport: 'ble' | 'relay'
  myLanguageName: string
  peerLanguageName: string
  onlineTranslationEnabled: boolean
  hostRank: number
  t: UiStrings
}>()

const emit = defineEmits<{
  (e: 'close'): void
}>()

const connectionLabel = computed(() => (
  props.transport === 'relay' ? props.t.relayBadge : props.t.bleBadge
))

const privacyText = computed(() => (
  props.transport === 'relay' ? props.t.relayConsent : props.t.data
))

const methodLabel = computed(() => {
  if (props.transport === 'relay' && props.onlineTranslationEnabled) return props.t.sourceOnline
  if (props.hostRank === 2) return props.t.sourceOpus
  if (props.hostRank === 1) return props.t.sourceStandard
  return props.myLanguageName === props.peerLanguageName ? props.t.same : props.t.noPack
})

const showOpusCredit = computed(() => props.hostRank === 2)
const showGoogleCredit = computed(() => props.hostRank === 1)
const showRelayCredit = computed(() => props.transport === 'relay')
</script>

<template>
  <Transition name="modal" appear>
    <div v-if="open" class="modal-backdrop" @click.self="emit('close')">
      <section class="modal-sheet details-sheet" role="dialog" aria-modal="true" :aria-label="t.about">
        <div class="modal-head">
          <h2>{{ t.about }}</h2>
          <button type="button" class="btn-icon sm" :aria-label="t.close" @click="emit('close')">
            <span aria-hidden="true">×</span>
          </button>
        </div>
        <div class="modal-scroll details-body">
          <div class="details-card card">
            <div class="details-tags">
              <span class="details-tag connection">{{ connectionLabel }}</span>
              <span class="details-tag method">{{ methodLabel }}</span>
            </div>
            <p class="details-pair" dir="auto">
              {{ myLanguageName }}
              <span class="details-arrow" aria-hidden="true">⇄</span>
              {{ peerLanguageName }}
            </p>
          </div>
          <p class="details-note">{{ t.note }}</p>
          <p class="details-privacy">{{ privacyText }}</p>
          <div class="details-credits" lang="en" dir="ltr">
            <p v-if="showOpusCredit">OPUS-MT · Helsinki-NLP</p>
            <p v-if="showRelayCredit">M2M100 418M · Meta / NearTalk Self-Hosted</p>
            <p>
              <a href="./voice/NOTICES.txt" target="_blank" rel="noreferrer noopener">
                Whisper Tiny · OpenAI · whisper.cpp ↗
              </a>
            </p>
            <template v-if="showGoogleCredit">
              <p class="details-disclaimer">
                Standard translations may be provided by Google. Google gives no express or implied
                warranty as to accuracy, reliability, merchantability, fitness for a particular purpose
                or non-infringement.
              </p>
              <p>
                <a
                  href="https://docs.cloud.google.com/translate/attribution#disclaimer"
                  target="_blank"
                  rel="noreferrer noopener"
                >
                  Google Translate · Disclaimer ↗
                </a>
              </p>
            </template>
          </div>
        </div>
        <button type="button" class="btn-primary" @click="emit('close')">{{ t.done }}</button>
      </section>
    </div>
  </Transition>
</template>

<style scoped>
.details-body {
  gap: 12px;
}
.details-card {
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  border-radius: 18px;
}
.details-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.details-tag {
  display: inline-flex;
  align-items: center;
  padding: 5px 10px;
  border-radius: 12px;
  background: var(--rail);
  color: var(--brand);
  font-size: 12.5px;
  font-weight: 650;
}
.details-tag.method {
  background: var(--hint);
  color: var(--active);
}
.details-pair {
  font-size: 17px;
  font-weight: 700;
  color: var(--ink);
}
.details-arrow {
  margin: 0 4px;
  color: var(--soft);
  font-weight: 500;
}
.details-note {
  font-size: 13px;
  line-height: 1.5;
  color: var(--soft);
}
.details-privacy {
  padding: 11px 13px;
  border-radius: 14px;
  background: var(--rail);
  border: 1px solid var(--line);
  font-size: 13px;
  line-height: 1.5;
  color: var(--ink);
}
.details-credits {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--light);
}
.details-credits p {
  margin: 0;
}
.details-credits a {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  color: var(--brand);
  font-weight: 600;
  text-decoration: none;
}
.details-credits p {
  line-height: 1.75;
}
.details-disclaimer {
  font-size: 11.5px;
}
</style>
