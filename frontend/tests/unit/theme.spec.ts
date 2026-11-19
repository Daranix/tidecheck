// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  THEME_STORAGE_KEY,
  applyTheme,
  initializeTheme,
  useTheme,
} from '@/composables/useTheme'

describe('useTheme', () => {
  let prefersDark = false
  let listeners: Array<() => void> = []

  beforeEach(() => {
    localStorage.clear()
    document.documentElement.className = ''
    delete document.documentElement.dataset.theme
    prefersDark = false
    listeners = []

    vi.stubGlobal(
      'matchMedia',
      vi.fn().mockImplementation(() => ({
        get matches() {
          return prefersDark
        },
        media: '(prefers-color-scheme: dark)',
        addEventListener: (_event: string, listener: () => void) => {
          listeners.push(listener)
        },
        removeEventListener: vi.fn(),
      })),
    )
  })

  it('applies light and dark classes cleanly and persists preference', () => {
    initializeTheme()
    const { theme, resolvedTheme, setTheme } = useTheme()

    expect(theme.value).toBe('dark')
    expect(resolvedTheme.value).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)

    setTheme('light')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('light')
    expect(resolvedTheme.value).toBe('light')
    expect(document.documentElement.classList.contains('light')).toBe(true)
    expect(document.documentElement.dataset.theme).toBe('light')

    setTheme('dark')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark')
    expect(resolvedTheme.value).toBe('dark')
    expect(document.documentElement.classList.contains('dark')).toBe(true)
    expect(document.documentElement.dataset.theme).toBe('dark')
  })

  it('tracks system preference via matchMedia and ignores explicit overrides', () => {
    const { setTheme, resolvedTheme } = useTheme()
    prefersDark = true
    expect(applyTheme('system')).toBe('dark')

    setTheme('system')
    prefersDark = false
    expect(applyTheme('system')).toBe('light')
    expect(resolvedTheme.value).toBe('light')
  })
})
