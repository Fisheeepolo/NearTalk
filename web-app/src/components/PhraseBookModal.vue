<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { UiStrings } from '../i18n/locales'
import { PHRASE_LANGS, getPhrasePairs, phraseLangName } from '../services/phrases'
import type { PhrasePairItem } from '../services/phrases'

const props = defineProps<{
  open: boolean
  initialFrom: string
  initialTo: string
  t: UiStrings
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'selectLarge', payload: { primary: string; secondary: string; langLabel: string }): void
}>()

function normalizeLang(tag: string, fallback: string): string {
  if (PHRASE_LANGS.includes(tag)) return tag
  if (PHRASE_LANGS.includes(fallback)) return fallback
  return PHRASE_LANGS[0] || 'en'
}

const from = ref(normalizeLang(props.initialFrom, 'en'))
const to = ref(normalizeLang(props.initialTo, PHRASE_LANGS[0] || 'en'))
const query = ref('')
const swapTurns = ref(0)

const langOptions = PHRASE_LANGS.map((tag) => ({ tag, name: phraseLangName(tag) }))
const pairs = computed<PhrasePairItem[]>(() => getPhrasePairs(from.value, to.value, query.value))
const targetLangLabel = computed(() => phraseLangName(to.value))

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) return
    from.value = normalizeLang(props.initialFrom, 'en')
    to.value = normalizeLang(props.initialTo, PHRASE_LANGS[0] || 'en')
    query.value = ''
  },
)

watch(
  [() => props.initialFrom, () => props.initialTo],
  ([nextFrom, nextTo]) => {
    if (!props.open) return
    from.value = normalizeLang(nextFrom, 'en')
    to.value = normalizeLang(nextTo, PHRASE_LANGS[0] || 'en')
  },
)

function swapLanguages(): void {
  const previousFrom = from.value
  from.value = to.value
  to.value = previousFrom
  swapTurns.value += 1
}

function choosePhrase(item: PhrasePairItem): void {
  emit('selectLarge', {
    primary: item.target,
    secondary: item.source,
    langLabel: targetLangLabel.value,
  })
}
</script>

<template>
  <Transition name="modal" appear>
    <div v-if="open" class="modal-backdrop" @click.self="emit('close')">
      <section class="modal-sheet phrase-sheet" role="dialog" aria-modal="true" :aria-label="t.travelPhrases">
        <div class="modal-head">
          <h2>{{ t.travelPhrases }}</h2>
          <button type="button" class="btn-icon sm" :aria-label="t.close" @click="emit('close')">
            <span aria-hidden="true">×</span>
          </button>
        </div>
        <div class="lang-row">
          <div class="lang-field">
            <select v-model="from" :aria-label="`${t.language} A`">
              <option v-for="option in langOptions" :key="`from-${option.tag}`" :value="option.tag">
                {{ option.name }}
              </option>
            </select>
          </div>
          <button type="button" class="btn-icon sm swap-btn" aria-label="Swap languages" @click="swapLanguages">
            <span aria-hidden="true"><span class="swap-glyph" :style="{ '--swap-rot': `${swapTurns * 180}deg` }">⇄</span></span>
          </button>
          <div class="lang-field">
            <select v-model="to" :aria-label="`${t.language} B`">
              <option v-for="option in langOptions" :key="`to-${option.tag}`" :value="option.tag">
                {{ option.name }}
              </option>
            </select>
          </div>
        </div>
        <input
          v-model="query"
          type="search"
          class="phrase-search"
          :placeholder="t.searchPhrases"
          :aria-label="t.searchPhrases"
        />
        <TransitionGroup name="fade-up" tag="ul" class="phrase-list">
          <li v-for="item in pairs" :key="item.index">
            <button type="button" class="phrase-row" @click="choosePhrase(item)">
              <span class="pill-content">
                <span class="pill-label phrase-target" dir="auto">{{ item.target }}</span>
                <span class="phrase-source" dir="auto">{{ item.source }}</span>
              </span>
            </button>
          </li>
        </TransitionGroup>
      </section>
    </div>
  </Transition>
</template>

<style scoped>
.phrase-sheet {
  height: min(84dvh, 680px);
}
.lang-row {
  flex: none;
  display: flex;
  align-items: center;
  gap: 8px;
}
.lang-field {
  flex: 1;
  min-width: 0;
}
.lang-field select {
  width: 100%;
  height: 44px;
  padding: 0 10px;
  border-radius: 14px;
  border: 1px solid var(--line);
  background: var(--paper);
  color: var(--ink);
  font-size: 14px;
  font-weight: 620;
}
.swap-btn {
  flex: none;
  width: 44px;
  height: 44px;
  margin-inline: -6px;
  font-size: 18px;
  color: var(--brand);
}
.swap-glyph {
  display: inline-block;
  transform: rotate(var(--swap-rot, 0deg));
  transition: transform var(--dur-base) var(--ease-decelerate);
}
@media (prefers-reduced-motion: reduce) {
  .swap-glyph {
    transition: none;
    transform: none !important;
  }
}
.phrase-search {
  flex: none;
  width: 100%;
  height: 44px;
  padding: 0 14px;
  border-radius: 14px;
  border: 1px solid var(--line);
  background: var(--paper);
  color: var(--ink);
  font-size: 15px;
}
.phrase-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
  overflow-y: auto;
  min-height: 0;
  flex: 1;
}
.phrase-list li {
  display: flex;
}
.phrase-row {
  width: 100%;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  justify-content: flex-start;
  text-align: start;
  gap: 3px;
  padding: 11px 14px;
  border-radius: 16px;
  white-space: normal;
}
.phrase-target {
  width: 100%;
  font-size: 16px;
  font-weight: 650;
  color: var(--ink);
  line-height: 1.35;
}
.phrase-source {
  width: 100%;
  font-size: 13.5px;
  color: var(--soft);
  line-height: 1.4;
}
</style>
