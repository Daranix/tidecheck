<script setup lang="ts">
import {
  AlertCircle,
  ArrowLeft,
  ChevronRight,
  Code2,
  FileCode2,
  History,
  Languages,
  Pencil,
  ShieldAlert,
  Trash2,
} from '@lucide/vue'
import { computed, onBeforeUnmount, onMounted, shallowRef, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import type {
  CodeAnalysisFileContent,
  CodeAnalysisJobView,
  CodeAnalysisSummary,
  CodeRepositoryView,
  Severity,
} from '@/api/types'
import CodeFileSource from '@/components/codeRepositories/CodeFileSource.vue'
import CodeFileTree from '@/components/codeRepositories/CodeFileTree.vue'
import CodeRepositoryFormSheet from '@/components/codeRepositories/CodeRepositoryFormSheet.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button, buttonVariants } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { Spinner } from '@/components/ui/spinner'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { useTidecheckI18n } from '@/i18n'
import {
  findingTotal,
  formatCount,
  formatDuration,
  isTruncated,
  languageSegments,
  severityBadgeClass,
  severityBreakdown,
} from '@/lib/analysisInsights'
import { buildFileTree } from '@/lib/fileTree'
import type { FileTreeFile } from '@/lib/fileTree'
import { cn } from '@/lib/utils'
import { useCodeRepositoriesStore } from '@/stores/codeRepositories'

const HISTORY_PAGE_SIZE = 100
const POLL_INTERVAL = 3000

const route = useRoute()
const router = useRouter()
const codeRepositories = useCodeRepositoriesStore()
const { t } = useTidecheckI18n()

const codeRepositoryId = computed(() => Number(route.params.id))
const repository = computed<CodeRepositoryView | null>(
  () => codeRepositories.items.find((item) => item.id === codeRepositoryId.value) ?? null,
)
const analysisStarting = shallowRef(false)
const formOpen = shallowRef(false)
const deleteDialogOpen = shallowRef(false)
const deleting = shallowRef(false)
const clearOldScansOpen = shallowRef(false)
const clearingOldScans = shallowRef(false)

const summary = shallowRef<CodeAnalysisSummary | null>(null)
const summaryLoading = shallowRef(false)
const summaryError = shallowRef<string | null>(null)
const history = shallowRef<CodeAnalysisJobView[]>([])
const historyTotal = shallowRef(0)
const historyLoading = shallowRef(false)
let pollTimer: ReturnType<typeof setTimeout> | null = null

const inventory = computed(() => summary.value?.inventory ?? null)
const latestJob = computed(() => summary.value?.latestJob ?? null)
const completedJob = computed(() => summary.value?.job ?? null)
const analysisPending = computed(
  () => latestJob.value?.status === 'QUEUED' || latestJob.value?.status === 'RUNNING',
)
const oldScanCount = computed(() => {
  const keepId = completedJob.value?.id ?? null
  return history.value.filter(
    (job) => (job.status === 'COMPLETED' || job.status === 'FAILED') && job.id !== keepId,
  ).length
})

const fileFilter = shallowRef('')
const summaryBlockOpen = shallowRef(true)
const languagesBlockOpen = shallowRef(true)
const selectedFilePath = shallowRef<string | null>(null)
const selectedFile = shallowRef<CodeAnalysisFileContent | null>(null)
const selectedFileLoading = shallowRef(false)
const selectedFileError = shallowRef<string | null>(null)
let fileRequest = 0
const filteredFiles = computed(() => {
  const needle = fileFilter.value.trim().toLowerCase()
  const files = inventory.value?.files ?? []
  if (!needle) return files
  return files.filter(
    (file) =>
      file.path.toLowerCase().includes(needle) || file.language.toLowerCase().includes(needle),
  )
})
const fileTree = computed(() => buildFileTree(filteredFiles.value))
const fileFilterActive = computed(() => fileFilter.value.trim().length > 0)
const languageBar = computed(() =>
  languageSegments(inventory.value?.languages ?? [], inventory.value?.lineCount ?? 0),
)
const selectedSeverityCounts = computed(() => {
  const counts: Partial<Record<Severity, number>> = {}
  for (const finding of selectedFile.value?.findings ?? []) {
    counts[finding.severity] = (counts[finding.severity] ?? 0) + 1
  }
  return counts
})

const MIN_TREE_WIDTH = 200
const MIN_PREVIEW_WIDTH = 320
const RESIZE_STEP = 16

const filesSplit = shallowRef<HTMLElement | null>(null)
const treeWidth = shallowRef(280)
const resizing = shallowRef(false)
let stopResize: (() => void) | null = null

function clampTreeWidth(value: number): number {
  const total = filesSplit.value?.clientWidth ?? 0
  if (total <= 0) return Math.max(MIN_TREE_WIDTH, value)
  const max = Math.max(MIN_TREE_WIDTH, total - MIN_PREVIEW_WIDTH - RESIZE_STEP)
  return Math.min(Math.max(MIN_TREE_WIDTH, value), max)
}

function startResize(event: PointerEvent): void {
  if (event.button !== 0) return
  event.preventDefault()
  stopResize?.()
  resizing.value = true
  const startX = event.clientX
  const startWidth = treeWidth.value
  const move = (moveEvent: PointerEvent) => {
    treeWidth.value = clampTreeWidth(startWidth + moveEvent.clientX - startX)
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

function resizeWithKeyboard(event: KeyboardEvent): void {
  if (event.key === 'ArrowLeft') {
    treeWidth.value = clampTreeWidth(treeWidth.value - RESIZE_STEP)
  } else if (event.key === 'ArrowRight') {
    treeWidth.value = clampTreeWidth(treeWidth.value + RESIZE_STEP)
  } else if (event.key === 'Home') {
    treeWidth.value = MIN_TREE_WIDTH
  } else if (event.key === 'End') {
    treeWidth.value = clampTreeWidth(Number.MAX_SAFE_INTEGER)
  } else {
    return
  }
  event.preventDefault()
}

function resetSelectedFile(): void {
  fileRequest += 1
  selectedFilePath.value = null
  selectedFile.value = null
  selectedFileError.value = null
  selectedFileLoading.value = false
}

async function openFileSource(file: FileTreeFile): Promise<void> {
  const job = completedJob.value
  if (!job || selectedFilePath.value === file.path) return
  const request = ++fileRequest
  selectedFilePath.value = file.path
  selectedFileLoading.value = true
  selectedFileError.value = null
  selectedFile.value = null
  try {
    const content = await codeRepositories.loadCodeAnalysisFile(
      codeRepositoryId.value,
      job.id,
      file.path,
    )
    if (request === fileRequest) selectedFile.value = content
  } catch {
    if (request === fileRequest) {
      selectedFileError.value = t('codeRepositories.fileSourceUnavailable')
    }
  } finally {
    if (request === fileRequest) selectedFileLoading.value = false
  }
}

function stopPolling(): void {
  if (pollTimer) clearTimeout(pollTimer)
  pollTimer = null
}

function schedulePolling(): void {
  stopPolling()
  if (!analysisPending.value) return
  pollTimer = setTimeout(async () => {
    await Promise.all([loadSummary(), loadHistory()])
    if (!analysisPending.value) {
      await codeRepositories.load()
      return
    }
    schedulePolling()
  }, POLL_INTERVAL)
}

async function loadSummary(): Promise<void> {
  if (!Number.isSafeInteger(codeRepositoryId.value) || codeRepositoryId.value <= 0) return
  summaryLoading.value = true
  summaryError.value = null
  try {
    summary.value = await codeRepositories.loadCodeAnalysisSummary(codeRepositoryId.value)
  } catch (cause) {
    summaryError.value = cause instanceof Error ? cause.message : String(cause)
  } finally {
    summaryLoading.value = false
  }
}

async function loadHistory(): Promise<void> {
  if (!Number.isSafeInteger(codeRepositoryId.value) || codeRepositoryId.value <= 0) return
  historyLoading.value = true
  try {
    const page = await codeRepositories.loadCodeAnalysisHistory(
      codeRepositoryId.value,
      1,
      HISTORY_PAGE_SIZE,
    )
    history.value = page.items
    historyTotal.value = page.totalItems
  } catch (cause) {
    summaryError.value = summaryError.value ?? (cause instanceof Error ? cause.message : String(cause))
  } finally {
    historyLoading.value = false
    schedulePolling()
  }
}

async function refreshInsights(): Promise<void> {
  await Promise.all([loadSummary(), loadHistory()])
  schedulePolling()
}

async function startCodeAnalysis(): Promise<void> {
  if (!repository.value || analysisStarting.value) return
  analysisStarting.value = true
  try {
    await codeRepositories.runCodeAnalysis(repository.value.id)
    toast.success(t('codeRepositories.codeAnalysisStarted'))
    await refreshInsights()
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('codeRepositories.analyzeCode'))
  } finally {
    analysisStarting.value = false
  }
}

function openEdit(): void {
  formOpen.value = true
}

async function confirmDelete(): Promise<void> {
  if (!repository.value) return
  deleting.value = true
  try {
    await codeRepositories.remove(repository.value.id)
    deleteDialogOpen.value = false
    toast.success(t('codeRepositories.removed'))
    await router.push({ name: 'code-repositories' })
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('codeRepositories.deleteTitle'))
  } finally {
    deleting.value = false
  }
}

async function clearOldScans(): Promise<void> {
  clearingOldScans.value = true
  try {
    const deleted = await codeRepositories.clearOldCodeAnalyses(codeRepositoryId.value)
    clearOldScansOpen.value = false
    toast.success(t('codeRepositories.clearOldScansDone', { count: deleted }))
    await refreshInsights()
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('codeRepositories.clearOldScans'))
  } finally {
    clearingOldScans.value = false
  }
}

