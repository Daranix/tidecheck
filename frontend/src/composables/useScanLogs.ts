import { useIntervalFn } from '@vueuse/core'
import { computed, nextTick, shallowRef, useTemplateRef, type Ref } from 'vue'
import { apiFetch } from '@/api/client'
import type { ScanLogsView } from '@/api/types'
import { parseAnsiSegments } from '@/lib/ansi'

export interface UseScanLogsOptions {
  scanId: Ref<string | null>
  onFinished?: () => void
  errorFallback: () => string
}

/**
 * Loads one scan's terminal log in chunks and polls while the job is running.
 * The template ref is named `logPre`.
 */
export function useScanLogs(options: UseScanLogsOptions) {
  const content = shallowRef('')
  const offset = shallowRef(0)
  const finished = shallowRef(false)
  const error = shallowRef<string | null>(null)
  const preRef = useTemplateRef<HTMLPreElement>('logPre')

  const segments = computed(() => (content.value ? parseAnsiSegments(content.value) : []))

  async function fetchChunk(): Promise<void> {
    if (!options.scanId.value) return
    try {
      const wasFinished = finished.value
      const chunk = await apiFetch<ScanLogsView>(
        `/scans/${options.scanId.value}/logs?offset=${offset.value}`,
      )
      if (chunk.content) {
        content.value += chunk.content
        await nextTick()
        if (preRef.value) {
          preRef.value.scrollTop = preRef.value.scrollHeight
        }
      }
      offset.value = chunk.offset
      finished.value = chunk.finished
      error.value = null
      if (!wasFinished && chunk.finished) {
        options.onFinished?.()
      }
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : options.errorFallback()
    }
  }

  const { pause, resume } = useIntervalFn(
    () => {
      if (!finished.value) {
        void fetchChunk()
      } else {
        pause()
      }
    },
    1000,
    { immediate: false },
  )

  function reset(): void {
    pause()
    content.value = ''
    offset.value = 0
    finished.value = false
    error.value = null
  }

  async function start(): Promise<void> {
    await fetchChunk()
    if (!finished.value) {
      resume()
    }
  }

  return { content, offset, finished, error, preRef, segments, fetchChunk, pause, resume, reset, start }
}
