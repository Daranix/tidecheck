// @vitest-environment jsdom
import { faker } from '@faker-js/faker'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { ApiError, apiFetch, setUnauthorizedHandler } from '@/api/client'

const BASE_URL = 'http://localhost:3000'
const server = setupServer()
let lastInit: RequestInit | undefined

beforeAll(() => {
  server.listen()
  // apiFetch builds relative URLs; Node's fetch needs an absolute one before MSW can match it.
  const interceptedFetch = globalThis.fetch
  vi.stubGlobal('fetch', (input: RequestInfo | URL, init?: RequestInit) => {
    lastInit = init
    return interceptedFetch(
      typeof input === 'string' ? new URL(input, BASE_URL).toString() : input,
      init,
    )
  })
})

afterEach(() => {
  server.resetHandlers()
  setUnauthorizedHandler(null)
})

afterAll(() => {
  server.close()
  vi.unstubAllGlobals()
})

describe('apiFetch', () => {
  it('includes credentials and parses JSON', async () => {
    const username = faker.internet.username()
    server.use(
      http.get(`${BASE_URL}/api/auth/me`, () => HttpResponse.json({ username })),
    )

    const result = await apiFetch<{ username: string }>('/auth/me')
    const capturedInit = lastInit
    expect(result).toEqual({ username })
    expect(capturedInit?.credentials).toBe('include')
  })

  it('omits automatic JSON Content-Type for FormData and Blob bodies', async () => {
    const contentTypeByCall: Array<string | null> = []
    server.use(
      http.post(`${BASE_URL}/api/images/import`, ({ request }) => {
        contentTypeByCall.push(request.headers.get('content-type'))
        return HttpResponse.json({ ok: true })
      }),
    )

    const blob = new Blob(['tar-bytes'])
    await apiFetch('/images/import', { method: 'POST', body: blob })
    const form = new FormData()
    form.append('file', blob, 'archive.tar')
    await apiFetch('/images/import', { method: 'POST', body: form })

    expect(contentTypeByCall[0] ?? '').not.toContain('application/json')
    expect(contentTypeByCall[1] ?? '').not.toContain('application/json')
  })

  it('throws ApiError and notifies unauthorized handler except on auth endpoints', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)
    server.use(
      http.get(`${BASE_URL}/api/auth/me`, () => new HttpResponse(null, { status: 401 })),
      http.post(`${BASE_URL}/api/auth/login`, () => new HttpResponse(null, { status: 401 })),
      http.post(`${BASE_URL}/api/auth/password`, () => new HttpResponse(null, { status: 401 })),
      http.get(`${BASE_URL}/api/images`, () => new HttpResponse(null, { status: 401 })),
      http.post(`${BASE_URL}/api/auth/refresh`, () => new HttpResponse(null, { status: 401 })),
    )

    await expect(apiFetch('/auth/me')).rejects.toBeInstanceOf(ApiError)
    expect(handler).not.toHaveBeenCalled()

    await expect(apiFetch('/auth/login', { method: 'POST' })).rejects.toBeInstanceOf(ApiError)
    expect(handler).not.toHaveBeenCalled()

    await expect(apiFetch('/auth/password', { method: 'POST' })).rejects.toBeInstanceOf(ApiError)
    expect(handler).not.toHaveBeenCalled()

    await expect(apiFetch('/images')).rejects.toBeInstanceOf(ApiError)
    expect(handler).toHaveBeenCalledTimes(1)
  })

  it('refreshes once and retries the request after a 401', async () => {
    let imageCalls = 0
    let refreshCalls = 0
    server.use(
      http.get(`${BASE_URL}/api/images`, () => {
        imageCalls += 1
        return imageCalls === 1
          ? new HttpResponse(null, { status: 401 })
          : HttpResponse.json([{ id: '1' }])
      }),
      http.post(`${BASE_URL}/api/auth/refresh`, () => {
        refreshCalls += 1
        return new HttpResponse(null, { status: 204 })
      }),
    )

    const result = await apiFetch<Array<{ id: number }>>('/images')

    expect(result).toEqual([{ id: '1' }])
    expect(imageCalls).toBe(2)
    expect(refreshCalls).toBe(1)
  })

  it('captures structured fields on ApiError when provided', async () => {
    const message = faker.lorem.sentence()
    server.use(
      http.put(`${BASE_URL}/api/settings/ai`, () =>
        HttpResponse.json(
          { error: message, fields: { endpoint: 'must be http or https' } },
          { status: 400 },
        ),
      ),
    )

    try {
      await apiFetch('/settings/ai', { method: 'PUT', body: '{}' })
      expect.unreachable('expected ApiError')
    } catch (err) {
      expect(err).toBeInstanceOf(ApiError)
      const apiErr = err as ApiError
      expect(apiErr.status).toBe(400)
      expect(apiErr.message).toBe(message)
      expect(apiErr.fields).toEqual({ endpoint: 'must be http or https' })
    }
  })
})
