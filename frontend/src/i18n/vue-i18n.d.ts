import type { DateTimeSchema, MessageSchema, NumberSchema } from './schema'

declare module 'vue-i18n' {
  export interface DefineLocaleMessage extends MessageSchema {}
  export interface DefineDateTimeFormat extends DateTimeSchema {}
  export interface DefineNumberFormat extends NumberSchema {}
}
