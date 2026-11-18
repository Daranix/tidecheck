export const SUPPORTED_ARCHITECTURES = ['amd64', 'arm64'] as const
export type ImageArchitecture = (typeof SUPPORTED_ARCHITECTURES)[number]

export const SUPPORTED_SCANNERS = ['trivy', 'grype', 'syft', 'dockle'] as const
export type ScannerName = (typeof SUPPORTED_SCANNERS)[number]

export const REPOSITORY_TYPES = [
  'DOCKER_HUB',
  'GHCR',
  'GITLAB',
  'GITEA',
  'GENERIC',
  'NEXUS3',
  'AZURE',
  'GAR',
] as const
