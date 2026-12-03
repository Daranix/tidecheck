<script setup lang="ts">
import { CheckIcon, CopyIcon, GripHorizontal, X } from '@lucide/vue'
import { useClipboard } from '@vueuse/core'
import { computed, nextTick, onBeforeUnmount, onMounted, shallowRef, watch } from 'vue'
import type { CodeAnalysisFileContent, CodeAnalysisFindingView } from '@/api/types'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import { Button } from '@/components/ui/button'
import {
  CodeBlock,
  CodeBlockContent,
  CodeBlockLine,
  CodeBlockToken,
  useHighlightedCode,
} from '@/components/ui/code-block'
import { useTidecheckI18n } from '@/i18n'
import { severityMarkClass } from '@/lib/analysisInsights'
import { snippetLanguage } from '@/lib/codeSnippet'
import { markFindingLines } from '@/lib/fileMarks'

const props = defineProps<{
  file: CodeAnalysisFileContent
  /** Flush rendering for editor-like containers that already draw the frame. */
  plain?: boolean
}>()

const { t } = useTidecheckI18n()

const snippetLines = useHighlightedCode(
  () => props.file.content,
  () => props.file.language || snippetLanguage(props.file.path),
)
const marks = computed(() => markFindingLines(props.file.findings, snippetLines.value.length))

function lineRange(startLine: number, endLine: number): string {
  return t('codeRepositories.findingsLinesRange', { startLine, endLine })
}

/** Findings are only explained on hover, so a line without findings renders no popover. */
function markAt(line: number) {
  return marks.value.get(line)
}

function markClass(line: number): string {
  const mark = marks.value.get(line)
  return mark ? severityMarkClass(mark.severity) : 'border-transparent'
}

const HOVER_OPEN_DELAY = 120
const HOVER_CLOSE_DELAY = 180
const HOVER_GAP = 14
const HOVER_MARGIN = 16
const HOVER_MAX_WIDTH = 384
const HOVER_ESTIMATED_HEIGHT = 260

const DOCK_DEFAULT_HEIGHT = 220
const DOCK_MIN_HEIGHT = 120

/** One shared popover follows the pointer, so only the hovered line owns visible content. */
const hoverFindings = shallowRef<readonly CodeAnalysisFindingView[] | null>(null)
const hoverX = shallowRef(0)
const hoverY = shallowRef(0)
const hoverPanel = shallowRef<HTMLElement | null>(null)
const hoverPanelHeight = shallowRef(0)
let hoverOpenTimer: ReturnType<typeof setTimeout> | null = null
let hoverCloseTimer: ReturnType<typeof setTimeout> | null = null
let hoverPending: readonly CodeAnalysisFindingView[] | null = null

/** The clicked line opens a docked detail panel instead of a floating card. */
const pinnedLine = shallowRef<number | null>(null)
const pinnedFindings = shallowRef<readonly CodeAnalysisFindingView[] | null>(null)
const dockPanel = shallowRef<HTMLElement | null>(null)
const dockHeight = shallowRef(DOCK_DEFAULT_HEIGHT)
let stopDockResize: (() => void) | null = null

const copiedId = shallowRef<number | null>(null)
const { copy } = useClipboard({ copiedDuring: 1600, legacy: true })
let copiedTimer: ReturnType<typeof setTimeout> | null = null

const pinnedLineLabel = computed(() =>
  pinnedLine.value === null ? '' : lineRange(pinnedLine.value, pinnedLine.value),
)

