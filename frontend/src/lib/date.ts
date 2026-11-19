import {
  differenceInSeconds,
  format,
  formatDistanceToNow,
  formatDuration,
  intervalToDuration,
  isValid,
  parseISO,
  toDate,
  type Locale,
} from 'date-fns'
import { enUS, es } from 'date-fns/locale'
import type { AppLocale } from '@/i18n/schema'

const DATE_FNS_LOCALES: Record<AppLocale, Locale> = {
  en: enUS,
  es,
}

export type DateInput = string | number | Date | null | undefined

/** Parses ISO strings, epoch timestamps, or Date instances into a validated Date, or null. */
export function parseTimestamp(value: DateInput): Date | null {
  if (value === null || value === undefined || value === '') return null
  let parsed: Date
  if (typeof value === 'string') {
    parsed = parseISO(value)
    if (!isValid(parsed)) {
      const numeric = Number(value)
      if (!Number.isNaN(numeric) && value.trim() !== '') {
        parsed = toDate(numeric)
      }
    }
  } else {
    parsed = toDate(value)
  }
  return isValid(parsed) ? parsed : null
}

/** Formats a timestamp as a localized date (e.g. "Nov 18, 2026"). */
export function formatDateShort(value: DateInput, locale: AppLocale): string | null {
  const date = parseTimestamp(value)
  if (!date) return null
  return format(date, 'PP', { locale: DATE_FNS_LOCALES[locale] })
}

/** Formats a timestamp with date and time-of-day (e.g. "Nov 18, 2026, 10:00 AM"). */
export function formatDateTime(value: DateInput, locale: AppLocale): string | null {
  const date = parseTimestamp(value)
  if (!date) return null
  return format(date, 'PPp', { locale: DATE_FNS_LOCALES[locale] })
}

/** Formats a timestamp relative to now (or a supplied reference instant). */
export function formatRelativeTime(
  value: DateInput,
  locale: AppLocale,
  baseDate?: Date,
): string | null {
  const date = parseTimestamp(value)
  if (!date) return null
  const options = { addSuffix: true, locale: DATE_FNS_LOCALES[locale] }
  if (baseDate) {
    // Compare relative to the explicit clock when provided for deterministic testing.
    const diffSeconds = differenceInSeconds(date, baseDate)
    const fakeNow = new Date(Date.now() + diffSeconds * 1000)
    return formatDistanceToNow(fakeNow, options)
  }
  return formatDistanceToNow(date, options)
}

/** Formats elapsed duration between two timestamps, returning "<1s" label for sub-second runs. */
export function formatScanDuration(
  startedAt: DateInput,
  finishedAt: DateInput,
  locale: AppLocale,
  subSecondLabel = '<1s',
): string | null {
  const start = parseTimestamp(startedAt)
  const end = parseTimestamp(finishedAt)
  if (!start || !end) return null
  const seconds = differenceInSeconds(end, start)
  if (seconds < 0) return null
  if (seconds === 0) return subSecondLabel
  const duration = intervalToDuration({ start, end })
  return formatDuration(duration, {
    format: ['hours', 'minutes', 'seconds'],
    locale: DATE_FNS_LOCALES[locale],
  })
}

/**
 * Formats elapsed duration compactly for dense technical tables (e.g. "2m 10s", "1h 04m", "48s").
 * Returns null when either timestamp is missing or the range is inverted.
 */
export function formatCompactDuration(
  startedAt: DateInput,
  finishedAt: DateInput,
  subSecondLabel = '<1s',
): string | null {
  const start = parseTimestamp(startedAt)
  const end = parseTimestamp(finishedAt)
  if (!start || !end) return null
  const seconds = differenceInSeconds(end, start)
  if (seconds < 0) return null
  if (seconds === 0) return subSecondLabel

  const hours = Math.floor(seconds / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  const remainder = seconds % 60

  if (hours > 0) return `${hours}h ${String(minutes).padStart(2, '0')}m`
  if (minutes > 0) return `${minutes}m ${String(remainder).padStart(2, '0')}s`
  return `${remainder}s`
}

/** Produces an ISO-8601 string suitable for `<time datetime="...">`. */export function toIsoAttribute(value: DateInput): string | undefined {
  const date = parseTimestamp(value)
  return date ? date.toISOString() : undefined
}
