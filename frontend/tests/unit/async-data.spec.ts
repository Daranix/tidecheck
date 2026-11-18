import { effectScope, nextTick, ref } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { isAbortError, useAsyncData } from '@/composables/useAsyncData'

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

describe('useAsyncData (VueUse useAsyncState wrapper)', () => {
  beforeEach(() => {
    vi.useFakeTimers()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('executes immediately by default and transitions pending -> success', async () => {
    const req = deferred<string[]>()
    const onSuccess = vi.fn()

    const resource = useAsyncData(() => req.promise, {
      default: () => [] as string[],
      onSuccess,
    })

    expect(resource.pending.value).toBe(true)
    expect(resource.status.value).toBe('pending')
    expect(resource.ready.value).toBe(false)
    expect(resource.data.value).toEqual([])

    req.resolve(['trivy', 'grype'])
    await vi.waitFor(() => {
      expect(resource.ready.value).toBe(true)
    })

    expect(resource.status.value).toBe('success')
    expect(resource.pending.value).toBe(false)
    expect(resource.error.value).toBeNull()
    expect(resource.data.value).toEqual(['trivy', 'grype'])
    expect(onSuccess).toHaveBeenCalledWith(['trivy', 'grype'])
  })

  it('stays idle until execute() when immediate is false and transforms payload', async () => {
    const handler = vi.fn(async (_ctx, multiplier: number) => ({ total: 5 * multiplier }))

    const resource = useAsyncData(handler, {
      default: () => 0,
      immediate: false,
      transform: (raw) => raw.total,
    })

    expect(resource.status.value).toBe('idle')
    expect(resource.pending.value).toBe(false)
    expect(handler).not.toHaveBeenCalled()

    await resource.execute(4)
    expect(resource.status.value).toBe('success')
    expect(resource.data.value).toBe(20)
    expect(handler).toHaveBeenCalledWith({ signal: expect.any(AbortSignal) }, 4)
  })

  it('normalizes errors without firing global reportError', async () => {
    const onError = vi.fn()
    const reportSpy = vi.fn()
    const originalReportError = globalThis.reportError
    globalThis.reportError = reportSpy

    try {
      const resource = useAsyncData<string>(
        async () => {
          throw new Error('upstream timeout')
        },
        {
          default: () => '',
          immediate: false,
          onError,
        },
      )

      await resource.execute()

      expect(resource.status.value).toBe('error')
      expect(resource.error.value).toBe('upstream timeout')
      expect(onError).toHaveBeenCalledTimes(1)
      expect(reportSpy).not.toHaveBeenCalled()
    } finally {
      globalThis.reportError = originalReportError
    }
  })

  it('resets state freshly when resetOnExecute is true and on clear()', async () => {
    let calls = 0
    const resource = useAsyncData(
      async () => {
        calls += 1
        return { count: calls }
      },
      {
        default: () => ({ count: 0 }),
        immediate: false,
        resetOnExecute: true,
      },
    )

    await resource.execute()
    expect(resource.data.value).toEqual({ count: 1 })

    const secondPromise = resource.refresh()
    expect(resource.data.value).toEqual({ count: 0 })
    await secondPromise
    expect(resource.data.value).toEqual({ count: 2 })

    const beforeClear = resource.data.value
    resource.clear()
    expect(resource.status.value).toBe('idle')
    expect(resource.error.value).toBeNull()
    expect(resource.ready.value).toBe(false)
    expect(resource.data.value).toEqual({ count: 0 })
    expect(resource.data.value).not.toBe(beforeClear)
  })

  it('aborts superseded requests, ignores stale results, and suppresses AbortError', async () => {
    const first = deferred<string>()
    const second = deferred<string>()
    const signals: AbortSignal[] = []
    const onSuccess = vi.fn()
    const onError = vi.fn()

    let call = 0
    const resource = useAsyncData(
      ({ signal }) => {
        signals.push(signal)
        call += 1
        return call === 1 ? first.promise : second.promise
      },
      {
        default: () => 'init',
        immediate: false,
        onSuccess,
        onError,
      },
    )

    const p1 = resource.execute()
    expect(signals[0].aborted).toBe(false)

    const p2 = resource.execute()
    expect(signals[0].aborted).toBe(true)
    expect(signals[1].aborted).toBe(false)

    second.resolve('fresh')
    await p2
    expect(resource.data.value).toBe('fresh')
    expect(resource.status.value).toBe('success')

    first.resolve('stale')
    await p1
    expect(resource.data.value).toBe('fresh')
    expect(onSuccess).toHaveBeenCalledTimes(1)
    expect(onSuccess).toHaveBeenCalledWith('fresh')
    expect(onError).not.toHaveBeenCalled()
  })

  it('auto-refreshes when watched sources change with debounce', async () => {
    const query = ref('a')
    const handler = vi.fn(async () => query.value.toUpperCase())

    const scope = effectScope()
    let resource!: ReturnType<typeof useAsyncData<string>>
    scope.run(() => {
      resource = useAsyncData(handler, {
        default: () => '',
        watch: [query],
        watchDebounce: 200,
      })
    })

    await vi.waitFor(() => expect(resource.ready.value).toBe(true))
    expect(handler).toHaveBeenCalledTimes(1)
    expect(resource.data.value).toBe('A')

    query.value = 'ab'
    await nextTick()
    query.value = 'abc'
    await nextTick()
    expect(handler).toHaveBeenCalledTimes(1)

    await vi.advanceTimersByTimeAsync(200)
    await vi.waitFor(() => expect(resource.data.value).toBe('ABC'))
    expect(handler).toHaveBeenCalledTimes(2)

    scope.stop()
  })

  it('aborts active requests when clear() or scope disposal runs', async () => {
    const signals: AbortSignal[] = []
    const first = deferred<string>()

    const scope = effectScope()
    let resource!: ReturnType<typeof useAsyncData<string>>
    scope.run(() => {
      resource = useAsyncData(
        ({ signal }) => {
          signals.push(signal)
          return first.promise
        },
        {
          default: () => 'empty',
          immediate: false,
        },
      )
    })

    const inflight = resource.execute()
    expect(signals[0].aborted).toBe(false)

    resource.clear()
    expect(signals[0].aborted).toBe(true)
    expect(resource.status.value).toBe('idle')

    const abortErr = Object.assign(new Error('Aborted'), { name: 'AbortError' })
    expect(isAbortError(abortErr)).toBe(true)
    first.reject(abortErr)
    await inflight

    expect(resource.error.value).toBeNull()
    expect(resource.status.value).toBe('idle')

    const secondSignals: AbortSignal[] = []
    const second = deferred<string>()
    scope.run(() => {
      const disposedResource = useAsyncData(
        ({ signal }) => {
          secondSignals.push(signal)
          return second.promise
        },
        { default: () => '' },
      )
      expect(disposedResource.pending.value).toBe(true)
    })
    expect(secondSignals[0].aborted).toBe(false)
    scope.stop()
    expect(secondSignals[0].aborted).toBe(true)
  })
})
