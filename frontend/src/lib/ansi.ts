export interface AnsiSegment {
  text: string
  className: string
}

const FG_COLOR_CLASSES: Record<number, string> = {
  30: 'text-zinc-900 dark:text-zinc-300',
  31: 'text-red-500',
  32: 'text-emerald-500',
  33: 'text-amber-500',
  34: 'text-blue-500',
  35: 'text-purple-500',
  36: 'text-cyan-500',
  37: 'text-zinc-200',
  90: 'text-zinc-500',
  91: 'text-red-400',
  92: 'text-emerald-400',
  93: 'text-amber-400',
  94: 'text-blue-400',
  95: 'text-purple-400',
  96: 'text-cyan-400',
  97: 'text-white',
}

/**
 * Decodes escaped `\uXXXX` sequences (such as `\u001b`) and parses ANSI SGR
 * color codes into safe text segments with Tailwind color classes.
 */
export function parseAnsiSegments(raw: string): AnsiSegment[] {
  const decoded = raw.replace(/\\u([0-9a-fA-F]{4})/g, (_, hex: string) =>
    String.fromCharCode(Number.parseInt(hex, 16)),
  )

  const segments: AnsiSegment[] = []
  const ansiRegex = /\x1b\[([0-9;]*)m/g
  let lastIndex = 0
  let fgClass = ''
  let bold = false
  let dim = false

  function currentClass(): string {
    return [fgClass, bold ? 'font-semibold' : '', dim ? 'opacity-70' : '']
      .filter(Boolean)
      .join(' ')
  }

  let match: RegExpExecArray | null
  while ((match = ansiRegex.exec(decoded)) !== null) {
    if (match.index > lastIndex) {
      segments.push({
        text: decoded.slice(lastIndex, match.index),
        className: currentClass(),
      })
    }

    const codes = (match[1] || '0')
      .split(';')
      .map((part) => Number.parseInt(part || '0', 10))
      .filter((n) => !Number.isNaN(n))

    for (const code of codes) {
      if (code === 0) {
        fgClass = ''
        bold = false
        dim = false
      } else if (code === 1) {
        bold = true
      } else if (code === 2) {
        dim = true
      } else if (code === 22) {
        bold = false
        dim = false
      } else if (code === 39) {
        fgClass = ''
      } else if (FG_COLOR_CLASSES[code]) {
        fgClass = FG_COLOR_CLASSES[code]
      }
    }

    lastIndex = ansiRegex.lastIndex
  }

  if (lastIndex < decoded.length) {
    segments.push({
      text: decoded.slice(lastIndex),
      className: currentClass(),
    })
  }

  return segments
}
