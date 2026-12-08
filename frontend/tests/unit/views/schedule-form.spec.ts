// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import ScheduleFormSheet from '@/components/schedules/ScheduleFormSheet.vue'

describe('ScheduleFormSheet', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('defaults ScheduleFormSheet to All images and filters images inside ScheduleImagePickerDialog', async () => {
    const i18n = createTestI18n('en')
    const { useImagesStore } = await import('@/stores/images')
    const imagesStore = useImagesStore()
    mockedApiFetch.mockResolvedValue([
      {
        id: '1',
        reference: 'alpine:3.20',
        digest: null,
        sourceType: 'REGISTRY',
        architecture: 'amd64',
        sizeBytes: null,
        status: 'ACTIVE',
        createdAt: '2026-11-18T10:00:00Z',
      },
      {
        id: '2',
        reference: 'nginx:1.27',
        digest: null,
        sourceType: 'ARCHIVE',
        architecture: 'arm64',
        sizeBytes: null,
        status: 'ACTIVE',
        createdAt: '2026-11-18T10:05:00Z',
      },
    ])
    await imagesStore.load()

    const wrapper = mount(ScheduleFormSheet, {
      props: { open: true, schedule: null },
      global: { plugins: [i18n] },
    })
    await flushPromises()

    const trigger = document.body.querySelector('#schedule-image') as HTMLButtonElement | null
    expect(trigger).toBeTruthy()
    expect(trigger!.textContent).toContain('All images')

    trigger!.click()
    await flushPromises()

    expect(document.body.textContent).toContain('Select target image')
    expect(document.body.querySelector('[data-testid="schedule-image-option-all"]')).toBeTruthy()

    const searchInput = document.body.querySelector('#schedule-image-search') as HTMLInputElement | null
    expect(searchInput).toBeTruthy()
    searchInput!.value = 'nginx'
    searchInput!.dispatchEvent(new Event('input'))
    await flushPromises()

    expect(document.body.querySelector('[data-testid="schedule-image-option-1"]')).toBeFalsy()
    const nginxOption = document.body.querySelector('[data-testid="schedule-image-option-2"]') as HTMLButtonElement | null
    expect(nginxOption).toBeTruthy()

    nginxOption!.click()
    await flushPromises()

    expect(trigger!.textContent).toContain('nginx:1.27')
    wrapper.unmount()
  })

})
