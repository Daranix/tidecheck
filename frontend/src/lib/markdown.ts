import { marked, type Token, type Tokens } from 'marked'

export type { Token, Tokens }

export type HeadingLevel = 1 | 2 | 3 | 4 | 5 | 6

export interface SplitListItem {
  task: boolean
  checked: boolean
  inlineTokens: Token[]
  blockTokens: Token[]
}

/**
 * Lexes Markdown (GFM with single-newline breaks) into `marked` AST tokens
 * without rendering raw HTML strings.
 */
export function lexMarkdown(source: string): Token[] {
  if (!source.trim()) return []
  return Array.from(marked.lexer(source, { gfm: true, breaks: true }))
}

/**
 * Restricts rendered Markdown links to safe web, mail, or same-origin relative targets.
 */
export function isSafeMarkdownHref(rawHref: string): boolean {
  const trimmed = rawHref.trim()
  if (!trimmed) return false
  if (trimmed.startsWith('#')) return true

  const normalized = trimmed.replace(/[\u0000-\u001f\u007f]+/g, '')
  if (normalized.startsWith('/') && !normalized.startsWith('//')) return true

  try {
    const parsed = new URL(normalized, 'https://tidecheck.local')
    return parsed.protocol === 'http:' || parsed.protocol === 'https:' || parsed.protocol === 'mailto:'
  } catch {
    return false
  }
}

export function toHeadingLevel(depth: number): HeadingLevel {
  return Math.min(6, Math.max(1, Math.trunc(depth))) as HeadingLevel
}

export function getListStart(token: Tokens.List): number | undefined {
  return token.ordered && typeof token.start === 'number' && token.start !== 1 ? token.start : undefined
}

export function getTableAlignClass(align: 'center' | 'left' | 'right' | null): string {
  if (align === 'center') return 'text-center'
  if (align === 'right') return 'text-right'
  return 'text-left'
}

export function getChildTokens(token: { tokens?: Token[]; text?: string }): Token[] {
  if (token.tokens?.length) return token.tokens
  if (token.text) {
    return [
      {
        type: 'text',
        raw: token.text,
        text: token.text,
      } satisfies Tokens.Text,
    ]
  }
  return []
}

/**
 * Separates a tight task/bullet list item's leading checkbox and inline text
 * from nested block tokens (such as sub-lists or follow-up paragraphs).
 */
export function splitListItem(item: Tokens.ListItem): SplitListItem {
  let index = 0
  let checked = Boolean(item.checked)

  const first = item.tokens[0]
  if (first?.type === 'checkbox') {
    checked = Boolean((first as Tokens.Checkbox).checked)
    index = 1
  }

  let inlineTokens: Token[] = []
  const candidate = item.tokens[index]
  if (candidate?.type === 'text') {
    const textToken = candidate as Tokens.Text
    inlineTokens = textToken.tokens?.length ? textToken.tokens : [textToken]
    index += 1
  }

  return {
    task: Boolean(item.task),
    checked,
    inlineTokens,
    blockTokens: item.tokens.slice(index),
  }
}

export function isHeadingToken(token: Token): token is Tokens.Heading {
  return token.type === 'heading'
}

export function isParagraphToken(token: Token): token is Tokens.Paragraph {
  return token.type === 'paragraph'
}

export function isTextToken(token: Token): token is Tokens.Text {
  return token.type === 'text'
}

export function isEscapeToken(token: Token): token is Tokens.Escape {
  return token.type === 'escape'
}

export function isCodespanToken(token: Token): token is Tokens.Codespan {
  return token.type === 'codespan'
}

export function isStrongToken(token: Token): token is Tokens.Strong {
  return token.type === 'strong'
}

export function isEmToken(token: Token): token is Tokens.Em {
  return token.type === 'em'
}

export function isDelToken(token: Token): token is Tokens.Del {
  return token.type === 'del'
}

export function isLinkToken(token: Token): token is Tokens.Link {
  return token.type === 'link'
}

export function isImageToken(token: Token): token is Tokens.Image {
  return token.type === 'image'
}

export function isCheckboxToken(token: Token): token is Tokens.Checkbox {
  return token.type === 'checkbox'
}

export function isCodeToken(token: Token): token is Tokens.Code {
  return token.type === 'code'
}

export function isListToken(token: Token): token is Tokens.List {
  return token.type === 'list'
}

export function isBlockquoteToken(token: Token): token is Tokens.Blockquote {
  return token.type === 'blockquote'
}

export function isTableToken(token: Token): token is Tokens.Table {
  return token.type === 'table'
}

export function isHtmlToken(token: Token): token is Tokens.HTML | Tokens.Tag {
  return token.type === 'html'
}

export function hasNestedTokens(token: Token): token is Token & { tokens: Token[] } {
  return 'tokens' in token && Array.isArray(token.tokens) && token.tokens.length > 0
}
