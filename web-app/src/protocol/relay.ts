import { LANGS, OP } from './constants'
import { RelayInvite, decodeKeyBytes, relaySupported } from './invite'
import { ChatSession, Nt3GuestEngine, SessionEvent } from './nt3'

export class RelayError extends Error {
  constructor(
    public readonly code: string,
    message?: string
  ) {
    super(message || code)
    this.name = code
  }
}

export interface RelayOptions {
  wsUrl: string
}

export function connectRelay(
  invite: RelayInvite,
  lang: string,
  onEvent: (ev: SessionEvent) => void,
  signal: AbortSignal | undefined,
  options: RelayOptions
): Promise<ChatSession> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(new DOMException('AbortError', 'AbortError'))
      return
    }
    if (!relaySupported()) {
      reject(new RelayError('NOT_SUPPORTED', 'WebSocket or WebCrypto unavailable'))
      return
    }
    if (!(LANGS as readonly string[]).includes(lang)) {
      reject(new DOMException('DataError', 'DataError'))
      return
    }

    let rawKey: Uint8Array
    try {
      rawKey = decodeKeyBytes(invite.keyB64Url)
    } catch (err) {
      reject(err)
      return
    }

    let ws: WebSocket | null = null
    let engine: Nt3GuestEngine | null = null
    let stopped = false
    let paired = false
    let settled = false
    let serviceToken = ''
    let translationAvailable = false
    let pingTimer: ReturnType<typeof setInterval> | null = null
    let tickTimer: ReturnType<typeof setInterval> | null = null
    let lingerTimer: ReturnType<typeof setTimeout> | null = null
    let deadline = performance.now() + 15000

    const finish = (
      reason: 'local' | 'left' | 'lost' | 'timeout' | 'protocol' | 'error',
      code?: string
    ) => {
      if (stopped) return
      stopped = true
      rawKey.fill(0)
      if (pingTimer) clearInterval(pingTimer)
      if (tickTimer) clearInterval(tickTimer)
      if (lingerTimer) clearTimeout(lingerTimer)
      signal?.removeEventListener('abort', onAbort)
      const wasReady = engine?.isReady ?? false
      const wasClosing = engine?.isClosing ?? false
      engine?.markStopped()
      if (ws) {
        ws.onopen = ws.onmessage = ws.onerror = ws.onclose = null
        try {
          if (ws.readyState === WebSocket.OPEN) {
            if (wasClosing) ws.send(JSON.stringify({ type: 'leave' }))
            ws.close(1000)
          } else if (ws.readyState === WebSocket.CONNECTING) {
            ws.close()
          }
        } catch {
          // ignore close errors
        }
        ws = null
      }
      if (wasReady) {
        onEvent({ type: 'close', reason: wasClosing ? 'local' : reason, code })
      } else if (!settled) {
        settled = true
        reject(new RelayError(code || reason.toUpperCase()))
      }
    }

    const onAbort = () => finish('local', 'AbortError')
    signal?.addEventListener('abort', onAbort)

    engine = new Nt3GuestEngine(
      'NT3',
      invite.service,
      lang,
      async (frame, op) => {
        if (stopped || !ws || ws.readyState !== WebSocket.OPEN) {
          throw new Error('WebSocket not open')
        }
        ws.send(frame)
        if (op === OP.BYE && !stopped) {
          lingerTimer = setTimeout(() => finish('local'), 150)
        }
      },
      (peerLang, rank) => {
        deadline = Infinity
        settled = true
        const session: ChatSession = Object.freeze({
          transport: 'relay' as const,
          serviceToken,
          send: (text: string) => engine!.sendText(text),
          close: () => {
            if (stopped || engine!.isClosing) return
            deadline = performance.now() + 1200
            engine!.leave()
          },
        })
        resolve(session)
        onEvent({
          type: 'ready',
          language: peerLang,
          rank,
          transport: 'relay',
          serviceToken,
          translationAvailable,
        })
      },
      onEvent,
      (reason, errName) => finish(reason, errName)
    )

    onEvent({ type: 'stage', stage: 'connecting' })

    engine
      .initKey(rawKey)
      .then(() => {
        if (stopped) return
        ws = new WebSocket(options.wsUrl)
        ws.binaryType = 'arraybuffer'

        tickTimer = setInterval(() => {
          if (stopped) return
          const now = performance.now()
          if (now >= deadline || engine?.hasReceiptTimeout(now)) {
            finish('timeout', 'TIMEOUT')
          }
        }, 300)

        ws.onopen = () => {
          if (stopped || !ws) return
          ws.send(
            JSON.stringify({
              type: 'join',
              roomId: invite.roomId,
              role: 'guest',
              ticket: invite.guestTicket,
            })
          )
        }

        ws.onmessage = (msg) => {
          if (stopped) return
          if (typeof msg.data === 'string') {
            let ctrl: {
              type?: string
              code?: string
              reason?: string
              serviceToken?: string
              translationAvailable?: boolean
            }
            try {
              ctrl = JSON.parse(msg.data)
            } catch {
              finish('protocol', 'BAD_JSON')
              return
            }
            if (ctrl.type === 'paired') {
              paired = true
              serviceToken = ctrl.serviceToken || ''
              translationAvailable = Boolean(ctrl.translationAvailable)
              deadline = performance.now() + 15000
              onEvent({ type: 'stage', stage: 'handshake' })
              pingTimer = setInterval(() => {
                if (ws && ws.readyState === WebSocket.OPEN) {
                  ws.send(JSON.stringify({ type: 'ping', ts: Date.now() }))
                }
              }, 20000)
              engine!.startHandshake()
            } else if (ctrl.type === 'rejected') {
              finish('error', ctrl.code || 'REJECTED')
            } else if (ctrl.type === 'peerLeft') {
              finish(ctrl.reason === 'left' ? 'left' : 'lost', ctrl.reason)
            } else if (ctrl.type === 'expired') {
              finish('error', 'ROOM_EXPIRED')
            }
          } else if (msg.data instanceof ArrayBuffer) {
            if (!paired) {
              finish('protocol', 'UNEXPECTED_BINARY')
              return
            }
            engine!.acceptFrame(new Uint8Array(msg.data))
          }
        }

        ws.onerror = () => finish('lost', 'NETWORK_ERROR')
        ws.onclose = () => finish('lost', 'CLOSED')
      })
      .catch(() => finish('error', 'CRYPTO_ERROR'))
  })
}
