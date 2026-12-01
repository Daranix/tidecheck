import { z } from 'zod'
import type { Translate } from '@/i18n'

const SCP_LIKE_GIT_URL = /^[^\s@]+@[^\s:]+:.+$/

function isGitUrl(value: string): boolean {
  if (SCP_LIKE_GIT_URL.test(value)) return true
  try {
    const parsed = new URL(value)
    const protocol = parsed.protocol
    if (protocol === 'http:' || protocol === 'https:') {
      return Boolean(parsed.hostname) && !parsed.username && !parsed.password
    }
    if (protocol === 'ssh:') {
      return Boolean(parsed.hostname) && Boolean(parsed.pathname.replace(/^\/+/, ''))
    }
    return false
  } catch {
    return false
  }
}

export function createCodeRepositorySchema(t: Translate) {
  return z.object({
    name: z
      .string()
      .trim()
      .min(1, t('validation.codeRepositoryNameRequired'))
      .max(120),
    gitUrl: z
      .string()
      .trim()
      .min(1, t('validation.gitUrlRequired'))
      .refine(isGitUrl, t('validation.gitUrlInvalid')),
    branch: z
      .string()
      .trim()
      .min(1, t('validation.branchRequired'))
      .max(255),
    credential: z.string(),
    clearCredential: z.boolean(),
  })
}

export type CodeRepositoryFormValues = z.infer<ReturnType<typeof createCodeRepositorySchema>>
