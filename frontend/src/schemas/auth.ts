import { z } from 'zod'
import type { Translate } from '@/i18n'

export function createLoginSchema(t: Translate) {
  return z.object({
    username: z.string().trim().min(1, t('validation.usernameRequired')),
    password: z.string().min(1, t('validation.passwordRequired')),
  })
}

export type LoginFormValues = z.infer<ReturnType<typeof createLoginSchema>>

export function createChangePasswordSchema(t: Translate, username?: string | null) {
  const normalizedUser = username?.trim().toLowerCase() ?? ''
  return z
    .object({
      currentPassword: z.string().min(1, t('account.errors.currentPasswordRequired')),
      newPassword: z
        .string()
        .min(1, t('account.errors.newPasswordRequired'))
        .refine((value) => value.trim().length > 0, t('account.errors.passwordBlank'))
        .min(12, t('account.errors.passwordTooShort'))
        .max(128, t('account.errors.passwordTooLong')),
      confirmPassword: z.string().min(1, t('account.errors.confirmPasswordRequired')),
    })
    .refine(
      (data) => !normalizedUser || data.newPassword.toLowerCase() !== normalizedUser,
      {
        path: ['newPassword'],
        message: t('account.errors.passwordEqualsUsername'),
      },
    )
    .refine((data) => data.newPassword !== data.currentPassword, {
      path: ['newPassword'],
      message: t('account.errors.passwordUnchanged'),
    })
    .refine((data) => data.confirmPassword === data.newPassword, {
      path: ['confirmPassword'],
      message: t('account.errors.passwordMismatch'),
    })
}

export type ChangePasswordFormValues = z.infer<ReturnType<typeof createChangePasswordSchema>>

const SIMPLE_EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

export function createProfileSchema(t: Translate) {
  return z.object({
    displayName: z.string().trim().max(128, t('account.errors.displayNameTooLong')),
    email: z
      .string()
      .trim()
      .max(320, t('account.errors.emailInvalid'))
      .refine((value) => value === '' || SIMPLE_EMAIL_REGEX.test(value), t('account.errors.emailInvalid')),
  })
}

export type ProfileFormValues = z.infer<ReturnType<typeof createProfileSchema>>
