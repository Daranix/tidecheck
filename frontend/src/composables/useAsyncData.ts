import { useAsyncState, watchDebounced } from '@vueuse/core'
import {
  computed,
  getCurrentScope,
  onScopeDispose,
  readonly,
  shallowRef,
  watch,
  type ComputedRef,
  type Ref,
  type WatchSource,
} from 'vue'

export type AsyncDataStatus = 'idle' | 'pending' | 'success' | 'error'

export interface AsyncDataContext {
  signal: AbortSignal
}

export interface UseAsyncDataOptions<TData, TTransformed = TData> {
  /** Factory returning a fresh initial or reset value (Nuxt-style default). */
  default: () => TTransformed
  /** Execute automatically on creation. Defaults to true. */
  immediate?: boolean
  /** Reset data back to default() before each execution. Defaults to false (stale-while-revalidate). */
  resetOnExecute?: boolean
  /** Reactive sources whose changes trigger a refresh. */
  watch?: WatchSource[]
  /** Optional debounce delay (ms) applied when watch sources change. */
  watchDebounce?: number
  /** Transform raw fetched data before storing it in `data`. */
  transform?: (data: TData) => TTransformed
  /** Invoked when the latest active execution resolves without being aborted. */
  onSuccess?: (data: TTransformed) => void
  /** Invoked when an execution fails with a non-abort error. */
  onError?: (error: unknown) => void
}

export interface UseAsyncDataReturn<TTransformed, TParams extends unknown[] = []> {
  data: Ref<TTransformed>
  pending: Readonly<Ref<boolean>>
  ready: Readonly<Ref<boolean>>
  status: ComputedRef<AsyncDataStatus>
  error: ComputedRef<string | null>
  rawError: Readonly<Ref<unknown>>
  execute: (...args: TParams) => Promise<TTransformed | undefined>
  refresh: (...args: TParams) => Promise<TTransformed | undefined>
  clear: () => void
}

function createAbortError(): Error {
  if (typeof DOMException !== 'undefined') {
    return new DOMException('The operation was aborted.', 'AbortError')
  }
  const err = new Error('The operation was aborted.')
  err.name = 'AbortError'
  return err
}

export function isAbortError(cause: unknown): boolean {
  if (typeof DOMException !== 'undefined' && cause instanceof DOMException) {
    return cause.name === 'AbortError'
  }
  return cause instanceof Error && cause.name === 'AbortError'
}

/**
 * Nuxt `useAsyncData`-inspired reactive async loader backed by VueUse `useAsyncState`.
 * Adds AbortController cancellation for overlapping/disposed calls, reactive `watch`/`watchDebounce`,
 * normalized error strings, `status`, `refresh`, and `clear`.
 */
export function useAsyncData<
  TData,
  TTransformed = TData,
  TParams extends unknown[] = [],
>(
  handler: (ctx: AsyncDataContext, ...args: TParams) => Promise<TData>,
  options: UseAsyncDataOptions<TData, TTransformed>,
): UseAsyncDataReturn<TTransformed, TParams> {
  const hasExecuted = shallowRef(false)
  let activeController: AbortController | null = null
  let pendingController: AbortController | null = null

  function abortActive(): void {
    if (activeController) {
      activeController.abort()
      activeController = null
    }
    pendingController = null
  }

  const asyncState = useAsyncState<TTransformed, TParams, true>(
    async (...args: TParams) => {
      const controller = pendingController ?? new AbortController()
      pendingController = null
      const raw = await handler({ signal: controller.signal }, ...args)
      if (controller.signal.aborted || activeController !== controller) {
        throw createAbortError()
      }
      return options.transform ? options.transform(raw) : (raw as unknown as TTransformed)
    },
    options.default(),
    {
      immediate: false,
      resetOnExecute: false,
      shallow: true,
      onSuccess(data) {
        options.onSuccess?.(data)
      },
      onError(cause) {
        if (isAbortError(cause)) {
          if (isAbortError(asyncState.error.value)) {
            asyncState.error.value = undefined
          }
          return
        }
        options.onError?.(cause)
      },
    },
  )

  async function execute(...args: TParams): Promise<TTransformed | undefined> {
    abortActive()
    const controller = new AbortController()
    activeController = controller
    pendingController = controller
    hasExecuted.value = true

    if (options.resetOnExecute) {
      asyncState.state.value = options.default()
    }

    try {
      return await asyncState.executeImmediate(...args)
    } finally {
      if (activeController === controller) {
        activeController = null
      }
    }
  }

  function clear(): void {
    abortActive()
    hasExecuted.value = false
    asyncState.state.value = options.default()
    asyncState.error.value = undefined
    asyncState.isReady.value = false
    asyncState.isLoading.value = false
  }

  const error = computed<string | null>(() => {
    const raw = asyncState.error.value
    if (raw === undefined || raw === null || isAbortError(raw)) {
      return null
    }
    return raw instanceof Error ? raw.message : String(raw)
  })

  const status = computed<AsyncDataStatus>(() => {
    if (!hasExecuted.value) return 'idle'
    if (asyncState.isLoading.value) return 'pending'
    if (error.value !== null) return 'error'
    if (asyncState.isReady.value) return 'success'
    return 'idle'
  })

  if (options.watch?.length) {
    const triggerRefresh = () => {
      void execute(...([] as unknown as TParams))
    }
    if (options.watchDebounce && options.watchDebounce > 0) {
      watchDebounced(options.watch, triggerRefresh, { debounce: options.watchDebounce })
    } else {
      watch(options.watch, triggerRefresh)
    }
  }

  if (getCurrentScope()) {
    onScopeDispose(abortActive)
  }

  if (options.immediate ?? true) {
    void execute(...([] as unknown as TParams))
  }

  return {
    data: asyncState.state,
    pending: readonly(asyncState.isLoading),
    ready: readonly(asyncState.isReady),
    status,
    error,
    rawError: readonly(asyncState.error),
    execute,
    refresh: execute,
    clear,
  }
}
