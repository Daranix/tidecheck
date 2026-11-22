export interface McpProgressNotification {
  progress: number
  total: number
  message: string
  data?: Record<string, unknown>
}

export class McpUnavailableError extends Error {
  constructor(message: string) {
    super(message)
    this.name = 'McpUnavailableError'
  }
}

export class McpToolExecutionError extends Error {
  constructor(message: string) {
    super(message)
    this.name = 'McpToolExecutionError'
  }
}

interface JsonRpcEnvelope {
  jsonrpc?: string
  id?: string | number | null
  method?: string
  params?: Record<string, unknown>
  result?: {
    content?: Array<{ type?: string; text?: string }>
    structuredContent?: Record<string, unknown>
    isError?: boolean
  }
  error?: {
    code?: number
    message?: string
  }
}

let rpcCounter = 0

function extractToolPayload<T>(envelope: JsonRpcEnvelope): T {
  if (envelope.error) {
    throw new McpToolExecutionError(envelope.error.message || 'MCP request failed')
  }
  const result = envelope.result
  if (!result) {
    throw new McpToolExecutionError('Empty MCP tool response')
  }
  const structured = result.structuredContent
  if (result.isError) {
    const errMsg =
      (structured && typeof structured.error === 'string' && structured.error)
      || result.content?.[0]?.text
      || 'MCP tool failed'
    throw new McpToolExecutionError(errMsg)
  }
  if (structured !== undefined) {
    return structured as T
  }
  const text = result.content?.[0]?.text
  if (text) {
    try {
      return JSON.parse(text) as T
    } catch {
      return { text } as T
    }
  }
  return {} as T
}

export async function callMcpTool<T = Record<string, unknown>>(
  name: string,
  args: Record<string, unknown>,
  options?: {
    signal?: AbortSignal
    onProgress?: (notification: McpProgressNotification) => void
  },
): Promise<T> {
  if (typeof globalThis.fetch !== 'function') {
    throw new McpUnavailableError('fetch is not available')
  }

  const requestId = `tc-mcp-${++rpcCounter}`
  let response: Response
  try {
    response = await globalThis.fetch('/api/mcp', {
      method: 'POST',
      credentials: 'include',
      signal: options?.signal,
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json, text/event-stream',
      },
      body: JSON.stringify({
        jsonrpc: '2.0',
        id: requestId,
        method: 'tools/call',
        params: {
          name,
          arguments: args,
          _meta: {
            progressToken: requestId,
          },
        },
      }),
    })
  } catch (cause) {
    if (cause instanceof Error && cause.name === 'AbortError') {
      throw cause
    }
    throw new McpUnavailableError(cause instanceof Error ? cause.message : 'MCP endpoint unreachable')
  }

  if (response.status === 404 || response.status === 405) {
    throw new McpUnavailableError(`MCP endpoint returned HTTP ${response.status}`)
  }

  if (!response.ok) {
    let message = `MCP request failed with HTTP ${response.status}`
    try {
      const errBody = (await response.json()) as { error?: string | { message?: string } }
      if (typeof errBody.error === 'string') {
        message = errBody.error
      } else if (errBody.error && typeof errBody.error.message === 'string') {
        message = errBody.error.message
      }
    } catch {
      // Ignore non-JSON error body.
    }
    throw new McpToolExecutionError(message)
  }

  const contentType = (response.headers.get('content-type') || '').toLowerCase()
  if (contentType.includes('text/event-stream') && response.body) {
    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''
    let finalEnvelope: JsonRpcEnvelope | null = null

    const processEventBlock = (block: string) => {
      const dataLines = block
        .split(/\r?\n/)
        .filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).trimStart())
      if (dataLines.length === 0) return
      const rawJson = dataLines.join('\n').trim()
      if (!rawJson || rawJson === '[DONE]') return
      try {
        const parsed = JSON.parse(rawJson) as JsonRpcEnvelope
        if (parsed.method === 'notifications/progress' && parsed.params) {
          options?.onProgress?.({
            progress: Number(parsed.params.progress ?? 0),
            total: Number(parsed.params.total ?? 100),
            message: String(parsed.params.message ?? ''),
            data: (parsed.params.data as Record<string, unknown> | undefined) ?? undefined,
          })
        } else if (parsed.id !== undefined || parsed.result !== undefined || parsed.error !== undefined) {
          finalEnvelope = parsed
        }
      } catch {
        // Ignore malformed SSE chunks.
      }
    }

    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      let sepIndex = buffer.search(/\r?\n\r?\n/)
      while (sepIndex !== -1) {
        const block = buffer.slice(0, sepIndex)
        const match = buffer.slice(sepIndex).match(/^\r?\n\r?\n/)
        buffer = buffer.slice(sepIndex + (match ? match[0].length : 2))
        if (block.trim()) {
          processEventBlock(block)
        }
        sepIndex = buffer.search(/\r?\n\r?\n/)
      }
    }
    if (buffer.trim()) {
      processEventBlock(buffer)
    }
    if (!finalEnvelope) {
      throw new McpToolExecutionError('MCP stream ended without a tool result')
    }
    return extractToolPayload<T>(finalEnvelope)
  }

  const envelope = (await response.json()) as JsonRpcEnvelope
  return extractToolPayload<T>(envelope)
}
