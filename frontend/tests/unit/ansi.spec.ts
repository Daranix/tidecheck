import { describe, expect, it } from 'vitest'
import { parseAnsiSegments } from '@/lib/ansi'

describe('parseAnsiSegments', () => {
  it('parses foreground colors, bold, and reset codes', () => {
    const segments = parseAnsiSegments('plain \x1b[1;31mERROR\x1b[0m ok')
    expect(segments).toEqual([
      { text: 'plain ', className: '' },
      { text: 'ERROR', className: 'text-red-500 font-semibold' },
      { text: ' ok', className: '' },
    ])
  })

  it('decodes \\u001b escapes before parsing ANSI colors', () => {
    const segments = parseAnsiSegments('\\u001b[32mPASS\\u001b[0m')
    expect(segments).toEqual([{ text: 'PASS', className: 'text-emerald-500' }])
  })
})
