import { shallowRef, type Ref } from 'vue'

export interface SplitResizeOptions {
  minStart?: number
  minEnd?: number
  step?: number
  initial?: number
}

/**
 * Pointer and keyboard resizing for a two-pane split. The start pane width is clamped so the
 * end pane never drops below its minimum.
 */
export function useSplitResize(container: Ref<HTMLElement | null>, options: SplitResizeOptions = {}) {
  const minStart = options.minStart ?? 200
  const minEnd = options.minEnd ?? 320
  const step = options.step ?? 16
  const size = shallowRef(options.initial ?? 280)
  const resizing = shallowRef(false)
  let stopResize: (() => void) | null = null

  function clamp(value: number): number {
    const total = container.value?.clientWidth ?? 0
    if (total <= 0) return Math.max(minStart, value)
    const max = Math.max(minStart, total - minEnd - step)
    return Math.min(Math.max(minStart, value), max)
  }

  function start(event: PointerEvent): void {
    if (event.button !== 0) return
    event.preventDefault()
    stopResize?.()
    resizing.value = true
    const startX = event.clientX
    const startWidth = size.value
    const move = (moveEvent: PointerEvent) => {
      size.value = clamp(startWidth + moveEvent.clientX - startX)
    }
    const stop = () => {
      resizing.value = false
      window.removeEventListener('pointermove', move)
      window.removeEventListener('pointerup', stop)
      window.removeEventListener('pointercancel', stop)
      stopResize = null
    }
    stopResize = stop
    window.addEventListener('pointermove', move)
    window.addEventListener('pointerup', stop)
    window.addEventListener('pointercancel', stop)
  }

  function onKeydown(event: KeyboardEvent): void {
    if (event.key === 'ArrowLeft') {
      size.value = clamp(size.value - step)
    } else if (event.key === 'ArrowRight') {
      size.value = clamp(size.value + step)
    } else if (event.key === 'Home') {
      size.value = minStart
    } else if (event.key === 'End') {
      size.value = clamp(Number.MAX_SAFE_INTEGER)
    } else {
      return
    }
    event.preventDefault()
  }

  function stop(): void {
    stopResize?.()
    stopResize = null
    resizing.value = false
  }

  return { size, resizing, clamp, start, onKeydown, stop, minStart }
}
