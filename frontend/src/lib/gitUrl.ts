/**
 * Suggests a repository name from a Git clone URL.
 *
 * Supports the forms the backend accepts: HTTPS/HTTP URLs, `ssh://` URLs and scp-like
 * remotes such as `git@github.com:acme/service.git`. Returns an empty string when the URL
 * carries no path segment, so callers never fill the name with junk.
 */
export function repositoryNameFromGitUrl(rawUrl: string): string {
  const url = rawUrl.trim().replace(/\/+$/, '')
  if (!url) return ''

  const separator = Math.max(url.lastIndexOf('/'), url.lastIndexOf(':'))
  const segment = separator >= 0 ? url.slice(separator + 1) : url
  const name = segment.replace(/\.git$/i, '').trim()
  if (!name || name.includes('@')) return ''
  return name
}
