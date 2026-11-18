import type { MessageSchema, NumberSchema } from './schema'

declare module 'vue-i18n' {
  export interface DefineLocaleMessage extends MessageSchema {}
  export interface DefineNumberFormat extends NumberSchema {}
}
