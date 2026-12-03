/**
 * Languages the bundled highlighter can render. Every other extension falls back to plain text,
 * which is still readable and costs no grammar download.
 */
const LANGUAGE_BY_EXTENSION: Record<string, string> = {
  bash: 'bash',
  cjs: 'javascript',
  css: 'css',
  diff: 'diff',
  htm: 'html',
  html: 'html',
  js: 'javascript',
  json: 'json',
  jsx: 'jsx',
  md: 'markdown',
  mjs: 'javascript',
  patch: 'diff',
  py: 'python',
  sh: 'bash',
  sql: 'sql',
  ts: 'typescript',
  tsx: 'tsx',
  vue: 'vue',
  yaml: 'yaml',
  yml: 'yaml',
  zsh: 'bash',
}

/** Shiki language for a repository path, or `text` when the extension is unknown. */
export function snippetLanguage(filePath: string | null | undefined): string {
  if (!filePath) return 'text'
  const name = filePath.split('/').pop() ?? filePath
  const dot = name.lastIndexOf('.')
  if (dot <= 0) return 'text'
  return LANGUAGE_BY_EXTENSION[name.slice(dot + 1).toLowerCase()] ?? 'text'
}

/** File name without its directories, used as the snippet caption. */
export function fileName(filePath: string): string {
  return filePath.split('/').pop() ?? filePath
}
