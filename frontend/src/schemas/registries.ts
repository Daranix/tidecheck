import { z } from 'zod'
import type { Translate } from '@/i18n'
import { REPOSITORY_TYPES } from './constants'

function isHttpUrl(value: string): boolean {
  try {
    const parsed = new URL(value)
    return (parsed.protocol === 'http:' || parsed.protocol === 'https:') && Boolean(parsed.hostname)
  } catch {
    return false
  }
}

export function createRepositorySchema(t: Translate) {
  return z.object({
    name: z
      .string()
      .trim()
      .min(1, t('validation.repositoryNameRequired'))
      .min(2, t('validation.repositoryNameTooShort'))
      .max(120),
    url: z
      .string()
      .trim()
      .min(1, t('validation.repositoryUrlRequired'))
      .refine(isHttpUrl, t('validation.repositoryUrlInvalid')),
    repositoryType: z.enum(REPOSITORY_TYPES),
    credential: z.string(),
    clearCredential: z.boolean(),
  })
}

export type RepositoryFormValues = z.infer<ReturnType<typeof createRepositorySchema>>
