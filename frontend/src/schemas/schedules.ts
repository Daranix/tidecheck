import { z } from 'zod'
import type { Translate } from '@/i18n'
import { SUPPORTED_SCANNERS } from './constants'

const CRON_FIELD_REGEX = /^[\w*,/-]+$/

export function isValidUnixCron(value: string): boolean {
  const fields = value.trim().split(/\s+/)
  if (fields.length !== 5) return false
  return fields.every((field) => CRON_FIELD_REGEX.test(field))
}

export function createScheduleSchema(t: Translate) {
  return z.object({
    name: z
      .string()
      .trim()
      .min(1, t('validation.scheduleNameRequired'))
      .min(2, t('validation.scheduleNameTooShort'))
      .max(120),
    imageId: z
      .number({ error: () => t('validation.scheduleImageRequired') })
      .int()
      .positive(t('validation.scheduleImageRequired'))
      .nullable(),
    cron: z
      .string()
      .trim()
      .min(1, t('validation.cronRequired'))
      .refine(isValidUnixCron, t('validation.cronInvalid')),
    scanners: z.array(z.enum(SUPPORTED_SCANNERS)).min(1, t('validation.scannersMinOne')),
    enabled: z.boolean(),
  })
}

export type ScheduleFormValues = z.infer<ReturnType<typeof createScheduleSchema>>
