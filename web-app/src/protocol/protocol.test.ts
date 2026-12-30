import { describe, expect, it } from 'vitest'
import { parseInvite } from './invite'
import { hasText, missingDetails, utf8Bytes, safetyWarning } from './constants'

describe('Invitation parser & protocol guards', () => {
  const uuid = '12345678-abcd-4567-89ab-123456789abc'
  const key = 'A'.repeat(42) + 'A'

  it('parses valid NT2 and NT3 BLE invites strictly', () => {
    const nt3 = parseInvite(`NT3:${uuid}:${key}`)
    expect(nt3).toEqual({
      kind: 'ble',
      raw: `NT3:${uuid}:${key}`,
      version: 'NT3',
      service: uuid,
      keyB64Url: key,
    })
    const nt2 = parseInvite(`NT2:${uuid}:${key}`)
    expect(nt2?.kind).toBe('ble')
    expect(nt2?.version).toBe('NT2')
    expect(parseInvite(`NT1:${uuid}:${key}`)).toBeNull()
    expect(parseInvite(`NT3:${uuid}:${'A'.repeat(42)}B`)).toBeNull()
  })

  it('parses valid R1 relay invites separately from BLE', () => {
    const roomId = 'abcdefghijklmnopqrstuv'
    const ticket = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-abcde'
    const raw = `R1:${roomId}:${ticket}:${uuid}:${key}`
    const parsed = parseInvite(raw)
    expect(parsed).toEqual({
      kind: 'relay',
      raw,
      version: 'NT3',
      roomId,
      guestTicket: ticket,
      service: uuid,
      keyB64Url: key,
    })
    expect(parseInvite(`R1:short:${ticket}:${uuid}:${key}`)).toBeNull()
  })

  it('enforces shared whitespace, byte budget, and detail checks', () => {
    expect(hasText(' \u3000\u00a0\ufeff ')).toBe(false)
    expect(hasText('你好')).toBe(true)
    expect(utf8Bytes('中'.repeat(200))).toBe(600)
    expect(missingDetails('登机口改到B17了，14:05起飞', 'Gate changed to B7 at 14:05')).toBe('B17')
    expect(safetyWarning('The fare is 18 euros', '车费18欧元')).toBe('currency')
    expect(safetyWarning('Excuse me.', '打扰一下。')).toBe('ambiguous')
  })
})
