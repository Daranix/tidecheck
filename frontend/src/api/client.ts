import { appUrl } from '@/lib/basePath'

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly fields?: Record<string, string>,
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

type UnauthorizedHandler = () => void
let onUnauthorized: UnauthorizedHandler | null = null
let refreshing: Promise<boolean> | null = null

export function setUnauthorizedHandler(handler: UnauthorizedHandler | null): void {
  onUnauthorized = handler
}

/**
 * Rotates the refresh cookie at most once at a time: concurrent 401s share the same
 * refresh request instead of replaying the token (which the backend treats as reuse).
 */
async function refreshSession(): Promise<boolean> {
  if (!refreshing) {
    refreshing = fetch(appUrl('/api/auth/refresh'), { method: 'POST', credentials: 'include' })
      .then((response) => response.ok)
      .catch(() => false)
      .finally(() => {
        refreshing = null
      })
  }
  return refreshing
}

function isAuthPath(path: string): boolean {
  return (
    path.startsWith('/auth/login')
    || path.startsWith('/auth/me')
    || path.startsWith('/auth/password')
    || path.startsWith('/auth/refresh')
  )
}

function isBinaryOrFormBody(body: BodyInit | null | undefined): boolean {
  if (!body) return false
  return (
    typeof body !== 'string'
    && (body instanceof FormData
      || body instanceof Blob
      || body instanceof ArrayBuffer
      || ArrayBuffer.isView(body))
  )
}

export async function apiFetch<T>(path: string, init: RequestInit = {}): Promise<T> {
  return request<T>(path, init, false)
}

async function request<T>(path: string, init: RequestInit, retried: boolean): Promise<T> {
  const hasJsonStringBody = typeof init.body === 'string' && !isBinaryOrFormBody(init.body)
  const response = await fetch(appUrl(`/api${path}`), {
    ...init,
    credentials: 'include',
    headers: {
      ...(hasJsonStringBody ? { 'Content-Type': 'application/json' } : {}),
      ...init.headers,
    },
  })

  if (!response.ok) {
    if (response.status === 401 && !isAuthPath(path)) {
      if (!retried && (await refreshSession())) {
        return request<T>(path, init, true)
      }
      onUnauthorized?.()
    }
    let message = `Request failed: ${response.status}`
    let fields: Record<string, string> | undefined
    try {
      const payload = (await response.json()) as {
        error?: string
        fields?: Record<string, string>
      }
      if (payload.error) message = payload.error
      if (payload.fields && typeof payload.fields === 'object') {
        fields = payload.fields
      }
    } catch {
      // Error responses are not guaranteed to carry a JSON body.
    }
    throw new ApiError(response.status, message, fields)
  }

  if (response.status === 204) {
    return undefined as T
  }

  return (await response.json()) as T
}
