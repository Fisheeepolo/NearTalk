<script setup lang="ts">
import ThemeIcon from './ThemeIcon.vue'
import { computed } from 'vue'
import { LANGS, languageName } from '../protocol/constants'
import { UI_LANGS, type UiLang, type UiStrings } from '../i18n/locales'

export type LandingViewMode =
  | 'relay'
  | 'guest'
  | 'unsupported'
  | 'missing'
  | 'expired'
  | 'left'
  | 'lost'
  | 'finished'
  | 'download'

const props = defineProps<{
  mode: LandingViewMode
  uiLang: UiLang
  chatLang: string
  theme: 'light' | 'dark'
  busyStage: string
  feedback: string
  feedbackProblem: boolean
  onlineTransEnabled: boolean
  serverOnline: boolean | null
  t: UiStrings
}>()

const emit = defineEmits<{
  (e: 'update:uiLang', value: UiLang): void
  (e: 'update:chatLang', value: string): void
  (e: 'update:onlineTransEnabled', value: boolean): void
  (e: 'toggleTheme'): void
  (e: 'connect'): void
  (e: 'cancel'): void
  (e: 'copyLink'): void
  (e: 'openPhrases'): void
  (e: 'openDownload'): void
}>()

const artSrc = computed(() =>
  props.theme === 'dark' ? './assets/guest-dark.jpg' : './assets/guest-light.jpg'
)

const heading = computed(() => {
  switch (props.mode) {
    case 'relay':
      return props.t.joinOnlineTitle
    case 'guest':
      return props.t.guest
    case 'unsupported':
      return props.t.unsupported
    case 'expired':
      return props.t.expired
    case 'download':
      return props.t.download
    case 'left':
    case 'lost':
    case 'finished':
      return props.t.ended
    default:
      return props.t.missing
  }
})

const lead = computed(() => {
  switch (props.mode) {
    case 'relay':
      return props.t.joinOnlineLead
    case 'guest':
      return props.t.invite
    case 'unsupported':
      return props.t.switch
    case 'expired':
      return props.t.fresh
    case 'download':
      return props.t.choose
    case 'left':
      return props.t.left
    case 'lost':
      return props.t.lost
    case 'finished':
      return props.t.finished
    default:
      return props.t.scan
  }
})

const canJoin = computed(() => props.mode === 'relay' || props.mode === 'guest')
const isBusy = computed(() => Boolean(props.busyStage))
</script>

