export type Role = 'ADMIN' | 'MEMBER'
export type UserRole = Role
export type UserStatus = 'ACTIVE' | 'DISABLED'
export type AuthSource = 'LOCAL' | 'OIDC' | 'API_KEY'

export interface ApiKeyView {
  id: string
  name: string
  keyPrefix: string
  createdBy: string
  createdAt: string
  expiresAt: string | null
  lastUsedAt: string | null
  revokedAt: string | null
  active: boolean
  scopes: string[]
}

export interface CreatedApiKeyView {
  id: string
  name: string
  keyPrefix: string
  secretKey: string
  createdBy: string
  createdAt: string
  expiresAt: string | null
  scopes: string[]
}

export interface CreateApiKeyInput {
  name: string
  expiresInDays?: number | null
  scopes: string[]
}

export interface SessionView {
  username: string
  displayName?: string | null
  role?: Role
  authSource?: AuthSource
  hasPassword?: boolean
  email?: string | null
}

export interface UpdateProfileInput {
  displayName: string | null
  email: string | null
}

export interface AuthConfigView {
  ssoEnabled: boolean
  providerName: string
}

export interface UserView {
  id: string
  username: string
  displayName?: string | null
  email: string | null
  role: Role
  status: UserStatus
  hasPassword: boolean
  authSources: AuthSource[]
  lastLoginAt: string | null
  createdAt: string
  updatedAt: string
}

export interface CreateUserInput {
  username: string
  email?: string | null
  role?: Role
  password: string
}

export interface UpdateUserInput {
  email?: string | null
  role?: Role
  status?: UserStatus
}

export type AiProviderMode = 'none' | 'openai-compatible'
export type ReasoningEffort = 'low' | 'medium' | 'high'

export interface GeneralSettingsView {
  defaultScanners: string[]
}

export interface BrandingSettingsView {
  companyName: string
  logo: string
  footerNote: string
  accentColor: string
}

export interface BrandingSettingsUpdateInput {
  companyName: string
  logo?: string | null
  footerNote: string
  accentColor: string
}

export interface AiProviderSettingsView {
  mode: AiProviderMode
  endpoint: string
  endpointHost: string | null
  modelId: string
  apiKeyConfigured: boolean
  reasoningEffort: ReasoningEffort
  requireConfirmation: boolean
}

export interface AiCapabilitiesView {
  aiChat: boolean
  findingExplanation: boolean
}

export interface AppSettingsView {
  general: GeneralSettingsView
  branding: BrandingSettingsView
  ai: AiProviderSettingsView
  capabilities: AiCapabilitiesView
  updatedBy: string | null
  updatedAt: string | null
}

export interface AiProviderUpdateInput {
  mode: AiProviderMode
  endpoint: string
  modelId: string
  apiKey?: string
  clearApiKey?: boolean
  reasoningEffort: ReasoningEffort
  requireConfirmation: boolean
}

export interface AiProviderTestResultView {
  ok: boolean
  latencyMs?: number
  error?: string
}

export type Severity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW' | 'INFO' | 'UNKNOWN'
export type JobStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED'
export type RegistryType =
  | 'DOCKER_HUB'
  | 'GHCR'
  | 'GITLAB'
  | 'GITEA'
  | 'GENERIC'
  | 'NEXUS3'
  | 'AZURE'
  | 'GAR'

export interface ImageView {
  id: string
  reference: string
  digest: string | null
  sourceType: 'REGISTRY' | 'ARCHIVE'
  architecture: string
  sizeBytes: number | null
  status: 'ACTIVE' | 'DELETED'
  createdAt: string
}

export interface FindingDescriptionSource {
  scanner: string
  description: string | null
}

export interface FindingView {
  source?: 'CONTAINER'
  id: string
  scanJobId: string
  scanner: string
  vulnId: string
  severity: Severity
  component: string
  version: string | null
  detail: string | null
  sources: FindingDescriptionSource[]
  ignored: boolean
  note: string | null
  createdAt: string
}