const hoverPanelStyle = computed(() => {
  const viewportWidth = typeof window === 'undefined' ? HOVER_MAX_WIDTH : window.innerWidth
  const viewportHeight = typeof window === 'undefined' ? 0 : window.innerHeight
  const width = Math.min(HOVER_MAX_WIDTH, viewportWidth - HOVER_MARGIN * 2)
  const left = Math.min(
    Math.max(HOVER_MARGIN, hoverX.value),
    Math.max(HOVER_MARGIN, viewportWidth - width - HOVER_MARGIN),
  )
  const height = hoverPanelHeight.value || HOVER_ESTIMATED_HEIGHT
  const below = hoverY.value + HOVER_GAP
  const preferred = below + height > viewportHeight - HOVER_MARGIN
    ? hoverY.value - HOVER_GAP - height
    : below
  const top = Math.min(
    Math.max(HOVER_MARGIN, preferred),
    Math.max(HOVER_MARGIN, viewportHeight - height - HOVER_MARGIN),
  )
  return { left: `${left}px`, top: `${top}px`, width: `${width}px` }
})

function cancelHoverOpen(): void {
  if (hoverOpenTimer) clearTimeout(hoverOpenTimer)
  hoverOpenTimer = null
}

function cancelHoverClose(): void {
  if (hoverCloseTimer) clearTimeout(hoverCloseTimer)
  hoverCloseTimer = null
}

function trackPointer(event: PointerEvent): void {
  hoverX.value = event.clientX
  hoverY.value = event.clientY
}

function enterFindingLine(line: number, event: PointerEvent): void {
  if (pinnedLine.value !== null) return
  const lineFindings = marks.value.get(line)?.findings ?? []
  if (lineFindings.length === 0) return
  cancelHoverClose()
  cancelHoverOpen()
  trackPointer(event)
  hoverPending = lineFindings
  if (hoverFindings.value) {
    hoverFindings.value = lineFindings
    return
  }
  hoverOpenTimer = setTimeout(() => {
    hoverOpenTimer = null
    hoverFindings.value = hoverPending
  }, HOVER_OPEN_DELAY)
}

function moveFindingLine(event: PointerEvent): void {
  if (pinnedLine.value !== null) return
  if (!hoverFindings.value) return
  trackPointer(event)
}

function scheduleHoverClose(): void {
  if (pinnedLine.value !== null) return
  cancelHoverClose()
  hoverCloseTimer = setTimeout(() => {
    hoverCloseTimer = null
    hoverFindings.value = null
  }, HOVER_CLOSE_DELAY)
}

function keepHoverOpen(): void {
  cancelHoverClose()
}

function hideHover(): void {
  cancelHoverOpen()
  cancelHoverClose()
  hoverFindings.value = null
}

function closePinned(): void {
  stopDockResize?.()
  pinnedLine.value = null
  pinnedFindings.value = null
}

/** Clicking a marked line opens its findings in the dock, or closes it when already open. */
function clickFindingLine(line: number, event: PointerEvent): void {
  const lineFindings = marks.value.get(line)?.findings ?? []
  if (lineFindings.length === 0) return
  if (pinnedLine.value === line) {
    closePinned()
    return
  }
  hideHover()
  trackPointer(event)
  pinnedLine.value = line
  pinnedFindings.value = lineFindings
}

function copyFinding(finding: CodeAnalysisFindingView): void {
  copy(
    `${finding.ruleId} (${finding.severity}) ${props.file.path}:${finding.startLine}-${finding.endLine}\n${finding.message}`,
  )
  copiedId.value = finding.id
  if (copiedTimer) clearTimeout(copiedTimer)
  copiedTimer = setTimeout(() => {
    copiedTimer = null
    copiedId.value = null
  }, 1600)
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && pinnedLine.value !== null) closePinned()
}

/** The dock is resized by dragging its header. */
function startDockResize(event: PointerEvent): void {
  if (event.button !== 0) return
  event.preventDefault()
  stopDockResize?.()
  const startY = event.clientY
  const startHeight = dockHeight.value
  const move = (moveEvent: PointerEvent) => {
    const maxHeight = Math.max(DOCK_MIN_HEIGHT, window.innerHeight - 120)
    dockHeight.value = Math.min(
      Math.max(DOCK_MIN_HEIGHT, startHeight - (moveEvent.clientY - startY)),
      maxHeight,
    )
  }
  const stop = () => {
    window.removeEventListener('pointermove', move)
    window.removeEventListener('pointerup', stop)
    window.removeEventListener('pointercancel', stop)
    stopDockResize = null
  }
  stopDockResize = stop
  window.addEventListener('pointermove', move)
  window.addEventListener('pointerup', stop)
  window.addEventListener('pointercancel', stop)
}

