import { z } from 'zod'
import type { Translate } from '@/i18n'
import { REGISTRY_TYPES } from './constants'

function isHttpUrl(value: string): boolean {
  try {
    const parsed = new URL(value)
    return (parsed.protocol === 'http:' || parsed.protocol === 'https:') && Boolean(parsed.hostname)
  } catch {
    return false
  }
}

export function createRegistrySchema(t: Translate) {
  return z.object({
    name: z
      .string()
      .trim()
      .min(1, t('validation.registryNameRequired'))
      .min(2, t('validation.registryNameTooShort'))
      .max(120),
    url: z
      .string()
      .trim()
      .min(1, t('validation.registryUrlRequired'))
      .refine(isHttpUrl, t('validation.registryUrlInvalid')),
    registryType: z.enum(REGISTRY_TYPES),
    credential: z.string(),
    clearCredential: z.boolean(),
  })
}

export type RegistryFormValues = z.infer<ReturnType<typeof createRegistrySchema>>
