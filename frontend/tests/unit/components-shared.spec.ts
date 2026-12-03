// @vitest-environment jsdom
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import DonutChart from '@/components/charts/DonutChart.vue'
import HorizontalBarChart from '@/components/charts/HorizontalBarChart.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import LocaleSelector from '@/components/shared/LocaleSelector.vue'
import ScanDiagnostics from '@/components/shared/ScanDiagnostics.vue'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import ThemeToggle from '@/components/shared/ThemeToggle.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Button } from '@/components/ui/button'
import { focusFirstInvalidField } from '@/lib/zod-schema'
import NotFoundView from '@/views/NotFoundView.vue'
import { createTestI18n } from '../support/i18n'

describe('Shared UI components and helpers', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    vi.stubGlobal(
      'matchMedia',
      vi.fn().mockImplementation(() => ({
        matches: false,
        media: '(prefers-color-scheme: dark)',
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
      })),
    )
  })

  it('renders SeverityBadge across severities with icon and label', () => {
    const i18n = createTestI18n('en')
    const wrapper = mount(SeverityBadge, {
      props: { severity: 'CRITICAL' },
      global: { plugins: [i18n] },
    })
    expect(wrapper.text()).toContain('CRITICAL')
    expect(wrapper.find('svg').exists()).toBe(true)
  })

  it('renders JobStatusBadge states including running spinner', () => {
    const i18n = createTestI18n('en')
    const running = mount(JobStatusBadge, {
      props: { status: 'RUNNING' },
      global: { plugins: [i18n] },
    })
    expect(running.text()).toContain('Running')

    const failed = mount(JobStatusBadge, {
      props: { status: 'FAILED' },
      global: { plugins: [i18n] },
    })
    expect(failed.text()).toContain('Failed')
  })

  it('renders TimestampCell for valid and missing timestamps', () => {
    const i18n = createTestI18n('en')
    const valid = mount(TimestampCell, {
      props: { value: '2026-11-18T10:00:00Z', mode: 'short' },
      global: { plugins: [i18n] },
    })
    const timeEl = valid.find('time')
    expect(timeEl.exists()).toBe(true)
    expect(timeEl.attributes('datetime')).toBe('2026-11-18T10:00:00.000Z')

    const empty = mount(TimestampCell, {
      props: { value: null, mode: 'datetime' },
      global: { plugins: [i18n] },
    })
    expect(empty.text()).toBe('—')
  })

  it('adds hover titles to labelled buttons and chart data', () => {
    const i18n = createTestI18n('en')
    const iconButton = mount(Button, {
      attrs: { 'aria-label': 'Refresh results' },
      props: { size: 'icon' },
      global: { plugins: [i18n] },
    })
    expect(iconButton.get('button').attributes('data-state')).toBe('closed')
    expect(iconButton.get('button').attributes('title')).toBeUndefined()

    const donut = mount(DonutChart, {
      props: {
        ariaLabel: 'Findings by severity',
        segments: [{ id: 'critical', label: 'Critical', value: 2, color: 'red' }],
      },
      global: { plugins: [i18n] },
    })
    expect(donut.get('circle title').text()).toBe('Critical: 2 (100%)')

    const bars = mount(HorizontalBarChart, {
      props: {
        ariaLabel: 'Top components',
        items: [{ id: 'openssl', label: 'openssl', value: 2, color: 'red' }],
      },
      global: { plugins: [i18n] },
    })
    expect(bars.findAll('[title]').some((node) => node.attributes('title') === 'openssl: 2')).toBe(true)
  })

  it('splits scan diagnostics into causes and supports truncation', () => {
    const i18n = createTestI18n('en')

    const full = mount(ScanDiagnostics, {
      props: { message: 'trivy: exit code 1 | grype: timeout |  ' },
      global: { plugins: [i18n] },
    })
    expect(full.findAll('li')).toHaveLength(2)
    expect(full.text()).toContain('trivy: exit code 1')
    expect(full.text()).toContain('grype: timeout')

    const empty = mount(ScanDiagnostics, {
      props: { message: null },
      global: { plugins: [i18n] },
    })
    expect(empty.findAll('li')).toHaveLength(0)

    const truncated = mount(ScanDiagnostics, {
      props: { message: 'trivy: exit code 1 | grype: timeout', truncate: true },
      global: { plugins: [i18n] },
    })
    expect(truncated.findAll('li')).toHaveLength(0)
    expect(truncated.find('[title]').attributes('title')).toBe('trivy: exit code 1 | grype: timeout')
  })

  it('renders ThemeToggle and LocaleSelector and NotFoundView', () => {
    const i18n = createTestI18n('en')
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/', component: { template: '<div />' } }],
    })

    const themeWrapper = mount(ThemeToggle, { global: { plugins: [i18n] } })
    expect(themeWrapper.findAll('button[data-slot="toggle-group-item"]').length).toBe(3)

    const localeWrapper = mount(LocaleSelector, { global: { plugins: [i18n] } })
    expect(localeWrapper.find('[role="combobox"]').exists()).toBe(true)

    const notFound = mount(NotFoundView, { global: { plugins: [i18n, router] } })
    expect(notFound.text()).toContain('Page not found')
  })

  it('renders ConfirmDeleteDialog and emits confirm action', async () => {
    const i18n = createTestI18n('en')
    const wrapper = mount(ConfirmDeleteDialog, {
      props: {
        open: true,
        title: 'Delete target',
        description: 'Confirm deletion?',
      },
      global: {
        plugins: [i18n],
        stubs: {
          AlertDialog: { props: ['open'], template: '<div v-if="open"><slot /></div>' },
          AlertDialogContent: { template: '<div><slot /></div>' },
          AlertDialogHeader: { template: '<div><slot /></div>' },
          AlertDialogTitle: { template: '<h2><slot /></h2>' },
          AlertDialogDescription: { template: '<p><slot /></p>' },
          AlertDialogFooter: { template: '<div><slot /></div>' },
          AlertDialogCancel: { template: '<button type="button"><slot /></button>' },
          AlertDialogAction: { template: '<button type="button" data-testid="confirm-delete-action"><slot /></button>' },
        },
      },
    })

    await wrapper.get('[data-testid="confirm-delete-action"]').trigger('click')
    expect(wrapper.emitted('confirm')).toHaveLength(1)
  })

  it('focuses the first invalid form field on failed submission', () => {
    const form = document.createElement('form')
    const first = document.createElement('input')
    first.name = 'username'
    const second = document.createElement('input')
    second.setAttribute('aria-invalid', 'true')
    form.append(first, second)
    document.body.append(form)

    const firstFocus = vi.spyOn(first, 'focus')
    focusFirstInvalidField(form, { username: 'Required' })
    expect(firstFocus).toHaveBeenCalledTimes(1)

    const secondFocus = vi.spyOn(second, 'focus')
    focusFirstInvalidField(form, { unknownField: 'Invalid' })
    expect(secondFocus).toHaveBeenCalledTimes(1)

    form.remove()
  })
})
