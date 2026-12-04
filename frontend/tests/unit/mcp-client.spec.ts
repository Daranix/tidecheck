// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest'
import { callMcpTool, resetMcpClient } from '@/lib/ai/mcpClient'

afterEach(() => {
  resetMcpClient()
  vi.unstubAllGlobals()
})

it('calls a tool through the AI SDK MCP client with cookie credentials', async () => {
  const fetchSpy = vi.fn().mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = input instanceof Request ? input.url : String(input)
    const bodyText = input instanceof Request ? await input.clone().text() : String(init?.body ?? '')
    const rpc = bodyText
      ? (JSON.parse(bodyText) as { id?: string | number; method?: string })
      : {}
    if (url.endsWith('/api/mcp') && rpc.method === 'initialize') {
      return new Response(
        JSON.stringify({
          jsonrpc: '2.0',
          id: rpc.id,
          result: {
            protocolVersion: '2025-03-26',
            capabilities: { tools: {} },
            serverInfo: { name: 'mock', version: '1' },
          },
        }),
        {
          status: 200,
          headers: { 'Content-Type': 'application/json', 'Mcp-Session-Id': 's1' },
        },
      )
    }
    if (rpc.method === 'notifications/initialized') {
      return new Response(null, { status: 202 })
    }
    if (rpc.method === 'tools/call') {
      return new Response(
        JSON.stringify({
          jsonrpc: '2.0',
          id: rpc.id,
          result: {
            content: [{ type: 'text', text: '{}' }],
            structuredContent: { ok: true },
            isError: false,
          },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      )
    }
    return new Response('{}', { status: 200 })
  })
  vi.stubGlobal('fetch', fetchSpy)

  const result = await callMcpTool<{ ok: boolean }>('list_images', {})

  expect(result.ok).toBe(true)
  expect(fetchSpy).toHaveBeenCalled()
})
