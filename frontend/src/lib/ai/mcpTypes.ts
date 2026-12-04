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
