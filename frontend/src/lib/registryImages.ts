import type { ContainerRegistryView, ImageView } from '@/api/types'

/**
 * Derives the image reference prefix (`host/` or Docker Hub `namespace/`)
 * associated with a container registry connection URL.
 */
export function extractRegistryPrefix(
  registry: Pick<ContainerRegistryView, 'url' | 'registryType'>,
): string {
  const raw = registry.url.trim().replace(/^https?:\/\//i, '').replace(/\/+$/, '')
  if (registry.registryType === 'DOCKER_HUB') {
    const parts = raw.split('/').filter(Boolean)
    return parts.length > 1 ? `${parts[parts.length - 1]}/` : ''
  }
  const slashIdx = raw.indexOf('/')
  const host = slashIdx >= 0 ? raw.slice(0, slashIdx) : raw
  return host ? `${host}/` : ''
}

export function filterRegistryImages(
  images: readonly ImageView[],
  registry: Pick<ContainerRegistryView, 'url' | 'registryType'>,
): ImageView[] {
  const prefix = extractRegistryPrefix(registry).toLowerCase()
  if (!prefix) return []
  return images.filter((img) => img.reference.toLowerCase().startsWith(prefix))
}
