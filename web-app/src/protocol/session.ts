import { ParsedInvite } from './invite'
import { connectBle } from './ble'
import { connectRelay } from './relay'
import { ChatSession, SessionEvent } from './nt3'

export function openSession(
  invite: ParsedInvite,
  language: string,
  onEvent: (ev: SessionEvent) => void,
  signal: AbortSignal | undefined,
  wsUrl: string
): Promise<ChatSession> {
  if (invite.kind === 'ble') {
    return connectBle(invite, language, onEvent, signal)
  }
  return connectRelay(invite, language, onEvent, signal, { wsUrl })
}
