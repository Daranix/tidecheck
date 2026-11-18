import { z } from 'zod'
import type { Translate } from '@/i18n'

export function createLoginSchema(t: Translate) {
  return z.object({
    username: z.string().trim().min(1, t('validation.usernameRequired')),
    password: z.string().min(1, t('validation.passwordRequired')),
  })
}

export type LoginFormValues = z.infer<ReturnType<typeof createLoginSchema>>
