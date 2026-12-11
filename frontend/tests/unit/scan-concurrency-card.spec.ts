// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import ScanConcurrencyCard from '@/components/settings/ScanConcurrencyCard.vue'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return {
    ...actual,
    apiFetch: vi.fn(),
  }
})

const mockedApiFetch = vi.mocked(apiFetch)

describe('ScanConcurrencyCard', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('shows the effective value and pending queue, then saves a new value', async () => {
    const auth = useAuthStore()
    auth.role = 'ADMIN'
    auth.username = 'admin'

    mockedApiFetch
      .mockResolvedValueOnce({ maxConcurrentScans: 4, pendingScans: 7, runningScans: 2 })
      .mockResolvedValueOnce({ maxConcurrentScans: 3, pendingScans: 6, runningScans: 2 })

    const wrapper = mount(ScanConcurrencyCard)
    await flushPromises()

    expect(mockedApiFetch).toHaveBeenNthCalledWith(1, '/settings/scan')
    expect(wrapper.text()).toContain('Effective value: 4')
    expect(wrapper.text()).toContain('7 queued')

    await wrapper.get<HTMLInputElement>('#settings-scan-concurrency').setValue('3')
    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(mockedApiFetch).toHaveBeenNthCalledWith(2, '/settings/scan', {
      method: 'PUT',
      body: JSON.stringify({ maxConcurrentScans: 3 }),
    })
    expect(wrapper.text()).toContain('Effective value: 3')
  })

  it('keeps the input and save button disabled for non-admins', async () => {
    const auth = useAuthStore()
    auth.role = 'MEMBER'
    auth.username = 'ada'

    mockedApiFetch.mockResolvedValue({ maxConcurrentScans: 5, pendingScans: 0, runningScans: 0 })

    const wrapper = mount(ScanConcurrencyCard)
    await flushPromises()

    expect(wrapper.get<HTMLInputElement>('#settings-scan-concurrency').element.disabled).toBe(true)
    expect(wrapper.get<HTMLButtonElement>('button[type="submit"]').element.disabled).toBe(true)
  })
})
