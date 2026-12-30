export const PIPE_UUID = 'c559c978-1a29-438d-a829-30b6304b7801'

export const OP = {
  HELLO: 1,
  WELCOME: 2,
  READY: 3,
  CONFIRM: 4,
  TEXT: 5,
  RECEIPT: 6,
  BYE: 7,
  TRANSLATION: 8,
  BACKUP: 9,
  OPUS_TRANSLATION: 10,
} as const

export const CHUNK_BYTES = 20
export const MAX_TEXT_BYTES = 600
export const MAX_TRANSLATION_BYTES = 1800
export const MAX_RECORD_BYTES = 33 + MAX_TRANSLATION_BYTES
export const HISTORY_LIMIT = 150
export const MAX_OUTSTANDING = 4

export const LANGS = Object.freeze([
  'zh-Hans', 'zh-Hant', 'en', 'ja', 'ko', 'fr', 'de', 'es', 'it', 'pt', 'ru', 'ar',
  'hi', 'id', 'th', 'vi', 'tr', 'nl', 'pl', 'uk', 'ms', 'fa', 'bn', 'sv',
  'af', 'sq', 'be', 'bg', 'ca', 'hr', 'cs', 'da', 'eo', 'et', 'fi', 'gl',
  'ka', 'el', 'gu', 'ht', 'he', 'hu', 'is', 'ga', 'kn', 'lt', 'lv', 'mk',
  'mr', 'mt', 'no', 'ro', 'sk', 'sl', 'sw', 'tl', 'ta', 'te', 'ur', 'cy',
] as const)

export const NAMES = Object.freeze([
  '简体中文', '繁體中文', 'English', '日本語', '한국어', 'Français',
  'Deutsch', 'Español', 'Italiano', 'Português', 'Русский', 'العربية',
  'हिन्दी', 'Bahasa Indonesia', 'ไทย', 'Tiếng Việt', 'Türkçe', 'Nederlands',
  'Polski', 'Українська', 'Bahasa Melayu', 'فارسی', 'বাংলা', 'Svenska',
  'Afrikaans', 'Shqip', 'Беларуская', 'Български', 'Català', 'Hrvatski',
  'Čeština', 'Dansk', 'Esperanto', 'Eesti', 'Suomi', 'Galego',
  'ქართული', 'Ελληνικά', 'ગુજરાતી', 'Kreyòl ayisyen', 'עברית', 'Magyar',
  'Íslenska', 'Gaeilge', 'ಕನ್ನಡ', 'Lietuvių', 'Latviešu', 'Македонски',
  'मराठी', 'Malti', 'Norsk', 'Română', 'Slovenčina', 'Slovenščina',
  'Kiswahili', 'Filipino', 'தமிழ்', 'తెలుగు', 'اردو', 'Cymraeg',
] as const)

export const ONLINE_TRANSLATION_LANGS = new Set<string>([
  'zh-Hans', 'zh-Hant', 'en', 'ja', 'ko', 'fr', 'de', 'es', 'ru', 'pt', 'it',
])

export function languageName(tag: string): string {
  const idx = (LANGS as readonly string[]).indexOf(tag)
  return idx >= 0 ? NAMES[idx] : tag
}

// Fixed wire whitespace rule shared across Java, Swift, Python, and Web.
export function hasText(s: string): boolean {
  return /[^\x00-\x20\u0085\u00a0\u1680\u2000-\u200b\u2028\u2029\u202f\u205f\u3000\ufeff]/.test(s)
}

export function utf8Bytes(s: string): number {
  return new TextEncoder().encode(s).length
}

export function modelCode(lang: string): string {
  return lang.startsWith('zh-') ? 'zh' : lang
}

export function isOpusPair(a: string, b: string): boolean {
  return (a === 'zh-Hans' && b === 'en') || (a === 'en' && b === 'zh-Hans')
}

export function missingDetails(original: string, translated: string): string {
  const digits = (s: string) =>
    s.normalize('NFKC').replace(/[٠-٩۰-۹०-९০-৯૦-૯೦-೯౦-౯௦-௯๐-๙]/g, (c) => {
      const n = c.charCodeAt(0)
      for (const z of [0x660, 0x6f0, 0x966, 0x9e6, 0xae6, 0xce6, 0xc66, 0xbe6, 0xe50]) {
        if (n >= z && n < z + 10) return String(n - z)
      }
      return c
    })
  function tokens(s: string, pattern: RegExp): Set<string> {
    const result = new Set<string>()
    const normalized = digits(s)
    let m: RegExpExecArray | null
    while ((m = pattern.exec(normalized))) {
      result.add(m[1] ? m[1].toUpperCase() + m[2] : m[3].padStart(2, '0') + ':' + m[4])
    }
    return result
  }
  const src = tokens(
    original,
    /(?:^|[^A-Za-z0-9])([A-Z]{1,3})([0-9]{1,4})(?![A-Za-z0-9])|(?:^|\D)([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9])/g
  )
  if (!src.size) return ''
  const target = tokens(
    translated,
    /(?:^|[^A-Za-z0-9])([A-Za-z]{1,3})[\s-]*([0-9]{1,4})(?![A-Za-z0-9]|\s*:\s*[0-9])|(?:^|\D)([01]?[0-9]|2[0-3])\s*:\s*([0-5][0-9])(?![0-9])/g
  )
  const absent = [...src].filter((v) => !target.has(v))
  return absent.slice(0, 4).join(' · ') + (absent.length > 4 ? ' · …' : '')
}

export type SafetyHint = 'none' | 'ambiguous' | 'tone' | 'currency'

export function safetyWarning(original: string, translated: string): SafetyHint {
  if (/^excuse\s+me[.!?\s。！？…]*$/i.test(original.trim())) return 'ambiguous'
  if (/傻[逼比]|你有病吧|\b(idiot|asshole|dumbass|dickhead)\b/i.test(original + ' ' + translated)) {
    return 'tone'
  }
  if (/[¥$€£元]|\b(?:cny|usd|eur|gbp|dollars?|yuan|rmb|euros?|yen|won)\b/i.test(original + ' ' + translated)) {
    return 'currency'
  }
  return 'none'
}
