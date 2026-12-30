import {
  HISTORY_LIMIT,
  LANGS,
  MAX_OUTSTANDING,
  MAX_RECORD_BYTES,
  MAX_TEXT_BYTES,
  MAX_TRANSLATION_BYTES,
  OP,
  hasText,
  isOpusPair,
  modelCode,
} from './constants'

export type SessionEvent =
  | { type: 'stage'; stage: 'choosing' | 'connecting' | 'handshake' }
  | {
      type: 'ready'
      language: string
      rank: number
      transport: 'ble' | 'relay'
      serviceToken?: string
      translationAvailable?: boolean
    }
  | { type: 'text'; id: number; text: string }
  | { type: 'receipt'; id: number }
  | { type: 'translation'; id: number; text: string | null; opus: boolean }
  | { type: 'close'; reason: 'local' | 'left' | 'lost' | 'timeout' | 'protocol' | 'error'; code?: string }

export interface ChatSession {
  readonly transport: 'ble' | 'relay'
  readonly serviceToken?: string
  send(text: string): number
  close(): void
}

function domError(name: string): DOMException {
  return new DOMException(name, name)
}

function check(valid: boolean): void {
  if (!valid) throw domError('DataError')
}

/**
 * Shared NT2/NT3 encrypted protocol engine for Web guest (role 'C').
 * Used identically over BLE (20-byte chunks) and WSS Relay (complete frames).
 */
export class Nt3GuestEngine {
  readonly aadPrefix: string
  readonly encoder = new TextEncoder()
  readonly decoder = new TextDecoder('utf-8', { fatal: true, ignoreBOM: true })

  private key: CryptoKey | null = null
  private sent = 0
  private received = 0
  private expect: number = OP.WELCOME
  private ready = false
  private closing = false
  private stopped = false
  private peerLang = ''
  private peerRank = 0
  private inId = 1
  private outId = 1
  private tx: Promise<void> = Promise.resolve()
  private rx: Promise<void> = Promise.resolve()
  private pendingDecrypt = 0

  readonly outstanding = new Map<number, number>()
  private readonly waitingTranslation = new Set<number>()

  constructor(
    private readonly version: 'NT2' | 'NT3',
    serviceUuid: string,
    private readonly myLang: string,
    private readonly writeFrame: (frame: Uint8Array, op: number) => Promise<void>,
    private readonly onReady: (peerLang: string, rank: number) => void,
    private readonly onEvent: (ev: SessionEvent) => void,
    private readonly onFatal: (reason: 'protocol' | 'lost' | 'left' | 'local' | 'error', errName?: string) => void
  ) {
    this.aadPrefix = `${version}|${serviceUuid}|`
  }

  async initKey(rawKeyBytes: Uint8Array): Promise<void> {
    try {
      const rawBuf = rawKeyBytes.buffer.slice(
        rawKeyBytes.byteOffset,
        rawKeyBytes.byteOffset + rawKeyBytes.byteLength
      ) as ArrayBuffer
      this.key = await crypto.subtle.importKey('raw', rawBuf, 'AES-GCM', false, ['encrypt', 'decrypt'])
    } finally {
      rawKeyBytes.fill(0)
    }
  }

  startHandshake(): void {
    this.expect = OP.WELCOME
    this.enqueue(OP.HELLO, this.encoder.encode(this.myLang))
  }

  get isReady(): boolean {
    return this.ready
  }

  get isStopped(): boolean {
    return this.stopped
  }

  get isClosing(): boolean {
    return this.closing
  }

  hasReceiptTimeout(now: number): boolean {
    if (this.outstanding.size === 0) return false
    const oldest = this.outstanding.values().next().value
    return oldest !== undefined && now - oldest > 16000
  }

  private params(iv: Uint8Array, direction: 'C' | 'H', counter: number): AesGcmParams {
    const additionalData = this.encoder.encode(`${this.aadPrefix}${direction}|${counter}`)
    return {
      name: 'AES-GCM',
      iv: iv as BufferSource,
      additionalData: additionalData as BufferSource,
      tagLength: 128,
    }
  }

  enqueue(op: number, payload: Uint8Array): void {
    if (this.stopped || !this.key) return
    this.tx = this.tx
      .then(async () => {
        if (this.stopped || !this.key) {
          payload.fill(0)
          return
        }
        const plain = new Uint8Array(payload.length + 1)
        plain[0] = op
        plain.set(payload, 1)
        payload.fill(0)
        const iv = crypto.getRandomValues(new Uint8Array(12))
        const cipher = await crypto.subtle.encrypt(this.params(iv, 'C', this.sent++), this.key, plain)
        plain.fill(0)
        const frame = new Uint8Array(14 + cipher.byteLength)
        new DataView(frame.buffer).setUint16(0, frame.length - 2)
        frame.set(iv, 2)
        frame.set(new Uint8Array(cipher), 14)
        await this.writeFrame(frame, op)
      })
      .catch(() => this.onFatal('lost', 'NetworkError'))
  }

