import { createI18n, useI18n } from 'vue-i18n'
import en from './locales/en'
import es from './locales/es'
import type {
  AppLocale,
  DateTimeFormatKey,
  DateTimeSchema,
  MessageKey,
  NumberFormatKey,
  NumberSchema,
} from './schema'

export type {
  AppLocale,
  DateTimeFormatKey,
  MessageKey,
  NumberFormatKey,
} from './schema'

export const STORAGE_KEY = 'tidecheck.locale'
export const DEFAULT_LOCALE: AppLocale = 'en'
export const SUPPORTED_LOCALES = ['en', 'es'] as const satisfies readonly AppLocale[]

const dateTimeFormats = {
  en: { short: { year: 'numeric', month: 'short', day: 'numeric' } },
  es: { short: { year: 'numeric', month: 'short', day: 'numeric' } },
} satisfies Record<AppLocale, DateTimeSchema>

const numberFormats = {
  en: { integer: { useGrouping: true, maximumFractionDigits: 0 } },
  es: { integer: { useGrouping: true, maximumFractionDigits: 0 } },
} satisfies Record<AppLocale, NumberSchema>

export type Translate = (key: MessageKey, named?: Record<string, string | number>) => string
export type FormatDate = (value: Date | number | string, key: DateTimeFormatKey) => string
export type FormatNumber = (value: number, key: NumberFormatKey) => string

export function isAppLocale(value: unknown): value is AppLocale {
  return typeof value === 'string' && (SUPPORTED_LOCALES as readonly string[]).includes(value)
}

function readStoredLocale(): AppLocale {
  if (typeof localStorage === 'undefined') return DEFAULT_LOCALE
  const stored = localStorage.getItem(STORAGE_KEY)
  return isAppLocale(stored) ? stored : DEFAULT_LOCALE
}

export function applyDocumentLocale(locale: AppLocale): void {
  if (typeof document !== 'undefined') document.documentElement.lang = locale
}

export function createAppI18n(
  locale: AppLocale = readStoredLocale(),
  syncDocument = true,
) {
  if (syncDocument) applyDocumentLocale(locale)
  return createI18n({
    legacy: false,
    globalInjection: true,
    locale,
    fallbackLocale: DEFAULT_LOCALE,
    messages: { en, es },
    datetimeFormats: dateTimeFormats,
    numberFormats: numberFormats,
  })
}

export const i18n = createAppI18n()

/** Typed facade: unknown message keys and format names are compile errors. */
export function useTidecheckI18n() {
  const { t, d, n, locale } = useI18n({ useScope: 'global' })
  return {
    locale,
    t: t as unknown as Translate,
    d: d as unknown as FormatDate,
    n: n as unknown as FormatNumber,
  }
}
