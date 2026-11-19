export type Severity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW' | 'INFO' | 'UNKNOWN'
export type FindingStatus = 'OPEN' | 'TRIAGED' | 'RESOLVED' | 'IGNORED'
export type JobStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED'
export type RepositoryType =
  | 'DOCKER_HUB'
  | 'GHCR'
  | 'GITLAB'
  | 'GITEA'
  | 'GENERIC'
  | 'NEXUS3'
  | 'AZURE'
  | 'GAR'

export interface ImageView {
  id: number
  reference: string
  digest: string | null
  sourceType: 'REGISTRY' | 'ARCHIVE'
  architecture: string
  sizeBytes: number | null
  status: 'ACTIVE' | 'DELETED'
  createdAt: string
}

export interface FindingView {
  id: number
  scanJobId: number
  scanner: string
  vulnId: string
  severity: Severity
  component: string
  version: string | null
  detail: string | null
  status: FindingStatus
  createdAt: string
}

export interface RepositoryView {
  id: number
  name: string
  url: string
  repositoryType: RepositoryType
  credentialFingerprint: string | null
  createdAt: string
}

export interface RepositoryInput {
  name: string
  url: string
  repositoryType: RepositoryType
  credential: string
  clearCredential?: boolean
}

export interface RepositoryCatalogView {
  images: string[]
  message: string
}

export interface RepositorySyncView {
  discovered: number
  added: number
  message: string
}

export interface ScheduleView {
  id: number
  name: string
  imageId: number
  cron: string
  scanners: string[]
  enabled: boolean
  nextRunAt: string | null
  lastRunAt: string | null
}

export interface ScheduleInput {
  name: string
  imageId: number
  cron: string
  scanners: string[]
  enabled: boolean
}

export interface JobView {
  id: number
  imageId: number
  imageReference?: string | null
  scheduleId: number | null
  status: JobStatus
  scanners: string[]
  triggeredBy: string
  errorMessage: string | null
  createdAt: string
  startedAt: string | null
  finishedAt: string | null
}

export interface ScanLogsView {
  jobId: number
  status: JobStatus
  offset: number
  content: string
  finished: boolean
}

export interface ImageScanOverviewView {
  imageId: number
  reference: string
  architecture: string
  sourceType: 'REGISTRY' | 'ARCHIVE'
  scanCount: number
  lastJob: JobView | null
}

export interface DashboardView {
  activeImages: number
  openFindings: number
  criticalOpenFindings: number
  scansLast24Hours: number
  findingsBySeverity: Partial<Record<Severity, number>>
  recentJobs: JobView[]
}