export interface CodeFindingView {
  source: 'CODE'
  id: string
  codeRepositoryId: string
  codeRepositoryName: string
  analysisJobId: string
  ruleId: string
  severity: Severity
  filePath: string
  startLine: number
  endLine: number
  message: string
  codeSnippet: string | null
  ignored: boolean
  note: string | null
  createdAt: string
}

export interface ContainerRegistryView {
  id: string
  name: string
  url: string
  registryType: RegistryType
  credentialFingerprint: string | null
  createdAt: string
}

export interface ContainerRegistryInput {
  name: string
  url: string
  registryType: RegistryType
  credential: string
  clearCredential?: boolean
}

export interface CodeRepositoryView {
  id: string
  name: string
  gitUrl: string
  branch: string
  credentialFingerprint: string | null
  createdAt: string
  latestAnalysis: LatestAnalysisView | null
}

export interface CodeRepositoryInput {
  name: string
  gitUrl: string
  branch: string
  credential: string
  clearCredential?: boolean
}

export interface CodeRepositoryConnectivityInput {
  gitUrl: string
  credential?: string
  codeRepositoryId?: string
}

export interface CodeRepositoryConnectivity {
  gitUrl: string
  reachable: boolean
  defaultBranch: string | null
  branches: string[]
  message: string | null
}

export interface CodeAnalysisJobView {
  id: string
  status: JobStatus
  branch: string
  commit: string | null
  startedAt: string | null
  finishedAt: string | null
  errorMessage: string | null
  findingCounts: Partial<Record<Severity, number>>
}

export interface CodeAnalysisFindingView {
  id: string
  ruleId: string
  severity: Severity
  filePath: string
  startLine: number
  endLine: number
  message: string
  codeSnippet: string | null
}

export interface CodeAnalysisDetailView {
  job: CodeAnalysisJobView
  findings: CodeAnalysisFindingView[]
}

/** Vulnerability summary of a repository's newest completed analysis. */
export interface LatestAnalysisView {
  jobId: string
  status: JobStatus
  finishedAt: string | null
  totalFindings: number
  severityCounts: Partial<Record<Severity, number>>
}

export interface CodeAnalysisFileInsight {
  path: string
  language: string
  lines: number
  findingCounts: Partial<Record<Severity, number>>
}

export interface CodeAnalysisLanguageInsight {
  language: string
  files: number
  lines: number
}

export interface CodeAnalysisInventory {
  fileCount: number
  lineCount: number
  truncated: boolean
  languages: CodeAnalysisLanguageInsight[]
  files: CodeAnalysisFileInsight[]
}

export interface CodeAnalysisSummary {
  latestJob: CodeAnalysisJobView | null
  job: CodeAnalysisJobView | null
  inventory: CodeAnalysisInventory | null
}

/** Stored source of one flagged file together with the run's findings for it. */
export interface CodeAnalysisFileContent {
  path: string
  language: string
  lineCount: number
  content: string
  truncated: boolean
  findings: CodeAnalysisFindingView[]
}

export type RepoAuditFocus = 'SECURITY_AUDIT' | 'AUTH_FLOWS' | 'REMEDIATION_PATCHES'

export interface RepoAuditContextMeta {
  repositoryName: string
  branch: string
  commit: string
  totalFiles: number
  includedFiles: number
  skippedFiles: number
  totalLines: number
  totalChars: number
  estimatedTokens: number
  truncated: boolean
  semgrepFindingCount: number
  linkedImageReference: string | null
  linkedImageFindingCount: number
  linkedImagePackageCount: number
  modelId: string
  focus: RepoAuditFocus
  chunks: number
  ragUsed: boolean
}

export interface RepoAuditUsage {
  prompt_tokens?: number
  completion_tokens?: number
  total_tokens?: number
}

export type RepoAuditPhase = 'checkout' | 'streaming'

export interface RepoAuditRequestInput {
  imageId: string | null
  focus: RepoAuditFocus
  customInstructions: string | null
}

