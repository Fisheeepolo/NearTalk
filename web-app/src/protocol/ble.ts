import { CHUNK_BYTES, LANGS, MAX_RECORD_BYTES, OP, PIPE_UUID } from './constants'
import { BleInvite, bleSupported, decodeKeyBytes } from './invite'
import { ChatSession, Nt3GuestEngine, SessionEvent } from './nt3'

interface BleCharacteristicLike extends EventTarget {
  properties: { write?: boolean; notify?: boolean }
  value?: DataView
  startNotifications(): Promise<unknown>
  writeValueWithResponse?(data: BufferSource): Promise<void>
  writeValue?(data: BufferSource): Promise<void>
}

interface BleDeviceLike extends EventTarget {
  gatt?: {
    connected?: boolean
    connect(): Promise<{
      disconnect(): void
      getPrimaryService(uuid: string): Promise<{
        getCharacteristic(uuid: string): Promise<BleCharacteristicLike>
      }>
    }>
    disconnect(): void
  }
}

export function connectBle(
  invite: BleInvite,
  lang: string,
  onEvent: (ev: SessionEvent) => void,
  signal?: AbortSignal
): Promise<ChatSession> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(new DOMException('AbortError', 'AbortError'))
      return
    }
    if (!bleSupported()) {
      reject(new DOMException('NotSupportedError', 'NotSupportedError'))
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

    let stopped = false
    let settled = false
    let device: BleDeviceLike | null = null
    let pipe: BleCharacteristicLike | null = null
    let engine: Nt3GuestEngine | null = null
    let writingSince: number | null = null
    let fragmentAt = 0
    let queuedChunks = 0
    let deadline = performance.now() + 90000
    let timer: ReturnType<typeof setInterval> | null = null
    let linger: ReturnType<typeof setTimeout> | null = null
    const rxBuf = new Uint8Array(2 + MAX_RECORD_BYTES)
    let rxSize = 0

    const finish = (
      reason: 'local' | 'left' | 'lost' | 'timeout' | 'protocol' | 'error',
      errName?: string
    ) => {
      if (stopped) return
      stopped = true
      rawKey.fill(0)
      rxBuf.fill(0)
      if (timer) clearInterval(timer)
      if (linger) clearTimeout(linger)
      signal?.removeEventListener('abort', onAbort)
      if (pipe) pipe.removeEventListener('characteristicvaluechanged', onNotify)
      if (device) {
        device.removeEventListener('gattserverdisconnected', onLost)
        try {
          device.gatt?.disconnect()
        } catch {
          // ignore
        }
      }
      const wasReady = engine?.isReady ?? false
      const wasClosing = engine?.isClosing ?? false
      engine?.markStopped()
      pipe = null
      device = null
      if (wasReady) {
        onEvent({ type: 'close', reason: wasClosing ? 'local' : reason })
      } else if (!settled) {
        settled = true
        reject(new DOMException(errName || 'NetworkError', errName || 'NetworkError'))
      }
    }

    const onAbort = () => finish('local', 'AbortError')
    const onLost = () => finish('lost', 'NetworkError')
    const onNotify = (ev: Event) => {
      if (stopped || engine?.isClosing) return
      const target = ev.target as BleCharacteristicLike
      const value = target.value
      if (!value || value.byteLength <= 0 || value.byteLength > CHUNK_BYTES) {
        finish('protocol', 'DataError')
        return
      }
      if (rxSize + value.byteLength > rxBuf.length) {
        finish('protocol', 'DataError')
        return
      }
      rxBuf.set(new Uint8Array(value.buffer, value.byteOffset, value.byteLength), rxSize)
      rxSize += value.byteLength
      fragmentAt = performance.now()
      if (rxSize < 2) return
      const len = new DataView(rxBuf.buffer).getUint16(0)
      if (len < 29 || len > MAX_RECORD_BYTES || rxSize > len + 2) {
        finish('protocol', 'DataError')
        return
      }
      if (rxSize < len + 2) return
      const complete = rxBuf.slice(0, rxSize)
      rxSize = 0
      engine!.acceptFrame(complete)
    }

    signal?.addEventListener('abort', onAbort)

    engine = new Nt3GuestEngine(
      invite.version,
      invite.service,
      lang,
      async (frame, op) => {
        const count = Math.ceil(frame.length / CHUNK_BYTES)
        queuedChunks += count
        if (queuedChunks > 640) {
          finish('error', 'OperationError')
          return
        }
        for (let offset = 0; offset < frame.length; offset += CHUNK_BYTES) {
          if (stopped || !pipe) return
          writingSince = performance.now()
          const part = frame.slice(offset, offset + CHUNK_BYTES)
          if (pipe.writeValueWithResponse) await pipe.writeValueWithResponse(part)
          else if (pipe.writeValue) await pipe.writeValue(part)
          writingSince = null
          queuedChunks--
        }
        if (op === OP.BYE && !stopped) {
          linger = setTimeout(() => finish('local'), 150)
        }
      },
      (peerLang, rank) => {
        deadline = Infinity
        settled = true
        const session: ChatSession = Object.freeze({
          transport: 'ble' as const,
          send: (text: string) => engine!.sendText(text),
          close: () => {
            if (stopped || engine!.isClosing) return
            deadline = performance.now() + 1200
            engine!.leave()
          },
        })
        resolve(session)
        onEvent({ type: 'ready', language: peerLang, rank, transport: 'ble' })
      },
      onEvent,
      (reason, errName) => finish(reason, errName)
    )

    timer = setInterval(() => {
      if (stopped) return
      const now = performance.now()
      if (engine?.isReady && device?.gatt?.connected === false) {
        onLost()
        return
      }
      if (
        now >= deadline ||
        (writingSince !== null && now - writingSince > 6000) ||
        (rxSize > 0 && now - fragmentAt > 6000) ||
        engine?.hasReceiptTimeout(now)
      ) {
        finish('timeout', 'TimeoutError')
      }
    }, 300)

    onEvent({ type: 'stage', stage: 'choosing' })

    // Synchronous requestDevice invocation to preserve user gesture activation.
    const nav = navigator as Navigator & {
      bluetooth: { requestDevice(opts: { filters: Array<{ services: string[] }> }): Promise<BleDeviceLike> }
    }
    nav.bluetooth
      .requestDevice({ filters: [{ services: [invite.service] }] })
      .then(async (picked) => {
        if (stopped) return
        device = picked
        deadline = performance.now() + 15000
        device.addEventListener('gattserverdisconnected', onLost)
        onEvent({ type: 'stage', stage: 'connecting' })
        await engine!.initKey(rawKey)
        if (stopped) return
        const server = await device.gatt!.connect()
        if (stopped) {
          server.disconnect()
          return
        }
        const service = await server.getPrimaryService(invite.service)
        if (stopped) return
        const char = await service.getCharacteristic(PIPE_UUID)
        if (stopped) return
        pipe = char
        if (!pipe.properties.write || !pipe.properties.notify || !(pipe.writeValueWithResponse || pipe.writeValue)) {
          throw new DOMException('NotSupportedError', 'NotSupportedError')
        }
        pipe.addEventListener('characteristicvaluechanged', onNotify)
        await pipe.startNotifications()
        if (stopped) return
        onEvent({ type: 'stage', stage: 'handshake' })
        engine!.startHandshake()
      })
      .catch((err: unknown) => {
        const name = err instanceof Error ? err.name : 'NetworkError'
        finish('error', name)
      })
  })
}
