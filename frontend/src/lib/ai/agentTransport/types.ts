import type { FindingView, JobView, ScanLogsView } from '@/api/types'

export interface ScanFindingsSummary {
  total: number
  bySeverity: Record<string, number>
  topFindings: FindingView[]
}

export interface ScanWaitResult {
  jobs: JobView[]
  completed: boolean
  timedOut: boolean
  logs: ScanLogsView[]
  findingsSummary: ScanFindingsSummary
}
