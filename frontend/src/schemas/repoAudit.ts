import { z } from 'zod'
import type { RepoAuditStreamEvent } from '@/api/types'

const repoAuditPhaseSchema = z.enum(['checkout', 'streaming'])
const repoAuditFocusSchema = z.enum(['SECURITY_AUDIT', 'AUTH_FLOWS', 'REMEDIATION_PATCHES'])

const repoAuditUsageSchema = z.object({
  prompt_tokens: z.number().optional(),
  completion_tokens: z.number().optional(),
  total_tokens: z.number().optional(),
})

const repoAuditContextMetaSchema = z.object({
  repositoryName: z.string(),
  branch: z.string(),
  commit: z.string(),
  totalFiles: z.number(),
  includedFiles: z.number(),
  skippedFiles: z.number(),
  totalLines: z.number(),
  totalChars: z.number(),
  estimatedTokens: z.number(),
  truncated: z.boolean(),
  semgrepFindingCount: z.number(),
  linkedImageReference: z.string().nullable(),
  linkedImageFindingCount: z.number(),
  linkedImagePackageCount: z.number(),
  modelId: z.string(),
  focus: repoAuditFocusSchema,
  chunks: z.number(),
  ragUsed: z.boolean(),
})

const repoAuditStatusPayloadSchema = z.object({ phase: repoAuditPhaseSchema })
const repoAuditDeltaPayloadSchema = z.object({ text: z.string() })
const repoAuditDonePayloadSchema = z.object({ usage: repoAuditUsageSchema.nullable().optional() })
const repoAuditErrorPayloadSchema = z.object({ error: z.string() })

export const apiErrorPayloadSchema = z.object({
  error: z.string().optional(),
})

export function parseRepoAuditEvent(
  eventName: string,
  rawData: string,
): RepoAuditStreamEvent | null {
  let json: unknown
  try {
    json = JSON.parse(rawData)
  } catch {
    return null
  }

  switch (eventName) {
    case 'status': {
      const parsed = repoAuditStatusPayloadSchema.safeParse(json)
      return parsed.success ? { type: 'status', phase: parsed.data.phase } : null
    }
    case 'context': {
      const parsed = repoAuditContextMetaSchema.safeParse(json)
      return parsed.success ? { type: 'context', meta: parsed.data } : null
    }
    case 'delta': {
      const parsed = repoAuditDeltaPayloadSchema.safeParse(json)
      return parsed.success ? { type: 'delta', text: parsed.data.text } : null
    }
    case 'done': {
      const parsed = repoAuditDonePayloadSchema.safeParse(json)
      return parsed.success ? { type: 'done', usage: parsed.data.usage ?? null } : null
    }
    case 'error': {
      const parsed = repoAuditErrorPayloadSchema.safeParse(json)
      return parsed.success ? { type: 'error', error: parsed.data.error } : null
    }
    default:
      return null
  }
}