  /** Accepts one complete NT3 encrypted frame (including the 2-byte big-endian length header). */
  acceptFrame(fullFrame: Uint8Array): void {
    if (this.stopped || this.closing) return
    try {
      check(fullFrame.byteLength >= 31 && fullFrame.byteLength <= 2 + MAX_RECORD_BYTES)
      const declaredLen = new DataView(fullFrame.buffer, fullFrame.byteOffset, 2).getUint16(0)
      check(declaredLen >= 29 && declaredLen <= MAX_RECORD_BYTES && fullFrame.byteLength === declaredLen + 2)
      check(++this.pendingDecrypt <= 160)
      const body = fullFrame.slice(2)
      this.rx = this.rx
        .then(async () => {
          if (this.stopped || this.closing || !this.key) return
          const iv = body.subarray(0, 12)
          const ciphertext = body.subarray(12)
          const plain = await crypto.subtle.decrypt(
            this.params(iv, 'H', this.received++),
            this.key,
            ciphertext
          )
          this.pendingDecrypt--
          if (!this.stopped && !this.closing) {
            this.consume(new Uint8Array(plain))
          }
        })
        .catch(() => this.onFatal('protocol', 'OperationError'))
    } catch {
      this.onFatal('protocol', 'DataError')
    }
  }

  private consume(plain: Uint8Array): void {
    const type = plain[0]
    const data = plain.subarray(1)
    if (!this.ready) {
      check(type === this.expect)
      if (type === OP.WELCOME) {
        this.peerLang = this.decoder.decode(data)
        check((LANGS as readonly string[]).includes(this.peerLang))
        this.expect = OP.CONFIRM
        this.enqueue(OP.READY, Uint8Array.of(0))
        return
      }
      const rank = data[0]
      check(data.length === 1 && rank <= 2)
      check(rank !== 2 || (this.version === 'NT3' && isOpusPair(this.myLang, this.peerLang)))
      check(rank === 0 || modelCode(this.myLang) !== modelCode(this.peerLang))
      this.peerRank = rank
      this.ready = true
      this.onReady(this.peerLang, rank)
      return
    }
    if (type === OP.BYE) {
      check(data.length === 0)
      this.onFatal('left')
      return
    }
    check(data.length >= 4)
    const id = new DataView(data.buffer, data.byteOffset, 4).getInt32(0)
    check(id > 0)
    if (type === OP.RECEIPT) {
      check(data.length === 4 && this.outstanding.delete(id))
      this.onEvent({ type: 'receipt', id })
    } else if (type === OP.TEXT) {
      check(id === this.inId && data.length > 4 && data.length <= MAX_TEXT_BYTES + 4)
      const raw = this.decoder.decode(data.subarray(4))
      const text = hasText(raw) ? raw : '…'
      this.inId++
      if (this.peerRank > 0) {
        this.waitingTranslation.add(id)
        this.waitingTranslation.delete(id - HISTORY_LIMIT)
      }
      this.enqueue(OP.RECEIPT, data.slice(0, 4))
      this.onEvent({ type: 'text', id, text })
    } else if (type === OP.TRANSLATION || type === OP.OPUS_TRANSLATION) {
      const opus = type === OP.OPUS_TRANSLATION
      check(!opus || (this.peerRank === 2 && data.length > 4))
      check(id < this.inId && data.length <= MAX_TRANSLATION_BYTES + 4)
      if (this.inId - id > HISTORY_LIMIT) return
      check(this.waitingTranslation.delete(id))
      const text = this.decoder.decode(data.subarray(4))
      this.onEvent({ type: 'translation', id, text: hasText(text) ? text : null, opus })
    } else {
      throw domError('DataError')
    }
  }

  sendText(text: string): number {
    if (!this.ready || this.stopped || this.closing) throw domError('InvalidStateError')
    if (this.outstanding.size >= MAX_OUTSTANDING) throw domError('QuotaExceededError')
    check(typeof text === 'string' && text.length <= MAX_TEXT_BYTES && hasText(text))
    check(!/[\ud800-\udfff]/u.test(text))
    const bytes = this.encoder.encode(text)
    check(bytes.length <= MAX_TEXT_BYTES)
    const id = this.outId++
    const payload = new Uint8Array(4 + bytes.length)
    new DataView(payload.buffer).setInt32(0, id)
    payload.set(bytes, 4)
    this.outstanding.set(id, performance.now())
    this.enqueue(OP.TEXT, payload)
    return id
  }

  leave(): void {
    if (this.stopped || this.closing) return
    this.closing = true
    this.enqueue(OP.BYE, new Uint8Array())
  }

  markStopped(): void {
    this.stopped = true
    this.key = null
    this.outstanding.clear()
    this.waitingTranslation.clear()
  }
}
