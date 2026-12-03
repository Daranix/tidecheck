import type { MessageSchema } from './locales/en'

export type { MessageSchema }

export type AppLocale = 'en' | 'es'

/** Strict number format registry used by the global i18n schema. */
export interface NumberSchema {
  integer: {
    useGrouping: boolean
    maximumFractionDigits: number
  }
}

type StringLeaves<T> = {
  [K in keyof T]: T[K] extends string
    ? K & string
    : `${K & string}.${StringLeaves<T[K]>}`
}[keyof T]

export type MessageKey = StringLeaves<MessageSchema>
export type NumberFormatKey = keyof NumberSchema
