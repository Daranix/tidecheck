import { computed } from 'vue'
import {
  applyDocumentLocale,
  DEFAULT_LOCALE,
  isAppLocale,
  STORAGE_KEY,
  SUPPORTED_LOCALES,
  useTidecheckI18n,
  type AppLocale,
} from '@/i18n'

export const LOCALE_NAMES: Record<AppLocale, string> = {
  en: 'English',
  es: 'Español',
}

export function useLocale() {
  const { locale } = useTidecheckI18n()

  const current = computed<AppLocale>(() =>
    isAppLocale(locale.value) ? locale.value : DEFAULT_LOCALE,
  )

  function setLocale(next: AppLocale): void {
    locale.value = next
    if (typeof localStorage !== 'undefined') localStorage.setItem(STORAGE_KEY, next)
    applyDocumentLocale(next)
  }

  return {
    locale: current,
    locales: SUPPORTED_LOCALES,
    localeNames: LOCALE_NAMES,
    setLocale,
  }
}
