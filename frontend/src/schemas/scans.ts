import { z } from 'zod'
import type { Translate } from '@/i18n'
import { SUPPORTED_SCANNERS } from './constants'

export function createTriggerScanSchema(t: Translate) {
  return z.object({
    imageId: z
      .number({ error: () => t('validation.scheduleImageRequired') })
      .int()
      .positive(t('validation.scheduleImageRequired')),
    scanners: z.array(z.enum(SUPPORTED_SCANNERS)).min(1, t('validation.scannersMinOne')),
  })
}

export type TriggerScanValues = z.infer<ReturnType<typeof createTriggerScanSchema>>
