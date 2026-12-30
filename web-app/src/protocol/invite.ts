export interface BleInvite {
  kind: 'ble'
  raw: string
  version: 'NT2' | 'NT3'
  service: string
  keyB64Url: string
}

export interface RelayInvite {
  kind: 'relay'
  raw: string
  version: 'NT3'
  roomId: string
  guestTicket: string
  service: string
  keyB64Url: string
}

export type ParsedInvite = BleInvite | RelayInvite

const BLE_RE =
  /^(NT[23]):([0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}):([A-Za-z0-9_-]{42}[AEIMQUYcgkosw048])$/

const RELAY_RE =
  /^R1:([A-Za-z0-9_-]{16,32}):([A-Za-z0-9_-]{32,48}):([0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}):([A-Za-z0-9_-]{42}[AEIMQUYcgkosw048])$/

export function parseInvite(raw: string | null | undefined): ParsedInvite | null {
  if (typeof raw !== 'string' || raw.length > 256) return null
  if (raw.length === 84) {
    const m = BLE_RE.exec(raw)
    if (!m) return null
    return {
      kind: 'ble',
      raw,
      version: m[1] as 'NT2' | 'NT3',
      service: m[2],
      keyB64Url: m[3],
    }
  }
  const r = RELAY_RE.exec(raw)
  if (r) {
    return {
      kind: 'relay',
      raw,
      version: 'NT3',
      roomId: r[1],
      guestTicket: r[2],
      service: r[3],
      keyB64Url: r[4],
    }
  }
  return null
}

export function decodeKeyBytes(keyB64Url: string): Uint8Array {
  const std = keyB64Url.replace(/-/g, '+').replace(/_/g, '/') + '='
  const bin = atob(std)
  const out = new Uint8Array(bin.length)
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i)
  if (out.length !== 32) throw new DOMException('DataError', 'DataError')
  return out
}

export function cryptoSupported(): boolean {
  try {
    return (
      typeof isSecureContext !== 'undefined' &&
      isSecureContext &&
      typeof crypto !== 'undefined' &&
      typeof crypto.subtle?.importKey === 'function' &&
      typeof crypto.getRandomValues === 'function' &&
      typeof TextEncoder !== 'undefined' &&
      typeof TextDecoder !== 'undefined'
    )
  } catch {
    return false
  }
}

export function bleSupported(): boolean {
  try {
    const nav = navigator as Navigator & { bluetooth?: { requestDevice?: unknown } }
    return cryptoSupported() && typeof nav.bluetooth?.requestDevice === 'function'
  } catch {
    return false
  }
}

export function relaySupported(): boolean {
  try {
    return cryptoSupported() && typeof WebSocket !== 'undefined' && typeof fetch === 'function'
  } catch {
    return false
  }
}
