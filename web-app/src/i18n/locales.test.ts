import { describe, it, expect } from 'vitest'
import { UI_LANGS, RTL_LANGS, locales } from './locales'
import type { UiStrings } from './locales'

const BASE_KEYS = [
  'ui', 'guest', 'invite', 'language', 'connect', 'cancel', 'choosing', 'connecting',
  'handshake', 'missing', 'scan', 'expired', 'fresh', 'unsupported', 'switch', 'privacy',
  'transfer', 'confirmCopy', 'copied', 'copyFail', 'onePhone', 'download', 'install', 'full',
  'choose', 'standardNote', 'fullNote', 'data', 'denied', 'cancelled', 'retry', 'connected',
  'capability', 'noPack', 'same', 'clear', 'end', 'endQuestion', 'ended', 'left', 'lost',
  'finished', 'messages', 'input', 'send', 'dictate', 'voiceStop', 'voiceHeading',
  'voiceIntro', 'voiceGet', 'voiceLoad', 'voiceInit', 'voiceReady', 'voiceAllow',
  'voiceRecording', 'voiceTranscribe', 'voiceCheck', 'voiceDiscard', 'voiceQuiet',
  'voiceDenied', 'voiceMic', 'voiceUnsupported', 'voiceLanguage', 'voiceNetwork',
  'voiceError', 'voiceCache', 'voiceRetry', 'sending', 'delivered', 'translating',
  'unavailable', 'length', 'wait', 'details', 'check', 'ambiguous', 'about', 'note',
  'tone', 'getApp', 'done',
] as const

const NEW_KEYS = [
  'relayBadge', 'bleBadge', 'joinOnlineTitle', 'joinOnlineLead', 'joinOnlineBtn',
  'relayConsent', 'onlineTransToggle', 'onlineTransOn', 'onlineTransOff', 'sourceOnline',
  'sourceOpus', 'sourceStandard', 'sourceHostLocal', 'deliveryUnknown', 'transTimeoutBanner',
  'transRetry', 'disconnectedBanner', 'roomFull', 'roomExpired', 'hostNotReady',
  'serverUnreachable', 'largeDisplay', 'rotate180', 'travelPhrases', 'themeLight',
  'themeDark', 'settings', 'close', 'newMessages', 'draftKept', 'connectingRelay',
  'clearAndExit', 'tapToEnlarge', 'searchPhrases', 'allCategories',
] as const

const ALL_KEYS = [...BASE_KEYS, ...NEW_KEYS]

function placeholders(value: string): string[] {
  return (value.match(/\{[a-zA-Z0-9_]+\}/g) ?? []).sort()
}

describe('NearTalk web i18n locales', () => {
  it('declares the 12 supported UI languages', () => {
    expect([...UI_LANGS]).toEqual([
      'en', 'zh-Hans', 'zh-Hant', 'ja', 'ko', 'es', 'fr', 'pt', 'de', 'ru', 'id', 'ar',
    ])
    expect(Object.keys(locales)).toEqual([...UI_LANGS])
  })

  it('marks Arabic as the only RTL language', () => {
    expect([...RTL_LANGS]).toEqual(['ar'])
    for (const lang of UI_LANGS) {
      expect(RTL_LANGS.has(lang)).toBe(lang === 'ar')
    }
  })

  it('preserves all 81 base keys and adds all 35 new keys', () => {
    expect(BASE_KEYS).toHaveLength(81)
    expect(NEW_KEYS).toHaveLength(35)
    expect(new Set(ALL_KEYS).size).toBe(116)

    for (const lang of UI_LANGS) {
      const keys = Object.keys(locales[lang])
      expect(keys.sort()).toEqual([...ALL_KEYS].sort())
    }
    expect(Object.keys(locales.en).sort()).toEqual([...ALL_KEYS].sort())
  })

  it('keeps every language key set identical to English', () => {
    const enKeys = Object.keys(locales.en).sort()
    for (const lang of UI_LANGS) {
      expect(Object.keys(locales[lang]).sort()).toEqual(enKeys)
    }
  })

  it('has non-empty strings for every key in every language', () => {
    for (const lang of UI_LANGS) {
      const table: UiStrings = locales[lang]
      for (const key of Object.keys(table) as (keyof UiStrings)[]) {
        const value = table[key]
        expect(typeof value, `${lang}.${key}`).toBe('string')
        expect(value.trim(), `${lang}.${key}`).not.toBe('')
      }
    }
  })

  it('keeps placeholders consistent with English for every key', () => {
    for (const lang of UI_LANGS) {
      for (const key of Object.keys(locales.en) as (keyof UiStrings)[]) {
        expect(
          placeholders(locales[lang][key]),
          `${lang}.${key} placeholders`,
        ).toEqual(placeholders(locales.en[key]))
      }
    }
  })

  it('keeps the {size} placeholder in voiceIntro for all languages', () => {
    for (const lang of UI_LANGS) {
      expect(locales[lang].voiceIntro).toContain('{size}')
    }
  })
})
