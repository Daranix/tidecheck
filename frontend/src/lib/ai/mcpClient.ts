import { createMCPClient, MCPClientError } from '@ai-sdk/mcp'
import type { MCPClient } from '@ai-sdk/mcp'
import type { CallToolResult } from '@ai-sdk/mcp'
import { appUrl } from '@/lib/basePath'
import {
  McpToolExecutionError,
  McpUnavailableError,
  type McpProgressNotification,
} from './mcpTypes'

export { McpToolExecutionError, McpUnavailableError } from './mcpTypes'
export type { McpProgressNotification } from './mcpTypes'

let clientPromise: Promise<MCPClient> | null = null

function endpoint(): string {
  if (typeof window !== 'undefined' && window.location?.origin && window.location.origin !== 'null') {
    return `${window.location.origin}${appUrl('/api/mcp')}`
  }
  return 'http://localhost/api/mcp'
}

/** Keeps the access JWT in its HttpOnly cookie: the transport never reads the token from JS. */
function cookieFetch(input: RequestInfo | URL, init?: RequestInit): Promise<Response> {
  return fetch(input, { ...init, credentials: 'include' })
}

/** Drops the cached MCP session (logout, 401, or tests). */
export function resetMcpClient(): void {
  clientPromise = null
}

async function getClient(): Promise<MCPClient> {
  if (!clientPromise) {
    clientPromise = createMCPClient({
      protocolVersionDiscovery: false,
      transport: {
        type: 'http',
        url: endpoint(),
        fetch: cookieFetch,
      },
    })
      .then((client) => client as MCPClient)
      .catch((cause) => {
        clientPromise = null
        throw cause
      })
  }
  return clientPromise
}

function firstText(result: CallToolResult): string | undefined {
  const content = result.content as Array<{ type?: string; text?: string }> | undefined
  const first = content?.[0]
  return first?.type === 'text' ? first.text : undefined
}

export async function callMcpTool<T = Record<string, unknown>>(
  name: string,
  args: Record<string, unknown>,
  options?: {
    signal?: AbortSignal
    onProgress?: (notification: McpProgressNotification) => void
  },
): Promise<T> {
  let client: MCPClient
  try {
    client = await getClient()
  } catch (cause) {
    if (cause instanceof MCPClientError && (cause.statusCode === 401 || cause.statusCode === 403)) {
      clientPromise = null
    }
    throw new McpUnavailableError(
      cause instanceof Error ? cause.message : 'MCP endpoint unreachable',
    )
  }

  let result: CallToolResult
  try {
    result = await client.callTool({
      name,
      arguments: args,
      options: {
        signal: options?.signal,
      },
    })
  } catch (cause) {
    if (
      cause instanceof MCPClientError
      && (cause.statusCode === 401 || cause.statusCode === 404 || cause.statusCode === 405)
    ) {
      clientPromise = null
    }
    throw new McpToolExecutionError(cause instanceof Error ? cause.message : 'MCP request failed')
  }

  if (result.isError) {
    const structured = result.structuredContent as { error?: unknown } | undefined
    const message =
      (structured && typeof structured.error === 'string' && structured.error)
      || firstText(result)
      || 'MCP tool failed'
    throw new McpToolExecutionError(message)
  }
  if (result.structuredContent !== undefined) {
    return result.structuredContent as T
  }
  const text = firstText(result)
  if (text) {
    try {
      return JSON.parse(text) as T
    } catch {
      return { text } as T
    }
  }
  return {} as T
}