export interface RepoAuditStatusEvent {
  type: 'status'
  phase: RepoAuditPhase
}

export interface RepoAuditContextEvent {
  type: 'context'
  meta: RepoAuditContextMeta
}

export interface RepoAuditDeltaEvent {
  type: 'delta'
  text: string
}

export interface RepoAuditDoneEvent {
  type: 'done'
  usage: RepoAuditUsage | null
}

export interface RepoAuditErrorEvent {
  type: 'error'
  error: string
}

export type RepoAuditStreamEvent =
  | RepoAuditStatusEvent
  | RepoAuditContextEvent
  | RepoAuditDeltaEvent
  | RepoAuditDoneEvent
  | RepoAuditErrorEvent

export interface RegistryCatalogView {
  images: string[]
  message: string
  /** True when the discovery hit a repository or tag cap and may be incomplete. */
  truncated: boolean
}

export interface RegistrySyncView {
  discovered: number
  added: number
  message: string
}

export interface ScheduleView {
  id: string
  name: string
  imageId: string | null
  cron: string
  scanners: string[]
  enabled: boolean
  nextRunAt: string | null
  lastRunAt: string | null
}

export interface ScheduleInput {
  name: string
  imageId: string | null
  cron: string
  scanners: string[]
  enabled: boolean
}

export interface JobView {
  id: string
  imageId: string
  imageReference?: string | null
  scheduleId: string | null
  status: JobStatus
  /** Completed, but at least one scanner failed. */
  partial?: boolean
  scanners: string[]
  triggeredBy: string
  errorMessage: string | null
  createdAt: string
  startedAt: string | null
  finishedAt: string | null
}

export interface ScanLogsView {
  jobId: string
  status: JobStatus
  offset: number
  content: string
  finished: boolean
}

export interface ImageScanOverviewView {
  imageId: string
  reference: string
  architecture: string
  sourceType: 'REGISTRY' | 'ARCHIVE'
  scanCount: number
  openFindings?: number
  criticalFindings?: number
  highFindings?: number
  lastJob: JobView | null
}

export interface DashboardSeveritySlice {
  severity: Severity
  count: number
  percent: number
}

export interface DashboardSeverityBreakdown {
  total: number
  slices: DashboardSeveritySlice[]
}

export interface DashboardStatusSlice {
  /** PARTIAL is a derived state: a completed job with at least one failed scanner. */
  status: JobStatus | 'PARTIAL'
  count: number
}

export interface DashboardScanStatusBreakdown {
  total: number
  successRate: number
  slices: DashboardStatusSlice[]
}

export interface DashboardScannerActivity {
  scanner: string
  total: number
  counts: Partial<Record<JobStatus, number>>
}

export interface DashboardCharts {
  severity: DashboardSeverityBreakdown
  scanStatus: DashboardScanStatusBreakdown
  scannerActivity: DashboardScannerActivity[]
}

export interface DashboardView {
  activeImages: number
  /** Raw finding row total; a CVE can repeat across scans. */
  openFindings: number
  /** Distinct current findings: latest completed scan per image, deduplicated. */
  currentFindings: number
  criticalOpenFindings: number
  scansLast24Hours: number
  findingsBySeverity: Partial<Record<Severity, number>>
  recentJobs: JobView[]
  charts: DashboardCharts
}

export interface PageView<T> {
  items: T[]
  totalItems: number
  totalPages: number
  page: number
  size: number
}

export function normalizePageView<T>(
  payload: PageView<T> | T[] | null | undefined,
  defaultSize = 100,
): PageView<T> {
  if (Array.isArray(payload)) {
    const totalItems = payload.length
    return {
      items: payload,
      totalItems,
      totalPages: Math.max(1, Math.ceil(totalItems / defaultSize)),
      page: 1,
      size: defaultSize,
    }
  }
  if (payload && Array.isArray(payload.items)) {
    return payload
  }
  return {
    items: [],
    totalItems: 0,
    totalPages: 1,
    page: 1,
    size: defaultSize,
  }
}
