import { readonly, shallowRef } from 'vue'

export type ThemePreference = 'system' | 'light' | 'dark'
export type ResolvedTheme = 'light' | 'dark'

export const THEME_STORAGE_KEY = 'tidecheck.theme'

/** Fresh installs start in dark mode; an explicit choice in the toggle wins afterwards. */
export const DEFAULT_THEME: ThemePreference = 'dark'

const preference = shallowRef<ThemePreference>(DEFAULT_THEME)
const resolvedTheme = shallowRef<ResolvedTheme>('dark')
let listenerBound = false

export function isThemePreference(value: unknown): value is ThemePreference {
  return value === 'system' || value === 'light' || value === 'dark'
}

function readStoredPreference(): ThemePreference {
  if (typeof localStorage === 'undefined') return DEFAULT_THEME
  const stored = localStorage.getItem(THEME_STORAGE_KEY)
  return isThemePreference(stored) ? stored : DEFAULT_THEME
}

function systemPrefersDark(): boolean {
  if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
    return false
  }
  return window.matchMedia('(prefers-color-scheme: dark)').matches
}

function resolveTheme(pref: ThemePreference): ResolvedTheme {
  if (pref === 'dark') return 'dark'
  if (pref === 'light') return 'light'
  return systemPrefersDark() ? 'dark' : 'light'
}

export function applyTheme(pref: ThemePreference): ResolvedTheme {
  const nextResolved = resolveTheme(pref)
  resolvedTheme.value = nextResolved
  if (typeof document !== 'undefined') {
    const root = document.documentElement
    root.classList.remove('light', 'dark')
    root.classList.add(nextResolved)
    root.dataset.theme = nextResolved
  }
  return nextResolved
}

export function initializeTheme(): void {
  const stored = readStoredPreference()
  preference.value = stored
  applyTheme(stored)

  if (!listenerBound && typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
    listenerBound = true
    const media = window.matchMedia('(prefers-color-scheme: dark)')
    media.addEventListener('change', () => {
      if (preference.value === 'system') {
        applyTheme('system')
      }
    })
  }
}

export function useTheme() {
  function setTheme(next: ThemePreference): void {
    preference.value = next
    if (typeof localStorage !== 'undefined') {
      localStorage.setItem(THEME_STORAGE_KEY, next)
    }
    applyTheme(next)
  }

  return {
    theme: readonly(preference),
    resolvedTheme: readonly(resolvedTheme),
    setTheme,
  }
}