function onDocumentPointerDown(event: PointerEvent): void {
  if (pinnedLine.value === null) return
  const target = event.target
  if (target instanceof Node && dockPanel.value?.contains(target)) return
  if (target instanceof Element && target.closest('[data-finding-line]')) return
  closePinned()
}

/** The dock stays put while the code scrolls; an unpinned hover simply closes. */
function onViewportChange(): void {
  if (pinnedLine.value !== null) return
  if (hoverFindings.value) hideHover()
}

watch(hoverFindings, async (value) => {
  if (!value) {
    hoverPanelHeight.value = 0
    return
  }
  await nextTick()
  hoverPanelHeight.value = hoverPanel.value?.offsetHeight ?? 0
})

onMounted(() => {
  window.addEventListener('scroll', onViewportChange, true)
  window.addEventListener('resize', onViewportChange)
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('pointerdown', onDocumentPointerDown)
})

onBeforeUnmount(() => {
  hideHover()
  closePinned()
  if (copiedTimer) clearTimeout(copiedTimer)
  window.removeEventListener('scroll', onViewportChange, true)
  window.removeEventListener('resize', onViewportChange)
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('pointerdown', onDocumentPointerDown)
})
</script>

<template>
  <div class="flex min-w-0 flex-col" :class="plain ? 'gap-0' : 'gap-3'">
    <p v-if="file.truncated" class="text-xs text-muted-foreground" :class="plain && 'px-3 pt-2'">
      {{ t('codeRepositories.fileSourceTruncated') }}
    </p>

    <CodeBlock size="sm" :class="plain && 'rounded-none border-0'" data-testid="code-file-code">
      <CodeBlockContent :line-numbers="true" wrap>
        <template v-for="(line, index) in snippetLines" :key="index">
          <CodeBlockLine
            v-if="markAt(index + 1)"
            :id="`file-source-line-${index + 1}`"
            class="scroll-mt-8 cursor-pointer border-s-2"
            :class="[markClass(index + 1), pinnedLine === index + 1 && 'ring-1 ring-primary/50 ring-inset']"
            :data-testid="`file-source-line-${index + 1}`"
            data-finding-line
            @pointerenter="enterFindingLine(index + 1, $event)"
            @pointermove="moveFindingLine"
            @pointerleave="scheduleHoverClose"
            @click="clickFindingLine(index + 1, $event)"
          >
            <CodeBlockToken
              v-for="(token, tokenIndex) in line"
              :key="tokenIndex"
              :token="token"
            />
          </CodeBlockLine>

          <CodeBlockLine
            v-else
            :id="`file-source-line-${index + 1}`"
            class="scroll-mt-8 border-s-2 border-transparent"
            :data-testid="`file-source-line-${index + 1}`"
          >
            <CodeBlockToken
              v-for="(token, tokenIndex) in line"
              :key="tokenIndex"
              :token="token"
            />
          </CodeBlockLine>
        </template>
      </CodeBlockContent>
    </CodeBlock>

    <Teleport to="body">
      <div
        v-if="hoverFindings"
        ref="hoverPanel"
        role="tooltip"
        class="fixed z-50 flex max-h-[min(24rem,70vh)] flex-col gap-3 overflow-y-auto rounded-md border bg-popover px-3 py-3 text-popover-foreground shadow-md"
        :style="hoverPanelStyle"
        data-testid="file-source-hover"
        @pointerenter="keepHoverOpen"
        @pointerleave="scheduleHoverClose"
      >
        <div
          v-for="finding in hoverFindings ?? []"
          :key="finding.id"
          class="flex flex-col gap-1.5"
          :data-testid="`file-source-finding-${finding.id}`"
        >
          <div class="flex items-center gap-2">
            <SeverityBadge :severity="finding.severity" />
            <code class="min-w-0 flex-1 break-all font-mono text-[11px] text-foreground">
              {{ finding.ruleId }}
            </code>
            <Button
              type="button"
              variant="ghost"
              size="icon-xs"
              class="shrink-0"
              :aria-label="copiedId === finding.id ? t('common.copied') : t('common.copy')"
              :data-testid="`file-source-copy-${finding.id}`"
              :data-copied="copiedId === finding.id || undefined"
              @click.stop="copyFinding(finding)"
            >
              <CheckIcon v-if="copiedId === finding.id" />
              <CopyIcon v-else />
            </Button>
          </div>
          <p
            class="whitespace-pre-wrap break-words text-sm leading-relaxed text-foreground"
            :data-testid="`file-source-finding-message-${finding.id}`"
          >
            {{ finding.message }}
          </p>
          <span class="font-mono text-[11px] text-muted-foreground">
            {{ lineRange(finding.startLine, finding.endLine) }}
          </span>
        </div>
      </div>
    </Teleport>

    <Teleport to="body">
      <div
        v-if="pinnedLine !== null && pinnedFindings"
        ref="dockPanel"
        role="dialog"
        class="fixed inset-x-3 bottom-3 z-50 mx-auto flex max-w-3xl flex-col overflow-hidden rounded-md border bg-popover text-popover-foreground shadow-lg"
        :style="{ height: `${dockHeight}px` }"
        data-testid="file-source-dock"
      >
        <div
          class="flex shrink-0 cursor-ns-resize items-center gap-2 border-b bg-muted/30 px-3 py-1.5"
          :title="t('common.resize')"
          data-testid="file-source-dock-resize"
          @pointerdown="startDockResize"
        >
          <GripHorizontal class="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
          <span class="text-[11px] font-medium tracking-wide text-muted-foreground uppercase">
            {{ t('codeRepositories.fileFindings') }}
          </span>
          <span class="font-mono text-[11px] text-muted-foreground">{{ pinnedLineLabel }}</span>
          <Button
            type="button"
            variant="ghost"
            size="icon-xs"
            class="ms-auto"
            :aria-label="t('common.close')"
            data-testid="file-source-dock-close"
            @click="closePinned"
          >
            <X />
          </Button>
        </div>
        <div class="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto px-3 py-3">
          <div
            v-for="finding in pinnedFindings ?? []"
            :key="finding.id"
            class="flex flex-col gap-1.5"
            :data-testid="`file-source-finding-${finding.id}`"
          >
            <div class="flex items-center gap-2">
              <SeverityBadge :severity="finding.severity" />
              <code class="min-w-0 flex-1 break-all font-mono text-[11px] text-foreground">
                {{ finding.ruleId }}
              </code>
              <Button
                type="button"
                variant="ghost"
                size="icon-xs"
                class="shrink-0"
                :aria-label="copiedId === finding.id ? t('common.copied') : t('common.copy')"
                :data-testid="`file-source-copy-${finding.id}`"
                :data-copied="copiedId === finding.id || undefined"
                @click.stop="copyFinding(finding)"
              >
                <CheckIcon v-if="copiedId === finding.id" />
                <CopyIcon v-else />
              </Button>
            </div>
            <p
              class="whitespace-pre-wrap break-words text-sm leading-relaxed text-foreground"
              :data-testid="`file-source-finding-message-${finding.id}`"
            >
              {{ finding.message }}
            </p>
            <span class="font-mono text-[11px] text-muted-foreground">
              {{ lineRange(finding.startLine, finding.endLine) }}
            </span>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>
