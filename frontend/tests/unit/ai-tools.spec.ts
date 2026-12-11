import { describe, expect, it, vi } from 'vitest'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import { apiFetch } from '@/api/client'
import { createTools, type ToolContext } from '@/lib/ai/agentTransport/tools'

const finding = {
  id: 'f1',
  scanJobId: 'j1',
  scanner: 'trivy',
  vulnId: 'CVE-1',
  severity: 'HIGH',
  component: 'openssl',
  version: '3.0',
  detail: null,
  sources: [],
  ignored: false,
  note: null,
  createdAt: '2026-01-01T00:00:00Z',
}

describe('AI transport tools', () => {
  it('searchFindings reports the real total from the paged payload', async () => {
    vi.mocked(apiFetch).mockResolvedValue({
      items: [finding],
      totalItems: 37,
      totalPages: 37,
      page: 1,
      size: 1,
    })
    const context = {
      invokedTools: [],
      runMcpOrFallback: async (
        _name: string,
        _args: unknown,
        fallback: () => Promise<unknown>,
      ) => fallback(),
      abortSignal: undefined,
    } as unknown as ToolContext
    const tools = createTools(context)

    const result = (await tools.searchFindings.execute!(
      { limit: 50 },
      { toolCallId: 'call-1', messages: [], context: {} },
    )) as { total: number; returned: number }

    expect(result.total).toBe(37)
    expect(result.returned).toBe(1)
  })

  it('searchFindings keeps the item count as total when the API returns a bare array', async () => {
    vi.mocked(apiFetch).mockResolvedValue([finding])
    const context = {
      invokedTools: [],
      runMcpOrFallback: async (
        _name: string,
        _args: unknown,
        fallback: () => Promise<unknown>,
      ) => fallback(),
      abortSignal: undefined,
    } as unknown as ToolContext
    const tools = createTools(context)

    const result = (await tools.searchFindings.execute!(
      { limit: 50 },
      { toolCallId: 'call-2', messages: [], context: {} },
    )) as { total: number; returned: number }

    expect(result.total).toBe(1)
    expect(result.returned).toBe(1)
  })
})
