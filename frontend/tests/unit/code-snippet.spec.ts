import { describe, expect, it } from 'vitest'
import { fileName, snippetLanguage } from '@/lib/codeSnippet'

describe('code snippet helpers', () => {
  it('maps known extensions to a highlighter language', () => {
    expect(snippetLanguage('src/server.ts')).toBe('typescript')
    expect(snippetLanguage('src/App.vue')).toBe('vue')
    expect(snippetLanguage('scripts/deploy.SH')).toBe('bash')
    expect(snippetLanguage('db/schema.sql')).toBe('sql')
  })

  it('falls back to plain text for unknown or missing extensions', () => {
    expect(snippetLanguage('LICENSE')).toBe('text')
    expect(snippetLanguage('src/server.unknownext')).toBe('text')
    expect(snippetLanguage('.env')).toBe('text')
    expect(snippetLanguage(null)).toBe('text')
  })

  it('keeps only the file name for the snippet caption', () => {
    expect(fileName('src/components/App.vue')).toBe('App.vue')
    expect(fileName('App.vue')).toBe('App.vue')
  })
})