onMounted(async () => {
  if (!repository.value) {
    void codeRepositories.load()
  }
  await refreshInsights()
})

watch(codeRepositoryId, async () => {
  summary.value = null
  history.value = []
  fileFilter.value = ''
  resetSelectedFile()
  await refreshInsights()
})

watch(
  () => completedJob.value?.id,
  (id, previous) => {
    if (previous !== undefined && id !== previous) resetSelectedFile()
  },
)

onBeforeUnmount(() => {
  stopPolling()
  stopResize?.()
})
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <div class="flex flex-wrap items-center justify-between gap-4">
      <div class="flex flex-col gap-2">
        <RouterLink
          to="/code-repositories"
          class="inline-flex w-fit items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft class="size-3.5" aria-hidden="true" />
          {{ t('nav.codeRepositories') }}
        </RouterLink>
        <div class="flex flex-wrap items-center gap-2.5">
          <Code2 class="size-5 text-muted-foreground" aria-hidden="true" />
          <h1
            data-testid="code-repository-title"
            class="text-xl font-semibold tracking-tight text-foreground"
          >
            {{ repository?.name ?? `#${codeRepositoryId}` }}
          </h1>
          <Badge v-if="repository" variant="outline" class="font-mono">
            {{ repository.branch }}
          </Badge>
        </div>
        <p
          data-testid="code-repository-git-url"
          class="max-w-3xl truncate font-mono text-xs text-muted-foreground"
          :title="repository?.gitUrl"
        >
          {{ repository?.gitUrl ?? t('codeRepositories.detailDescription') }}
        </p>
      </div>

      <div v-if="repository" class="flex flex-wrap items-center gap-2">
        <Button
          type="button"
          data-testid="analyze-code"
          :disabled="analysisStarting || analysisPending"
          :aria-label="t('codeRepositories.analyzeCode')"
          @click="startCodeAnalysis"
        >
          <Spinner v-if="analysisStarting" data-icon="inline-start" />
          <Code2 v-else data-icon="inline-start" aria-hidden="true" />
          {{
            analysisStarting ? t('codeRepositories.analyzingCode') : t('codeRepositories.analyzeCode')
          }}
        </Button>
        <Button type="button" variant="outline" @click="openEdit">
          <Pencil data-icon="inline-start" aria-hidden="true" />
          {{ t('codeRepositories.edit') }}
        </Button>
        <Button
          type="button"
          variant="ghost"
          class="text-destructive hover:text-destructive"
          @click="deleteDialogOpen = true"
        >
          <Trash2 data-icon="inline-start" aria-hidden="true" />
          {{ t('common.remove') }}
        </Button>
      </div>
    </div>

    <Alert v-if="summaryError" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('codeRepositories.detailTitle') }}</AlertTitle>
      <AlertDescription>{{ summaryError }}</AlertDescription>
    </Alert>

    <div class="grid gap-4 xl:grid-cols-3">
      <Collapsible v-model:open="summaryBlockOpen" as-child>
        <Card class="xl:col-span-2" data-testid="code-summary">
          <CardHeader class="flex flex-row items-center justify-between gap-3">
            <CardTitle class="flex min-w-0 items-center gap-2 text-base">
              <CollapsibleTrigger as-child>
                <button
                  type="button"
                  class="flex min-w-0 items-center gap-2 text-start"
                  data-testid="summary-block-toggle"
                >
                  <ChevronRight
                    class="size-4 shrink-0 text-muted-foreground transition-transform"
                    :class="summaryBlockOpen && 'rotate-90'"
                    aria-hidden="true"
                  />
                  <span class="truncate">{{ t('codeRepositories.latestAnalysisTitle') }}</span>
                </button>
              </CollapsibleTrigger>
            </CardTitle>
            <JobStatusBadge v-if="latestJob" :status="latestJob.status" />
          </CardHeader>
          <CollapsibleContent>
            <CardContent class="flex flex-col gap-5">
          <div v-if="summaryLoading && !summary" class="flex flex-col gap-2">
            <Skeleton class="h-9 w-full" />
            <Skeleton class="h-9 w-2/3" />
          </div>

          <p v-else-if="!latestJob" class="text-sm text-muted-foreground">
            {{ t('codeRepositories.analysesEmpty') }}
          </p>

          <template v-else>
            <p v-if="analysisPending" class="flex items-center gap-2 text-sm text-muted-foreground">
              <Spinner class="size-4" />
              {{ t('codeRepositories.analysisRunning') }}
            </p>

            <div class="grid grid-cols-2 gap-4 sm:grid-cols-4">
              <div class="flex flex-col gap-1">
                <span class="text-xs text-muted-foreground">{{ t('codeRepositories.filesCount') }}</span>
                <span class="text-2xl font-semibold tabular-nums text-foreground">
                  {{ inventory ? formatCount(inventory.fileCount) : t('common.noValue') }}
                </span>
              </div>
              <div class="flex flex-col gap-1">
                <span class="text-xs text-muted-foreground">{{ t('codeRepositories.linesCount') }}</span>
                <span class="text-2xl font-semibold tabular-nums text-foreground">
                  {{ inventory ? formatCount(inventory.lineCount) : t('common.noValue') }}
                </span>
              </div>
              <div class="flex flex-col gap-1">
                <span class="text-xs text-muted-foreground">{{ t('codeRepositories.fileFindings') }}</span>
                <span class="text-2xl font-semibold tabular-nums text-foreground">
                  {{ completedJob ? findingTotal(completedJob.findingCounts) : t('common.noValue') }}
                </span>
              </div>
              <div class="flex flex-col gap-1">
                <span class="text-xs text-muted-foreground">{{ t('codeRepositories.languagesTitle') }}</span>
                <span class="text-2xl font-semibold tabular-nums text-foreground">
                  {{ inventory ? inventory.languages.length : t('common.noValue') }}
                </span>
              </div>
            </div>

            <div v-if="completedJob" class="flex flex-wrap items-center gap-2">
              <Badge
                v-for="slice in severityBreakdown(completedJob.findingCounts)"
                :key="slice.severity"
                variant="outline"
                :class="cn('font-medium', severityBadgeClass(slice.severity))"
              >
                {{ t(`severity.${slice.severity}`) }}
                <span class="tabular-nums">{{ slice.count }}</span>
              </Badge>
              <span
                v-if="severityBreakdown(completedJob.findingCounts).length === 0"
                class="text-xs text-muted-foreground"
              >
                {{ t('codeRepositories.codeAnalysisFindingsEmpty') }}
              </span>
            </div>

            <dl class="flex flex-wrap gap-x-6 gap-y-2 text-xs text-muted-foreground">
              <div class="flex items-center gap-1.5">
                <dt>{{ t('codeRepositories.codeAnalysisCommit') }}</dt>
                <dd class="font-mono text-foreground">
                  {{ completedJob?.commit?.slice(0, 12) ?? t('common.noValue') }}
                </dd>
              </div>
              <div class="flex items-center gap-1.5">
                <dt>{{ t('codeRepositories.branch') }}</dt>
                <dd class="font-mono text-foreground">
                  {{ completedJob?.branch ?? t('common.noValue') }}
                </dd>
              </div>
              <div class="flex items-center gap-1.5">
                <dt>{{ t('codeRepositories.created') }}</dt>
                <dd class="text-foreground">
                  <TimestampCell v-if="completedJob?.finishedAt" :value="completedJob.finishedAt" mode="relative" />
                  <span v-else>{{ t('common.noValue') }}</span>
                </dd>
              </div>
              <div
                v-if="completedJob && formatDuration(completedJob.startedAt, completedJob.finishedAt)"
                class="flex items-center gap-1.5"
              >
                <dt>{{ t('codeRepositories.analysisDuration') }}</dt>
                <dd class="text-foreground">
                  {{ formatDuration(completedJob.startedAt, completedJob.finishedAt) }}
                </dd>
              </div>
            </dl>

            <p v-if="isTruncated(inventory)" class="text-xs text-muted-foreground">
              {{ t('codeRepositories.inventoryTruncated', { count: formatCount(inventory?.fileCount ?? 0) }) }}
            </p>
          </template>
            </CardContent>
          </CollapsibleContent>
        </Card>
      </Collapsible>

      <Collapsible v-model:open="languagesBlockOpen" as-child>
        <Card data-testid="code-languages">
          <CardHeader>
            <CardTitle class="flex items-center gap-2 text-base">
              <CollapsibleTrigger as-child>
                <button
                  type="button"
                  class="flex items-center gap-2 text-start"
                  data-testid="languages-block-toggle"
                >
                  <ChevronRight
                    class="size-4 shrink-0 text-muted-foreground transition-transform"
                    :class="languagesBlockOpen && 'rotate-90'"
                    aria-hidden="true"
                  />
                  <Languages class="size-4 text-muted-foreground" aria-hidden="true" />
                  {{ t('codeRepositories.languagesTitle') }}
                </button>
              </CollapsibleTrigger>
            </CardTitle>
          </CardHeader>
          <CollapsibleContent>
            <CardContent class="flex flex-col gap-3">
          <p v-if="languageBar.length === 0" class="text-sm text-muted-foreground">
            {{ t('codeRepositories.filesEmpty') }}
          </p>
          <template v-else>
            <div
              class="flex h-2.5 w-full overflow-hidden rounded-full bg-muted"
              role="img"
              :aria-label="t('codeRepositories.languagesTitle')"
              data-testid="language-bar"
            >
              <div
                v-for="segment in languageBar"
                :key="segment.language"
                class="h-full"
                :style="{ flexGrow: segment.lines, flexBasis: 0, backgroundColor: segment.color }"
                :title="`${segment.language}: ${segment.share}%`"
              />
            </div>
            <ul class="flex flex-col gap-1.5">
              <li
                v-for="segment in languageBar"
                :key="segment.language"
                class="flex items-center justify-between gap-2 text-xs"
                :data-testid="`language-legend-${segment.language}`"
              >
                <span class="flex min-w-0 items-center gap-2">
                  <span
                    class="size-2.5 shrink-0 rounded-full"
                    :style="{ backgroundColor: segment.color }"
                    aria-hidden="true"
                  />
                  <span class="truncate font-medium text-foreground">{{ segment.language }}</span>
                </span>
                <span class="shrink-0 tabular-nums text-muted-foreground">
                  {{ formatCount(segment.files) }} · {{ formatCount(segment.lines) }} ·
                  {{ segment.share }}%
                </span>
              </li>
            </ul>
          </template>
            </CardContent>
          </CollapsibleContent>
        </Card>
      </Collapsible>
    </div>

    <Card data-testid="code-inventory">
      <Tabs default-value="files" class="gap-5">
        <CardHeader class="flex flex-col gap-3">
          <TabsList class="h-10">
            <TabsTrigger value="files" data-testid="detail-tab-files">
              <FileCode2 class="size-4" aria-hidden="true" />
              {{ t('codeRepositories.filesTitle') }}
              <span class="tabular-nums text-muted-foreground">
                {{ inventory ? formatCount(inventory.fileCount) : 0 }}
              </span>
            </TabsTrigger>
            <TabsTrigger value="analyses" data-testid="detail-tab-analyses">
              <History class="size-4" aria-hidden="true" />
              {{ t('codeRepositories.analysesTitle') }}
              <span class="tabular-nums text-muted-foreground">{{ history.length }}</span>
            </TabsTrigger>
          </TabsList>
        </CardHeader>
        <CardContent class="flex flex-col gap-3">
          <TabsContent value="files" data-testid="code-files">
            <div class="overflow-hidden rounded-md border bg-card" data-testid="files-editor">
              <div
                ref="filesSplit"
                class="flex flex-col lg:h-[calc(100dvh-16rem)] lg:min-h-[22rem] lg:flex-row lg:items-stretch"
                :style="{ '--files-tree-width': `${treeWidth}px` }"
              >
                <div
                    class="flex min-w-0 flex-col border-b lg:w-[var(--files-tree-width)] lg:shrink-0 lg:border-b-0 lg:border-e"
                    data-testid="files-block"
                  >
                    <div class="flex items-center justify-between gap-2 border-b bg-muted/30 px-2 py-1.5">
                      <div class="flex min-w-0 items-center gap-1.5 text-[11px] font-medium tracking-wide text-muted-foreground uppercase">
                        <FileCode2 class="size-3.5 shrink-0" aria-hidden="true" />
                        {{ t('codeRepositories.filesTitle') }}
                        <span class="tabular-nums">
                          {{ inventory ? formatCount(inventory.fileCount) : 0 }}
                        </span>
                      </div>
                    </div>
                    <div class="flex min-h-0 flex-1 flex-col">
                      <div class="border-b p-1.5">
                        <Input
                          v-model="fileFilter"
                          class="h-7 rounded-sm border-transparent bg-muted/40 px-2 text-xs focus-visible:border-input"
                          :placeholder="t('codeRepositories.filterFiles')"
                          :aria-label="t('codeRepositories.filterFiles')"
                          data-testid="code-files-filter"
                        />
                      </div>
                      <div class="min-h-0 flex-1 overflow-y-auto p-1 max-h-[calc(100dvh-20rem)] lg:max-h-none">
                        <p v-if="fileTree.length === 0" class="px-2 py-1 text-xs text-muted-foreground">
                          {{ t('codeRepositories.filesEmpty') }}
                        </p>
                        <CodeFileTree
                          v-else
                          :nodes="fileTree"
                          :force-expand="fileFilterActive"
                          :active-path="selectedFilePath"
                          @open="openFileSource"
                        />
                      </div>
                      <p
                        v-if="fileTree.length > 0"
                        class="border-t px-2 py-1 text-[11px] text-muted-foreground"
                      >
                        {{ t('codeRepositories.showingFiles', { shown: filteredFiles.length, total: inventory?.files.length ?? 0 }) }}
                      </p>
                    </div>
                  </div>

                <div
                  role="separator"
                  aria-orientation="vertical"
                  :aria-valuenow="treeWidth"
                  :aria-valuemin="MIN_TREE_WIDTH"
                  tabindex="0"
                  class="group hidden w-2 shrink-0 cursor-col-resize touch-none items-stretch justify-center lg:flex"
                  data-testid="files-resizer"
                  @pointerdown="startResize"
                  @keydown="resizeWithKeyboard"
                >
                  <span
                    class="w-px transition-colors"
                    :class="resizing ? 'bg-primary' : 'bg-border group-hover:bg-primary/60'"
                    aria-hidden="true"
                  />
                </div>

                <div class="flex min-h-0 min-w-0 flex-1 flex-col" data-testid="code-file-preview">
                    <div class="flex items-center gap-2 border-b bg-muted/30 px-2 py-1.5">
                      <FileCode2 class="size-3.5 shrink-0 text-muted-foreground" aria-hidden="true" />
                      <span class="min-w-0 truncate font-mono text-xs text-foreground">
                        {{ selectedFilePath ?? t('codeRepositories.filePreviewTitle') }}
                      </span>
                      <span class="ms-auto flex shrink-0 items-center gap-1.5">
                        <Badge v-if="selectedFile" variant="outline" class="font-mono text-[10px]">
                          {{ selectedFile.language }}
                        </Badge>
                        <Badge
                          v-for="slice in severityBreakdown(selectedSeverityCounts)"
                          :key="slice.severity"
                          variant="outline"
                          :class="cn('font-medium', severityBadgeClass(slice.severity))"
                        >
                          {{ slice.count }}
                        </Badge>
                      </span>
                    </div>
                    <div class="flex min-h-0 flex-1 flex-col">
                      <div class="min-h-0 flex-1 overflow-auto">
                        <div v-if="selectedFileLoading" class="flex items-center justify-center py-12">
                          <Spinner data-testid="code-file-preview-loading" />
                        </div>
                        <p
                          v-else-if="selectedFileError"
                          class="m-3 text-sm text-muted-foreground"
                          data-testid="code-file-preview-error"
                        >
                          {{ selectedFileError }}
                        </p>
                        <CodeFileSource v-else-if="selectedFile" :file="selectedFile" plain />
                        <div
                          v-else
                          class="flex h-full flex-col items-center justify-center gap-2 px-6 py-14 text-center"
                        >
                          <FileCode2 class="size-6 text-muted-foreground" aria-hidden="true" />
                          <p class="text-sm text-muted-foreground" data-testid="code-file-preview-empty">
                            {{ t('codeRepositories.filePreviewEmpty') }}
                          </p>
                        </div>
                      </div>
                      <div
                        v-if="selectedFile"
                        class="flex items-center gap-3 border-t bg-muted/30 px-3 py-1 text-[11px] text-muted-foreground"
                      >
                        <span class="font-mono">{{ selectedFile.language }}</span>
                        <span class="tabular-nums">
                          {{ t('codeRepositories.fileSourceLines', { count: formatCount(selectedFile.lineCount) }) }}
                        </span>
                        <span class="ms-auto">
                          {{ t('codeRepositories.filePreviewViewOnly') }}
                        </span>
                      </div>
                    </div>
                  </div>
              </div>
            </div>
          </TabsContent>

          <TabsContent value="analyses" data-testid="code-analyses" class="flex flex-col gap-3">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <p class="text-xs text-muted-foreground">
                {{ t('codeRepositories.analysesDescription') }}
              </p>
              <div class="flex flex-wrap items-center justify-end gap-2">
                <span v-if="historyTotal > history.length" class="text-xs text-muted-foreground">
                  {{ history.length }} / {{ historyTotal }}
                </span>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  class="text-destructive hover:text-destructive"
                  :disabled="oldScanCount === 0"
                  :title="t('codeRepositories.clearOldScansHint')"
                  data-testid="clear-old-scans"
                  @click="clearOldScansOpen = true"
                >
                  <Trash2 data-icon="inline-start" aria-hidden="true" />
                  {{ t('codeRepositories.clearOldScans') }}
                </Button>
              </div>
            </div>
            <div v-if="historyLoading && history.length === 0" class="flex flex-col gap-2">
              <Skeleton class="h-9 w-full" />
              <Skeleton class="h-9 w-2/3" />
            </div>
            <p v-else-if="history.length === 0" class="text-sm text-muted-foreground">
              {{ t('codeRepositories.analysesEmpty') }}
            </p>
            <Table v-else>
              <TableHeader>
                <TableRow>
                  <TableHead>{{ t('codeRepositories.analysisStatus') }}</TableHead>
                  <TableHead>{{ t('codeRepositories.branch') }}</TableHead>
                  <TableHead>{{ t('codeRepositories.codeAnalysisCommit') }}</TableHead>
                  <TableHead>{{ t('codeRepositories.created') }}</TableHead>
                  <TableHead class="text-right">{{ t('codeRepositories.fileFindings') }}</TableHead>
                  <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="job in history" :key="job.id" data-testid="analysis-row">
                  <TableCell><JobStatusBadge :status="job.status" /></TableCell>
                  <TableCell class="font-mono text-xs">{{ job.branch }}</TableCell>
                  <TableCell class="font-mono text-xs text-muted-foreground">
                    {{ job.commit?.slice(0, 12) ?? t('common.noValue') }}
                  </TableCell>
                  <TableCell class="text-xs">
                    <TimestampCell
                      :value="job.startedAt ?? job.finishedAt ?? repository?.createdAt ?? ''"
                      mode="relative"
                    />
                  </TableCell>
                  <TableCell class="text-right text-xs tabular-nums">
                    {{ findingTotal(job.findingCounts) }}
                  </TableCell>
                  <TableCell class="text-right">
                    <RouterLink
                      :to="{
                        name: 'code-findings',
                        params: { id: codeRepositoryId, scanId: job.id },
                      }"
                      :class="buttonVariants({ variant: 'outline', size: 'sm' })"
                      :data-testid="`analysis-findings-${job.id}`"
                      :aria-label="t('codeRepositories.codeAnalysisViewFindings', { id: job.id })"
                    >
                      <ShieldAlert data-icon="inline-start" aria-hidden="true" />
                      {{ t('codeRepositories.viewFindings') }}
                    </RouterLink>
                  </TableCell>
                </TableRow>
              </TableBody>
            </Table>
          </TabsContent>
        </CardContent>
      </Tabs>
    </Card>

    <CodeRepositoryFormSheet v-if="repository" v-model:open="formOpen" :repository="repository" />
    <ConfirmDeleteDialog
      v-model:open="clearOldScansOpen"
      :title="t('codeRepositories.clearOldScans')"
      :description="t('codeRepositories.clearOldScansDescription', { count: oldScanCount })"
      :confirm-label="t('codeRepositories.clearOldScans')"
      :pending="clearingOldScans"
      @confirm="clearOldScans"
    />
    <ConfirmDeleteDialog
      v-model:open="deleteDialogOpen"
      :title="t('codeRepositories.deleteTitle')"
      :description="t('codeRepositories.deleteDescription', { name: repository?.name ?? '' })"
      :pending="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>
