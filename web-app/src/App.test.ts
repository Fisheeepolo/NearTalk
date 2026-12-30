import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { nextTick } from 'vue'
import App from './App.vue'
import type { SessionEvent } from './protocol/nt3'
import { openSession } from './protocol/session'
import { translateOnline } from './services/api'

vi.mock('./protocol/invite', () => ({
  bleSupported: () => false, relaySupported: () => true,
  parseInvite: () => ({ kind: 'relay' }),
}))
vi.mock('./protocol/session', () => ({ openSession: vi.fn() }))
vi.mock('./services/api', () => ({
  resolveApiBase: () => '', resolveRelayWsUrl: () => '',
  fetchCapabilities: () => Promise.resolve({ relay: { enabled: true }, translation: { available: true } }),
  translateOnline: vi.fn(),
}))

describe('guest transitions and session state', () => {
  let view: VueWrapper
  let event: (ev: SessionEvent) => void
  const close = vi.fn()
  const send = vi.fn(() => 1)
  beforeEach(async () => {
    vi.clearAllMocks()
    vi.mocked(translateOnline).mockImplementation(() => new Promise(() => {}))
    vi.mocked(openSession).mockImplementation(async (_, lang, callback) => {
      event = callback
      event({ type: 'ready', language: lang === 'en' ? 'zh-Hans' : 'en', transport: 'relay', rank: 0, serviceToken: 'fixture' })
      return { transport: 'relay', close, send }
    })
    view = mount(App, { attachTo: document.body })
    await nextTick()
    await view.get('[data-testid="join-btn"]').trigger('click')
    await flushPromises()
  })
  afterEach(() => {
    view.unmount()
    vi.restoreAllMocks()
  })

  it('preserves the active chat and unsubmitted text across a theme change', async () => {
    const input = view.get('textarea')
    await input.setValue('keep this')
    const oldTheme = document.documentElement.dataset.theme
    await view.get('[data-testid="chat-theme-toggle"]').trigger('click')
    await flushPromises()
    expect(document.documentElement.dataset.theme).not.toBe(oldTheme)
    expect(view.get('textarea').element).toBe(input.element)
    expect(input.element.value).toBe('keep this')
    expect(close).not.toHaveBeenCalled()
    expect(send).not.toHaveBeenCalled()
  })

  it('changes theme immediately without a transition when reduced motion is requested', async () => {
    vi.spyOn(window, 'matchMedia').mockReturnValue({ matches: true } as MediaQueryList)
    const root = document.documentElement
    const initial = root.dataset.theme
    const toggle = view.get('[data-testid="chat-theme-toggle"]')
    await toggle.trigger('click')
    expect(root.dataset.theme).not.toBe(initial)
    expect(root.classList.contains('theme-fade')).toBe(false)
    await toggle.trigger('click')
    expect(root.dataset.theme).toBe(initial)
  })

  it('stops translating, marks only unconfirmed messages unknown and keeps the draft on loss', async () => {
    const input = view.get('textarea')
    await input.setValue('outbound')
    await input.trigger('keydown', { key: 'Enter' })
    await input.setValue('keep this')
    event({ type: 'text', id: 1, text: 'incoming' })
    await nextTick()
    expect(view.find('.translating-dots').exists()).toBe(true)
    event({ type: 'close', reason: 'lost' })
    await nextTick()
    expect(view.get('.unknown').text()).toBeTruthy()
    expect(view.find('.translating-dots').exists()).toBe(false)
    expect(input.element.value).toBe('keep this')
    expect(view.get('[data-testid="send-btn"]').attributes('disabled')).toBeDefined()
    await input.trigger('keydown', { key: 'Enter' })
    expect(send).toHaveBeenCalledTimes(1)
  })

  it('removes retry when online translation is switched off', async () => {
    vi.mocked(translateOnline).mockRejectedValueOnce(new Error('timeout'))
    event({ type: 'text', id: 1, text: 'incoming' })
    await flushPromises()
    expect(view.find('[data-testid="retry-trans-btn"]').exists()).toBe(true)
    await view.get('[data-testid="chat-online-trans-toggle"]').trigger('click')
    expect(view.find('[data-testid="retry-trans-btn"]').exists()).toBe(false)
    expect(view.get('.bubble-original').text()).toBe('incoming')
  })

  it('cancels end with Escape and closes only on explicit confirmation', async () => {
    const end = view.get('[data-testid="end-chat-btn"]')
    await end.trigger('click')
    await view.get('.end-actions .btn-secondary').trigger('keydown', { key: 'Escape' })
    expect(close).not.toHaveBeenCalled()
    expect(view.find('.end-actions').exists()).toBe(false)
    await end.trigger('click')
    await view.get('[data-testid="confirm-leave-btn"]').trigger('click')
    expect(close).toHaveBeenCalledTimes(1)
    expect(view.find('[data-view="finished"]').exists()).toBe(true)
    expect(view.find('.chat-shell').exists()).toBe(false)
  })

  it('dismisses enlarged text when the other side leaves', async () => {
    event({ type: 'text', id: 1, text: 'original' })
    event({ type: 'translation', id: 1, text: 'translation', opus: true })
    await nextTick()
    await view.get('.bubble-actions button').trigger('click')
    expect(view.get('.large-stage').text()).toContain('translation')
    event({ type: 'close', reason: 'left' })
    await nextTick()
    expect(view.find('.large-stage').exists()).toBe(false)
    expect(view.find('[data-view="left"]').exists()).toBe(true)
  })
})
