import type { ImageView, RepositoryView } from '@/api/types'

/**
 * Derives the image reference prefix (`host/` or Docker Hub `namespace/`)
 * associated with a repository connection URL.
 */
export function extractRepoPrefix(
  repo: Pick<RepositoryView, 'url' | 'repositoryType'>,
): string {
  const raw = repo.url.trim().replace(/^https?:\/\//i, '').replace(/\/+$/, '')
  if (repo.repositoryType === 'DOCKER_HUB') {
    const parts = raw.split('/').filter(Boolean)
    return parts.length > 1 ? `${parts[parts.length - 1]}/` : ''
  }
  const slashIdx = raw.indexOf('/')
  const host = slashIdx >= 0 ? raw.slice(0, slashIdx) : raw
  return host ? `${host}/` : ''
}

export function filterRepositoryImages(
  images: readonly ImageView[],
  repo: Pick<RepositoryView, 'url' | 'repositoryType'>,
): ImageView[] {
  const prefix = extractRepoPrefix(repo).toLowerCase()
  if (!prefix) return []
  return images.filter((img) => img.reference.toLowerCase().startsWith(prefix))
}
