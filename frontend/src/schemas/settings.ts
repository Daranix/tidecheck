import { z } from 'zod'
import type { Translate } from '@/i18n'
import { SUPPORTED_SCANNERS } from './constants'

export function createGeneralSettingsSchema(t: Translate) {
  return z.object({
    defaultScanners: z.array(z.enum(SUPPORTED_SCANNERS)).min(1, t('validation.scannersMinOne')),
  })
}

export function createBrandingSettingsSchema(t: Translate) {
  return z.object({
    companyName: z.string().trim().max(120, t('settings.branding.companyNameTooLong')),
    footerNote: z.string().trim().max(240, t('settings.branding.footerNoteTooLong')),
    accentColor: z
      .string()
      .trim()
      .regex(/^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/, t('settings.branding.accentInvalid')),
    logo: z.string(),
  })
}

export function createAiSettingsSchema(t: Translate) {
  return z
    .object({
      mode: z.enum(['none', 'openai-compatible']),
      endpoint: z.string().trim(),
      modelId: z.string().trim(),
      apiKey: z.string().trim(),
      clearApiKey: z.boolean(),
      reasoningEffort: z.enum(['low', 'medium', 'high']),
      requireConfirmation: z.boolean(),
    })
    .superRefine((data, ctx) => {
      if (data.mode !== 'openai-compatible') return
      if (!data.endpoint) {
        ctx.addIssue({
          code: 'custom',
          path: ['endpoint'],
          message: t('settings.ai.endpointRequired'),
        })
      } else if (!/^https?:\/\/.+/i.test(data.endpoint)) {
        ctx.addIssue({
          code: 'custom',
          path: ['endpoint'],
          message: t('settings.ai.endpointInvalid'),
        })
      }
      if (!data.modelId) {
        ctx.addIssue({
          code: 'custom',
          path: ['modelId'],
          message: t('settings.ai.modelRequired'),
        })
      }
    })
}
