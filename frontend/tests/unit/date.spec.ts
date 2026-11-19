import { describe, expect, it } from 'vitest'
import {
  formatCompactDuration,
  formatDateShort,
  formatDateTime,
  formatRelativeTime,
  formatScanDuration,
  parseTimestamp,
  toIsoAttribute,
} from '@/lib/date'

describe('date-fns utilities', () => {
  const sampleIso = '2026-11-18T10:15:30Z'

  it('parses ISO strings, epoch numbers, Date instances, and rejects invalid inputs', () => {
    expect(parseTimestamp(sampleIso)?.toISOString()).toBe('2026-11-18T10:15:30.000Z')
    expect(parseTimestamp(1795000000000)?.getTime()).toBe(1795000000000)
    expect(parseTimestamp(new Date(sampleIso))?.getUTCFullYear()).toBe(2026)

    expect(parseTimestamp(null)).toBeNull()
    expect(parseTimestamp(undefined)).toBeNull()
    expect(parseTimestamp('')).toBeNull()
    expect(parseTimestamp('not-a-timestamp')).toBeNull()
  })

  it('formats short dates, datetimes, and ISO attributes for English and Spanish locales', () => {
    expect(formatDateShort(sampleIso, 'en')).toContain('2026')
    expect(formatDateShort(sampleIso, 'es')).toContain('2026')
    expect(formatDateTime(sampleIso, 'en')).toContain('2026')
    expect(formatDateTime('invalid', 'en')).toBeNull()
    expect(toIsoAttribute(sampleIso)).toBe('2026-11-18T10:15:30.000Z')
    expect(toIsoAttribute(null)).toBeUndefined()
  })

  it('formats relative distances in both locales', () => {
    const base = new Date('2026-11-18T10:20:30Z')
    const relEn = formatRelativeTime(sampleIso, 'en', base)
    const relEs = formatRelativeTime(sampleIso, 'es', base)

    expect(relEn).toContain('5 minutes ago')
    expect(relEs).toContain('hace 5 minutos')
    expect(formatRelativeTime(null, 'en')).toBeNull()
  })

  it('formats elapsed scan durations and sub-second bounds', () => {
    expect(formatScanDuration('2026-11-18T10:00:00Z', '2026-11-18T10:00:04Z', 'en')).toBe(
      '4 seconds',
    )
    expect(formatScanDuration('2026-11-18T10:00:00Z', '2026-11-18T10:00:04Z', 'es')).toBe(
      '4 segundos',
    )
    expect(
      formatScanDuration(
        '2026-11-18T10:00:00.100Z',
        '2026-11-18T10:00:00.800Z',
        'en',
        '<1s',
      ),
    ).toBe('<1s')
    expect(formatScanDuration('2026-11-18T10:00:05Z', '2026-11-18T10:00:00Z', 'en')).toBeNull()
    expect(formatScanDuration('2026-11-18T10:00:00Z', null, 'en')).toBeNull()
  })

  it('formats compact durations for dense tables', () => {
    expect(formatCompactDuration('2026-11-18T10:00:00Z', '2026-11-18T10:02:10Z')).toBe('2m 10s')
    expect(formatCompactDuration('2026-11-18T10:00:00Z', '2026-11-18T10:00:48Z')).toBe('48s')
    expect(formatCompactDuration('2026-11-18T10:00:00Z', '2026-11-18T11:04:00Z')).toBe('1h 04m')
    expect(
      formatCompactDuration('2026-11-18T10:00:00.100Z', '2026-11-18T10:00:00.800Z', '<1s'),
    ).toBe('<1s')
    expect(formatCompactDuration('2026-11-18T10:00:05Z', '2026-11-18T10:00:00Z')).toBeNull()
    expect(formatCompactDuration('2026-11-18T10:00:00Z', null)).toBeNull()
  })
})
