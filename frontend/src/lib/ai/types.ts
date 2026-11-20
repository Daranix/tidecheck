import type { UIMessage } from 'ai'
import type { JobStatus } from '@/api/types'
import type { ScannerName } from '@/schemas/constants'

export type ReasoningEffort = 'low' | 'medium' | 'high'

export interface AiEndpointConfig {
  endpoint: string
  apiKey: string
  modelId: string
  reasoningEffort: ReasoningEffort
  requireConfirmation: boolean
}

export interface AiModelOption {
  id: string
  label: string
  provider: string
  isLocal?: boolean
}

export const BUILTIN_LOCAL_MODEL_ID = 'tidecheck-assistant'

export const DEFAULT_MODEL_OPTIONS: AiModelOption[] = [
  { id: BUILTIN_LOCAL_MODEL_ID, label: 'Tidecheck NL Agent', provider: 'Built-in', isLocal: true },
  { id: 'gpt-4o-mini', label: 'GPT-4o mini', provider: 'OpenAI-compatible' },
  { id: 'gpt-4o', label: 'GPT-4o', provider: 'OpenAI-compatible' },
  { id: 'claude-3-7-sonnet', label: 'Claude 3.7 Sonnet', provider: 'OpenAI-compatible' },
  { id: 'llama3.3:70b', label: 'Llama 3.3 70B', provider: 'Ollama / Local' },
  { id: 'qwen2.5-coder:32b', label: 'Qwen 2.5 Coder 32B', provider: 'Ollama / Local' },
]

export interface AiTokenUsage {
  inputTokens: number
  outputTokens: number
  reasoningTokens: number
  totalTokens: number
  contextLimit: number
}

export type AiStepStatus = 'pending' | 'running' | 'completed' | 'error'

export interface AiChainStep {
  id: string
  label: string
  detail?: string
  status: AiStepStatus
  durationMs?: number
}

export interface AiPlanStep {
  id: string
  title: string
  description?: string
  status: AiStepStatus
}

export interface AiQueueEntry {
  id: string
  label: string
  detail?: string
  status: 'pending' | 'completed' | 'error'
  timestamp: string
}

export interface AiFileTreeNode {
  id: string
  name: string
  path: string
  type: 'folder' | 'file'
  meta?: string
  content?: string
  children?: AiFileTreeNode[]
}

export interface AiInlineCitationItem {
  id: string
  label: string
  kind: 'image' | 'job' | 'schedule'
  summary: string
  status?: string
  to: string
}

export interface AiSourceItem {
  id: string
  title: string
  url: string
  description?: string
}

export interface AiSubagentReport {
  id: string
  name: string
  status: 'running' | 'completed' | 'error'
  summary: string
  tools: string[]
}

export interface AiTaskItem {
  id: string
  title: string
  detail?: string
  status: AiStepStatus
  duration?: string
}

export interface AiTerminalEntry {
  id: string
  jobId: number
  title: string
  command: string
  status: JobStatus
  content: string
  finished: boolean
}

export interface AiTestCheck {
  name: string
  scanner: string
  passed: boolean
  message: string
  severitySummary?: string
}

export interface AiTestResultSuite {
  id: string
  imageReference: string
  jobId: number
  status: JobStatus
  checks: AiTestCheck[]
}

export interface AiStackTraceInfo {
  id: string
  title: string
  message: string
  frames: string[]
}

export interface AiAttachedImage {
  id: number
  reference: string
  architecture: string
}

export interface AiMessageMetadata {
  createdAt?: string
  modelId?: string
  reasoningDurationSec?: number
  attachedImages?: AiAttachedImage[]
  usage?: Partial<AiTokenUsage>
  chainOfThought?: AiChainStep[]
  plan?: AiPlanStep[]
  subagent?: AiSubagentReport
  tasks?: AiTaskItem[]
  queueEntries?: AiQueueEntry[]
  terminals?: AiTerminalEntry[]
  testResults?: AiTestResultSuite[]
  fileTree?: AiFileTreeNode[]
  citations?: AiInlineCitationItem[]
  sources?: AiSourceItem[]
  stackTrace?: AiStackTraceInfo
  checkpointLabel?: string
}

export interface AiDataParts extends Record<string, unknown> {
  'chain-of-thought': AiChainStep[]
  plan: AiPlanStep[]
  subagent: AiSubagentReport
  tasks: AiTaskItem[]
  queue: AiQueueEntry[]
  terminal: AiTerminalEntry
  'test-results': AiTestResultSuite
  'file-tree': AiFileTreeNode[]
  citations: AiInlineCitationItem[]
  sources: AiSourceItem[]
  'stack-trace': AiStackTraceInfo
}

export type TidecheckUIMessage = UIMessage<AiMessageMetadata, AiDataParts>

export type AiSuggestedScanners = ScannerName[]
