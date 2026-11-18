import { z } from 'zod'
import type { Translate } from '@/i18n'
import { SUPPORTED_ARCHITECTURES } from './constants'

const IMAGE_REFERENCE_REGEX =
  /^[a-zA-Z0-9][a-zA-Z0-9._-]*(?::\d+)?(?:\/[a-z0-9._-]+)*(?::[\w][\w.-]{0,127})?(?:@sha256:[a-fA-F0-9]{64})?$/

const ARCHIVE_EXTENSION_REGEX = /\.(tar|tar\.gz|tgz)$/i

export function createRegisterImageSchema(t: Translate) {
  return z.object({
    reference: z
      .string()
      .trim()
      .min(1, t('validation.imageReferenceRequired'))
      .regex(IMAGE_REFERENCE_REGEX, t('validation.imageReferenceInvalid')),
    architecture: z.enum(SUPPORTED_ARCHITECTURES, {
      error: () => t('validation.architectureInvalid'),
    }),
  })
}

export function createImportArchiveSchema(t: Translate) {
  return z.object({
    file: z
      .custom<File | undefined>(
        (value) => typeof File !== 'undefined' && value instanceof File && value.size > 0,
        t('validation.archiveFileRequired'),
      )
      .refine(
        (file) => file !== undefined && ARCHIVE_EXTENSION_REGEX.test(file.name),
        t('validation.archiveFileInvalid'),
      ),
    reference: z.string().trim(),
    architecture: z.enum(SUPPORTED_ARCHITECTURES, {
      error: () => t('validation.architectureInvalid'),
    }),
  })
}

export type RegisterImageValues = z.infer<ReturnType<typeof createRegisterImageSchema>>
export type ImportArchiveValues = z.infer<ReturnType<typeof createImportArchiveSchema>>
