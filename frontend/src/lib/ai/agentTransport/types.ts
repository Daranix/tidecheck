import type { LanguageModel } from 'ai'
import type { AiRuntimeConfig, AiTokenUsage } from '../types'
import type { FindingView, ImageView, JobView, ScanLogsView, ScheduleInput, ScheduleView } from '@/api/types'

export interface TidecheckAgentDeps {
  getConfig: () => AiRuntimeConfig
  getLanguageModel?: () => LanguageModel | null
  getAttachedImageIds: () => string[]
  getImages: () => ImageView[]
  loadImages: () => Promise<void>
  registerImage: (reference: string, architecture: string) => Promise<void>
  triggerScan: (imageId: string, scanners: string[]) => Promise<JobView>
  getSchedules: () => ScheduleView[]
  loadSchedules: () => Promise<void>
  createSchedule: (input: ScheduleInput) => Promise<void>
  updateSchedule: (id: string, input: ScheduleInput) => Promise<void>
  removeSchedule: (id: string) => Promise<void>
  recordUsage: (usage: Partial<AiTokenUsage>) => void
  onJobsTriggered?: (jobs: JobView[]) => void
  pollIntervalMs?: number
}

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
