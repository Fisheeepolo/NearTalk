import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ChatView, { type ChatMessageItem } from './ChatView.vue'
import { locales } from '../i18n/locales'

function makeVoiceState() {
  return {
    phase: 'idle' as const,
    notice: '',
    progress: 0,
    remainingSec: 15,
    needConfirmSize: null,
    supported: true,
    prepared: false,
  }
}

describe('ChatView critical states (R3, R10, R12)', () => {
  it('renders online translation source, timeout banner, and disconnected delivery-unknown state', async () => {
    const messages: ChatMessageItem[] = [
      {
        key: '1:out:1',
        id: 1,
        direction: 'out',
        original: 'Hello',
        delivery: 'delivered',
        translation: null,
        translationSource: 'none',
        translationState: 'idle',
      },
      {
        key: '1:out:2',
        id: 2,
        direction: 'out',
        original: 'Unconfirmed message',
        delivery: 'unknown',
        translation: null,
        translationSource: 'none',
        translationState: 'idle',
      },
      {
        key: '1:in:1',
        id: 1,
        direction: 'in',
        original: '去市中心的巴士几点发车？',
        translation: 'What time does the bus to downtown leave?',
        translationSource: 'online',
        translationState: 'ready',
      },
      {
        key: '1:in:2',
        id: 2,
        direction: 'in',
        original: '登机口改到B17了',
        translation: null,
        translationSource: 'none',
        translationState: 'failed',
      },
    ]

    const wrapper = mount(ChatView, {
      props: {
        transport: 'relay',
        myLang: 'en',
        peerLang: 'zh-Hans',
        hostRank: 2,
        disconnected: false,
        disconnectReason: '',
        onlineTransEnabled: true,
        onlineTransTimedOut: true,
        messages,
        draft: 'Kept draft text',
        pendingCount: 0,
        voiceState: makeVoiceState(),
        theme: 'dark',
        t: locales['zh-Hans'],
      },
    })

    // Online translation source shown clearly
    expect(wrapper.find('[data-testid="msg-in-1"] [data-testid="trans-source"]').text()).toContain('M2M100')
    // Timeout banner and retry button present
    expect(wrapper.find('[data-testid="timeout-banner"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="retry-trans-btn"]').exists()).toBe(true)
    // Delivered vs unknown delivery statuses separated
    expect(wrapper.find('[data-testid="msg-out-1"] [data-testid="delivery-status"]').text()).toContain('已送达')
    expect(wrapper.find('[data-testid="msg-out-2"] [data-testid="delivery-status"]').text()).toContain('送达未知')

    // Switch to disconnected -> banner shown, draft preserved, send button disabled
    await wrapper.setProps({ disconnected: true })
    expect(wrapper.find('[data-testid="disconnected-banner"]').exists()).toBe(true)
    expect((wrapper.find('[data-testid="chat-input"]').element as HTMLTextAreaElement).value).toBe('Kept draft text')
    expect((wrapper.find('[data-testid="send-btn"]').element as HTMLButtonElement).disabled).toBe(true)
  })
})
