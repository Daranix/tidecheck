import { createAppI18n, type AppLocale } from '@/i18n'

export function createTestI18n(locale: AppLocale = 'en') {
  return createAppI18n(locale, false)
}
