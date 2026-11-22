import { z } from 'zod'
import type { Translate } from '@/i18n'

const SIMPLE_EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

export function createUserSchema(t: Translate) {
  return z
    .object({
      username: z
        .string()
        .trim()
        .min(1, t('users.errors.usernameRequired'))
        .max(128, t('users.errors.usernameTooLong')),
      email: z
        .string()
        .trim()
        .max(320)
        .refine((value) => value === '' || SIMPLE_EMAIL_REGEX.test(value), t('users.errors.emailInvalid')),
      role: z.enum(['ADMIN', 'MEMBER']),
      password: z
        .string()
        .refine((value) => value.trim().length > 0, t('users.errors.passwordBlank'))
        .min(12, t('users.errors.passwordTooShort'))
        .max(128, t('users.errors.passwordTooLong')),
    })
    .refine(
      (data) => data.password.toLowerCase() !== data.username.trim().toLowerCase(),
      {
        path: ['password'],
        message: t('users.errors.passwordEqualsUsername'),
      },
    )
}

export function updateUserSchema(t: Translate) {
  return z.object({
    email: z
      .string()
      .trim()
      .max(320)
      .refine((value) => value === '' || SIMPLE_EMAIL_REGEX.test(value), t('users.errors.emailInvalid')),
    role: z.enum(['ADMIN', 'MEMBER']),
    status: z.enum(['ACTIVE', 'DISABLED']),
  })
}

export function createUserFormSchema(t: Translate, isEditing: boolean) {
  return z
    .object({
      username: z.string().trim(),
      email: z
        .string()
        .trim()
        .max(320)
        .refine((value) => value === '' || SIMPLE_EMAIL_REGEX.test(value), t('users.errors.emailInvalid')),
      role: z.enum(['ADMIN', 'MEMBER']),
      status: z.enum(['ACTIVE', 'DISABLED']),
      password: z.string(),
    })
    .superRefine((data, ctx) => {
      if (isEditing) return
      if (!data.username) {
        ctx.addIssue({
          code: 'custom',
          path: ['username'],
          message: t('users.errors.usernameRequired'),
        })
      } else if (data.username.length > 128) {
        ctx.addIssue({
          code: 'custom',
          path: ['username'],
          message: t('users.errors.usernameTooLong'),
        })
      }
      if (data.password.trim().length === 0) {
        ctx.addIssue({
          code: 'custom',
          path: ['password'],
          message: t('users.errors.passwordBlank'),
        })
      } else if (data.password.length < 12) {
        ctx.addIssue({
          code: 'custom',
          path: ['password'],
          message: t('users.errors.passwordTooShort'),
        })
      } else if (data.password.length > 128) {
        ctx.addIssue({
          code: 'custom',
          path: ['password'],
          message: t('users.errors.passwordTooLong'),
        })
      } else if (data.username && data.password.toLowerCase() === data.username.toLowerCase()) {
        ctx.addIssue({
          code: 'custom',
          path: ['password'],
          message: t('users.errors.passwordEqualsUsername'),
        })
      }
    })
}

export function createResetPasswordSchema(t: Translate, targetUsername?: string | null) {
  const normalized = targetUsername?.trim().toLowerCase() ?? ''
  return z.object({
    password: z
      .string()
      .refine((value) => value.trim().length > 0, t('users.errors.passwordBlank'))
      .min(12, t('users.errors.passwordTooShort'))
      .max(128, t('users.errors.passwordTooLong'))
      .refine(
        (value) => !normalized || value.toLowerCase() !== normalized,
        t('users.errors.passwordEqualsUsername'),
      ),
  })
}
