import { describe, expect, it } from 'vitest'
import en from '@/i18n/locales/en'
import es from '@/i18n/locales/es'
import { createTestI18n } from '../support/i18n'
import type { MessageKey, Translate } from '@/i18n'

function messageKeys(value: unknown, prefix = ''): string[] {
  if (typeof value === 'string') return [prefix]
  return Object.entries(value as Record<string, unknown>).flatMap(([key, nested]) =>
    messageKeys(nested, prefix ? `${prefix}.${key}` : key),
  )
}

describe('i18n', () => {
  it('keeps both locales on the same strict message schema', () => {
    expect(messageKeys(es).sort()).toEqual(messageKeys(en).sort())
  })

  it('accepts schema keys and rejects keys outside the schema', () => {
    const valid: MessageKey[] = ['nav.dashboard', 'severity.CRITICAL', 'repositories.types.GHCR']
    // @ts-expect-error unknown keys are not part of MessageKey
    const invalid: MessageKey[] = ['nav.missing']
    // @ts-expect-error unknown registry types are not part of the schema
    const invalidType: MessageKey[] = ['repositories.types.NOPE']

    expect(valid).toHaveLength(3)
    expect(invalidType).toHaveLength(1)
    expect(invalid).toHaveLength(1)
  })

  it('types the translate facade used by every component', () => {
    const translate = (() => '') as Translate

    expect(translate('nav.dashboard')).toBe('')
    // @ts-expect-error unknown keys are rejected by the typed translate facade
    expect(translate('nav.missing')).toBe('')
  })

  it('switches locale and uses the typed date and number formats', () => {
    const i18n = createTestI18n('en')

    expect(i18n.global.t('nav.dashboard')).toBe('Dashboard')
    expect(i18n.global.n(1234, 'integer')).toContain('1,234')

    i18n.global.locale.value = 'es'

    expect(i18n.global.t('nav.dashboard')).toBe('Panel')
    expect(i18n.global.t('repositories.types.DOCKER_HUB')).toBe('Docker Hub')
    expect(i18n.global.t('repositories.types.GENERIC')).toBe('Registro OCI genérico')
    expect(i18n.global.t('schedules.runSummary', { id: 9, imageId: 4 })).toBe(
      'Ejecución #9 — imagen 4',
    )
    expect(i18n.global.d(new Date('2026-11-18T10:00:00Z'), 'short')).toContain('2026')
  })

  it('falls back to English for unsupported stored locales', () => {
    const i18n = createTestI18n('en')
    i18n.global.locale.value = 'de' as 'en'

    expect(i18n.global.t('nav.images')).toBe('Images')
  })
})
