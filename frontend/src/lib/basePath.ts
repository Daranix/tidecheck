/**
 * Path the SPA is mounted under.
 *
 * The container injects a {@code <base href>} when `TIDECHECK_BASE_PATH` is set, so
 * `document.baseURI` is the single source of truth: '/' at the domain root and
 * '/tidecheck/' behind a reverse proxy subpath. Deep links resolve to the same prefix.
 */
export function appBasePath(): string {
  if (typeof document === 'undefined') return '/'
  const path = new URL('.', document.baseURI).pathname
  return path.endsWith('/') ? path : `${path}/`
}

/** Absolute in-app URL for a root-relative path such as '/api/findings'. */
export function appUrl(path: string): string {
  const relative = path.startsWith('/') ? path.slice(1) : path
  return `${appBasePath()}${relative}`
}
