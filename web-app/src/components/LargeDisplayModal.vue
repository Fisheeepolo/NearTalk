<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { UiStrings } from '../i18n/locales'

const props = withDefaults(defineProps<{
  open: boolean
  primaryText: string
  secondaryText?: string
  langLabel?: string
  t: UiStrings
}>(), {
  secondaryText: '',
  langLabel: '',
})

const emit = defineEmits<{
  (e: 'close'): void
}>()

const MIN_FONT_SIZE = 25
const MAX_FONT_SIZE = 60
const FONT_STEP = 5
const DEFAULT_FONT_SIZE = 40

const fontSize = ref(DEFAULT_FONT_SIZE)
const rotated = ref(false)

const mainStyle = computed(() => ({ fontSize: `${fontSize.value}px` }))
const subStyle = computed(() => ({
  fontSize: `${Math.max(16, Math.round(fontSize.value * 0.5))}px`,
}))

function adjustFontSize(delta: number): void {
  fontSize.value = Math.min(MAX_FONT_SIZE, Math.max(MIN_FONT_SIZE, fontSize.value + delta))
}

function toggleRotate(): void {
  rotated.value = !rotated.value
}

watch(() => props.open, (isOpen) => {
  if (isOpen) {
    fontSize.value = DEFAULT_FONT_SIZE
    rotated.value = false
  }
})
</script>

<template>
  <Transition name="modal" appear>
    <div v-if="open" class="modal-backdrop" @click.self="emit('close')">
      <section class="modal-sheet large-sheet" role="dialog" aria-modal="true" :aria-label="t.largeDisplay">
        <div class="modal-head">
          <h2>{{ t.largeDisplay }}</h2>
          <button type="button" class="btn-icon sm" :aria-label="t.close" @click="emit('close')">
            <span aria-hidden="true">×</span>
          </button>
        </div>
        <div class="large-stage" :class="{ rotated }">
          <p class="large-main" dir="auto" :style="mainStyle">{{ primaryText }}</p>
          <Transition name="fade-up">
            <p v-if="secondaryText" class="large-sub" dir="auto" :style="subStyle">{{ secondaryText }}</p>
          </Transition>
          <p v-if="langLabel" class="large-lang" dir="auto">{{ langLabel }}</p>
        </div>
        <div class="large-controls">
          <button
            type="button"
            class="btn-pill size-step-btn"
            :disabled="fontSize <= MIN_FONT_SIZE"
            @click="adjustFontSize(-FONT_STEP)"
          >
            <span class="pill-content">A-</span>
          </button>
          <span class="large-size">{{ fontSize }}px</span>
          <button
            type="button"
            class="btn-pill size-step-btn"
            :disabled="fontSize >= MAX_FONT_SIZE"
            @click="adjustFontSize(FONT_STEP)"
          >
            <span class="pill-content">A+</span>
          </button>
          <button
            type="button"
            class="btn-pill rotate-btn"
            :class="{ active: rotated }"
            :aria-pressed="rotated"
            @click="toggleRotate"
          >
            <span class="pill-content">{{ t.rotate180 }}</span>
          </button>
        </div>
      </section>
    </div>
  </Transition>
</template>

<style scoped>
.large-sheet {
  height: min(82dvh, 640px);
}
.large-stage {
  align-items: center;
  text-align: center;
}
.large-main,
.large-sub,
.large-lang {
  width: 100%;
}
.large-lang {
  margin-top: 10px;
  font-size: 13px;
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--light);
}
.large-controls {
  flex-wrap: wrap;
  justify-content: center;
}
.large-size {
  min-width: 44px;
  text-align: center;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  color: var(--soft);
}
.rotate-btn.active {
  background: var(--rail);
  border-color: var(--brand);
  color: var(--brand);
}
</style>