<template>
  <main class="shell" :data-view="mode">
    <header class="topbar">
      <div class="brand">
        <img :src="'./assets/mark.svg'" alt="NearTalk" width="34" height="34" />
        <span>NearTalk</span>
      </div>
      <div class="topbar-tools">
        <button
          type="button"
          class="btn-icon sm reset-control"
          :aria-label="theme === 'dark' ? t.themeLight : t.themeDark"
          :title="theme === 'dark' ? t.themeLight : t.themeDark"
          data-testid="theme-toggle"
          @click="emit('toggleTheme')"
        >
          <ThemeIcon :dark="theme === 'dark'" />
        </button>
        <label class="select-pill reset-control">
          <span class="pill-content">
            <span>{{ languageName(uiLang) }}</span>
            <span aria-hidden="true">▾</span>
          </span>
          <select
            class="reset-control"
            :value="uiLang"
            :aria-label="t.ui"
            :disabled="isBusy"
            data-testid="ui-language"
            @change="emit('update:uiLang', ($event.target as HTMLSelectElement).value as UiLang)"
          >
            <option v-for="code in UI_LANGS" :key="code" :value="code">
              {{ languageName(code) }}
            </option>
          </select>
        </label>
      </div>
    </header>

    <section class="landing-body">
      <div class="art-box">
        <img :src="artSrc" alt="" />
        <Transition name="badge">
          <div v-if="mode === 'relay'" key="relay" class="art-badge">
            <span class="dot" :class="{ warn: serverOnline === false }" />
            <span>{{ t.relayBadge }}</span>
          </div>
          <div v-else-if="mode === 'guest'" key="guest" class="art-badge ble">
            <span class="dot" />
            <span>{{ t.bleBadge }}</span>
          </div>
        </Transition>
      </div>

      <Transition name="fade-up" mode="out-in">
        <div :key="mode">
          <h1 class="landing-title">{{ heading }}</h1>
          <Transition name="fade-up">
            <p v-if="!isBusy" class="landing-lead">{{ lead }}</p>
          </Transition>
        </div>
      </Transition>

      <Transition name="fade-up">
        <div v-if="canJoin" class="card card-fields">
          <label class="field-row reset-control">
            <span class="field-label">{{ t.language }}</span>
            <span class="field-value">
              <bdi>{{ languageName(chatLang) }}</bdi>
              <span aria-hidden="true">▾</span>
            </span>
            <select
              class="reset-control"
              :value="chatLang"
              :aria-label="t.language"
              :disabled="isBusy"
              data-testid="chat-language"
              @change="emit('update:chatLang', ($event.target as HTMLSelectElement).value)"
            >
              <option v-for="code in LANGS" :key="code" :value="code">
                {{ languageName(code) }}
              </option>
            </select>
          </label>

          <div v-if="mode === 'relay'" class="field-row">
            <div>
              <div class="field-value toggle-label">{{ t.onlineTransToggle }}</div>
              <div class="field-label toggle-state">
                {{ onlineTransEnabled ? t.onlineTransOn : t.onlineTransOff }}
              </div>
            </div>
            <button
              type="button"
              role="switch"
              :aria-checked="onlineTransEnabled"
              class="toggle-switch"
              :class="{ on: onlineTransEnabled }"
              :disabled="isBusy"
              data-testid="online-trans-switch"
              @click="emit('update:onlineTransEnabled', !onlineTransEnabled)"
            />
          </div>
        </div>
      </Transition>

      <Transition name="fade-up">
        <p v-if="mode === 'relay'" class="notice-box">
          {{ t.relayConsent }}
        </p>
      </Transition>

      <Transition name="fade-up" mode="out-in">
        <p v-if="feedback" key="feedback" class="notice-box" :class="{ error: feedbackProblem }" role="status" data-testid="feedback">
          {{ feedback }}
        </p>
      </Transition>

      <Transition name="fade-up" mode="out-in">
        <div v-if="canJoin" :key="isBusy ? 'actions-busy' : 'actions-idle'" style="display: flex; flex-direction: column; gap: 10px">
          <button
            v-if="!isBusy"
            type="button"
            class="btn-primary"
            data-testid="join-btn"
            @click="emit('connect')"
          >
            {{ mode === 'relay' ? t.joinOnlineBtn : t.connect }}
          </button>
          <button
            v-else
            type="button"
            class="btn-secondary"
            data-testid="cancel-btn"
            @click="emit('cancel')"
          >
            {{ t.cancel }}
          </button>
        </div>
        <div v-else-if="mode === 'unsupported'" key="unsupported" style="display: flex; flex-direction: column; gap: 10px">
          <p class="notice-box warn">{{ t.privacy }}</p>
          <button type="button" class="btn-primary" @click="emit('copyLink')">
            {{ t.transfer }}
          </button>
          <p class="landing-lead" style="font-size: 13.5px; text-align: center">{{ t.onePhone }}</p>
        </div>
        <div v-else-if="mode === 'download'" key="download" style="display: flex; flex-direction: column; gap: 10px">
          <a
            class="card app-card"
            href="https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.2/NearTalk-0.4.2-Voice.apk"
            rel="noreferrer noopener"
          >
            <strong style="font-size: 17px">{{ t.full }} · <bdi dir="ltr">407 MB</bdi></strong>
            <p class="field-label" style="margin-top: 4px">{{ t.fullNote }}</p>
          </a>
          <a
            class="card app-card"
            href="https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.2/NearTalk-0.4.2.apk"
            rel="noreferrer noopener"
          >
            <strong style="font-size: 17px">{{ t.install }} · <bdi dir="ltr">85 MB</bdi></strong>
            <p class="field-label" style="margin-top: 4px">{{ t.standardNote }}</p>
          </a>
        </div>
      </Transition>

      <Transition name="fade-up">
        <footer v-if="!isBusy" class="footer-links">
          <button type="button" class="btn-phrase" data-testid="travel-open" @click="emit('openPhrases')">
            <svg width="16" height="16" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" style="flex:none">
              <path d="M2.5 5.5Q7 4 12 6.5Q17 4 21.5 5.5V18.5Q17 17 12 19.5Q7 17 2.5 18.5Z" />
              <path d="M12 6.5V19.5" />
            </svg>
            <span>{{ t.travelPhrases }}</span>
          </button>
          <span style="opacity: 0.3">|</span>
          <button v-if="mode !== 'download'" type="button" class="btn-phrase" @click="emit('openDownload')">
            <svg width="16" height="16" viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" style="flex:none">
              <path d="M12 4v11m-4-4 4 4 4-4M4 19h16" />
            </svg>
            <span>{{ t.getApp }}</span>
          </button>
        </footer>
      </Transition>
    </section>
  </main>
</template>
