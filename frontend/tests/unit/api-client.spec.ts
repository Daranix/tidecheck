// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, apiFetch, setUnauthorizedHandler } from '@/api/client'

describe('apiFetch', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    setUnauthorizedHandler(null)
  })

  afterEach(() => {
    setUnauthorizedHandler(null)
  })

  it('includes credentials and parses JSON', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ username: 'admin' }), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        }),
      ),
    )

    const result = await apiFetch<{ username: string }>('/auth/me')
    expect(result).toEqual({ username: 'admin' })
    expect(fetch).toHaveBeenCalledWith(
      '/api/auth/me',
      expect.objectContaining({ credentials: 'include' }),
    )
  })

  it('omits automatic JSON Content-Type for FormData and Blob bodies', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockImplementation(() =>
        Promise.resolve(new Response(JSON.stringify({ ok: true }), { status: 200 })),
      ),
    )

    const blob = new Blob(['tar-bytes'])
    await apiFetch('/images/import', { method: 'POST', body: blob })
    expect(fetch).toHaveBeenCalledWith(
      '/api/images/import',
      expect.objectContaining({
        headers: {},
      }),
    )

    const form = new FormData()
    form.append('file', blob, 'archive.tar')
    await apiFetch('/images/import', { method: 'POST', body: form })
    expect(fetch).toHaveBeenLastCalledWith(
      '/api/images/import',
      expect.objectContaining({
        headers: {},
      }),
    )
  })

  it('throws ApiError and notifies unauthorized handler except on auth endpoints', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)
    vi.stubGlobal(
      'fetch',
      vi.fn().mockImplementation(() => Promise.resolve(new Response('', { status: 401 }))),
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

  it('captures structured fields on ApiError when provided', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        new Response(
          JSON.stringify({
            error: 'validation failed',
            fields: { endpoint: 'must be http or https' },
          }),
          { status: 400, headers: { 'Content-Type': 'application/json' } },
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
      expect(apiErr.message).toBe('validation failed')
      expect(apiErr.fields).toEqual({ endpoint: 'must be http or https' })
    }
  })
})
