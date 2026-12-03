<script setup lang="ts">
import { AlertCircle, ArrowLeft, FileCode2, ShieldAlert } from '@lucide/vue'
import { computed, onBeforeUnmount, onMounted, shallowRef, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import type {
  CodeAnalysisDetailView,
  CodeAnalysisFileContent,
  Severity,
} from '@/api/types'
import CodeFileSource from '@/components/codeRepositories/CodeFileSource.vue'
import ScanFileTreeNode from '@/components/codeRepositories/ScanFileTreeNode.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { Skeleton } from '@/components/ui/skeleton'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import {
  formatCount,
  severityBadgeClass,
  severityBreakdown,
} from '@/lib/analysisInsights'
import { groupFindingsByFile } from '@/lib/findingGroups'
import { buildScanFileTree } from '@/lib/scanFileTree'
import { cn } from '@/lib/utils'
import { useCodeRepositoriesStore } from '@/stores/codeRepositories'

const POLL_INTERVAL = 3000

const route = useRoute()
const router = useRouter()
const codeRepositories = useCodeRepositoriesStore()
const { t } = useTidecheckI18n()

const codeRepositoryId = computed(() => Number(route.params.id))
const scanId = computed(() => Number(route.params.scanId))
const validParams = computed(
  () =>
    Number.isSafeInteger(codeRepositoryId.value)
    && codeRepositoryId.value > 0
    && Number.isSafeInteger(scanId.value)
    && scanId.value > 0,
)
const filePath = computed(() => {
  const raw = route.params.pathMatch
  const segments = Array.isArray(raw) ? raw : raw ? [raw] : []
  return segments.join('/')
})

const repository = computed(
  () => codeRepositories.items.find((item) => item.id === codeRepositoryId.value) ?? null,
)

const detail = shallowRef<CodeAnalysisDetailView | null>(null)
const detailLoading = shallowRef(false)
const detailError = shallowRef<string | null>(null)
const file = shallowRef<CodeAnalysisFileContent | null>(null)
const fileLoading = shallowRef(false)
const fileError = shallowRef<string | null>(null)
let pollTimer: ReturnType<typeof setTimeout> | null = null
let fileRequest = 0

const job = computed(() => detail.value?.job ?? null)
const findings = computed(() => detail.value?.findings ?? [])
const pending = computed(
  () => job.value?.status === 'QUEUED' || job.value?.status === 'RUNNING',
)
const groups = computed(() => groupFindingsByFile(findings.value))
const tree = computed(() => buildScanFileTree(groups.value))
const fileCount = computed(() => groups.value.length)

/** Only files whose source was stored can be opened, so the tree is exactly the affected files. */
const selected = computed(() => filePath.value)

const severityCounts = computed(() => {
  const counts: Partial<Record<Severity, number>> = {}
  for (const finding of file.value?.findings ?? []) {
    counts[finding.severity] = (counts[finding.severity] ?? 0) + 1
  }
  return counts
})
const pathSegments = computed(() => filePath.value.split('/').filter(Boolean))

function fileRoute(path: string) {
  return {
    name: 'code-file' as const,
    params: {
      id: codeRepositoryId.value,
      scanId: scanId.value,
      pathMatch: path.split('/').filter(Boolean),
    },
  }
}

function selectFile(path: string): void {
  if (path === filePath.value) return
  void router.push(fileRoute(path))
}

function stopPolling(): void {
  if (pollTimer) clearTimeout(pollTimer)
  pollTimer = null
}

function schedulePolling(): void {
  stopPolling()
  if (!pending.value || !validParams.value) return
  pollTimer = setTimeout(async () => {
    await loadScan()
    schedulePolling()
  }, POLL_INTERVAL)
}

async function loadScan(): Promise<void> {
  if (!validParams.value) return
  detailLoading.value = true
  detailError.value = null
  try {
    detail.value = await codeRepositories.loadCodeAnalysisDetail(
      codeRepositoryId.value,
      scanId.value,
    )
  } catch (cause) {
    detail.value = null
    detailError.value = cause instanceof Error ? cause.message : String(cause)
  } finally {
    detailLoading.value = false
  }

  if (!filePath.value && groups.value.length > 0) {
    await router.replace(fileRoute(groups.value[0]!.filePath))
  }
}

async function loadFile(): Promise<void> {
  if (!validParams.value || !filePath.value) {
    file.value = null
    fileError.value = null
    return
  }
  const request = ++fileRequest
  fileLoading.value = true
  fileError.value = null
  file.value = null
  try {
    const content = await codeRepositories.loadCodeAnalysisFile(
      codeRepositoryId.value,
      scanId.value,
      filePath.value,
    )
    if (request === fileRequest) file.value = content
  } catch {
    if (request === fileRequest) fileError.value = t('codeRepositories.fileSourceUnavailable')
  } finally {
    if (request === fileRequest) fileLoading.value = false
  }
}

onMounted(async () => {
  if (!repository.value) {
    void codeRepositories.load()
  }
  await loadScan()
  await loadFile()
  schedulePolling()
})

watch([codeRepositoryId, scanId], async () => {
  const previousPath = filePath.value
  detail.value = null
  detailError.value = null
  file.value = null
  await loadScan()
  if (filePath.value === previousPath) await loadFile()
  schedulePolling()
})

watch(filePath, loadFile)

onBeforeUnmount(() => {
  stopPolling()
})
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8" data-testid="code-file-page">
    <div class="flex flex-col gap-2">
      <RouterLink
        :to="{ name: 'code-findings', params: { id: codeRepositoryId, scanId } }"
        class="inline-flex w-fit items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
        data-testid="code-file-back"
      >
        <ArrowLeft class="size-3.5" aria-hidden="true" />
        {{ t('codeRepositories.findingsPageTitle') }}
      </RouterLink>
      <div class="flex flex-wrap items-center gap-2.5">
        <FileCode2 class="size-5 text-muted-foreground" aria-hidden="true" />
        <h1
          class="flex min-w-0 flex-wrap items-center gap-x-2 text-xl font-semibold tracking-tight text-foreground"
          data-testid="code-file-title"
        >
          <span class="text-muted-foreground" aria-hidden="true">
            {{ pathSegments.slice(0, -1).join('/') }}
            <template v-if="pathSegments.length > 1">/</template>
          </span>
          <span class="break-all">{{ pathSegments.at(-1) ?? t('codeRepositories.fileBrowserEmpty') }}</span>
        </h1>
        <JobStatusBadge v-if="job" :status="job.status" data-testid="code-file-status" />
        <Badge v-if="job?.branch" variant="outline" class="font-mono">{{ job.branch }}</Badge>
      </div>
      <p class="font-mono text-xs text-muted-foreground" data-testid="code-file-path">
        {{ repository?.name ?? '' }} · #{{ scanId }}
        <template v-if="filePath"> · {{ filePath }}</template>
      </p>
    </div>

    <Empty v-if="!validParams" class="border border-dashed border-border py-12">
      <EmptyHeader>
        <EmptyMedia variant="icon">
          <ShieldAlert aria-hidden="true" />
        </EmptyMedia>
        <EmptyTitle>{{ t('notFound.title') }}</EmptyTitle>
        <EmptyDescription>{{ t('notFound.description') }}</EmptyDescription>
      </EmptyHeader>
    </Empty>

    <template v-else>
      <Alert v-if="detailError" variant="destructive" data-testid="code-file-error">
        <AlertCircle aria-hidden="true" />
        <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
        <AlertDescription>{{ detailError }}</AlertDescription>
      </Alert>

      <div
        v-else
        class="grid items-start gap-4 lg:grid-cols-[minmax(230px,280px)_minmax(0,1fr)]"
      >
        <Card class="lg:sticky lg:top-6 lg:max-h-[calc(100dvh-3rem)]" data-testid="scan-file-tree-card">
          <CardHeader class="flex flex-row items-center justify-between gap-2">
            <CardTitle class="text-sm">{{ t('codeRepositories.fileBrowserTitle') }}</CardTitle>
            <span class="text-xs tabular-nums text-muted-foreground">
              {{ formatCount(fileCount) }}
            </span>
          </CardHeader>
          <CardContent
            class="min-h-0 flex-1 overflow-y-auto"
            data-testid="scan-file-tree"
          >
            <div v-if="detailLoading && findings.length === 0" class="flex flex-col gap-2">
              <Skeleton class="h-5 w-full" />
              <Skeleton class="h-5 w-2/3" />
            </div>
            <p v-else-if="groups.length === 0" class="text-xs text-muted-foreground">
              {{ t('codeRepositories.codeAnalysisFindingsEmpty') }}
            </p>
            <ul v-else class="flex flex-col gap-0.5">
              <ScanFileTreeNode
                v-for="node in tree"
                :key="node.path"
                :node="node"
                :depth="0"
                :active-path="selected"
                @select="selectFile"
              />
            </ul>
          </CardContent>
        </Card>

        <Card class="min-w-0" data-testid="code-file-panel">
          <CardHeader class="gap-2">
            <div class="flex flex-wrap items-center gap-2">
              <CardTitle class="min-w-0 font-mono text-sm break-all">
                {{ filePath || t('codeRepositories.fileBrowserEmpty') }}
              </CardTitle>
              <Badge v-if="file" variant="outline" class="font-mono text-[10px]">
                {{ file.language }}
              </Badge>
              <span v-if="file" class="text-xs tabular-nums text-muted-foreground">
                {{ t('codeRepositories.fileSourceLines', { count: formatCount(file.lineCount) }) }}
              </span>
              <Badge
                v-for="slice in severityBreakdown(severityCounts)"
                :key="slice.severity"
                variant="outline"
                :class="cn('font-medium', severityBadgeClass(slice.severity))"
              >
                {{ slice.count }}
              </Badge>
            </div>
          </CardHeader>
          <CardContent class="flex min-h-0 flex-col gap-4">
            <Alert v-if="pending" data-testid="code-file-running">
              <Spinner aria-hidden="true" />
              <AlertTitle>{{ t('codeRepositories.analysisRunning') }}</AlertTitle>
              <AlertDescription>{{ t('codeRepositories.findingsRunning') }}</AlertDescription>
            </Alert>

            <div v-if="fileLoading" class="flex items-center justify-center py-12">
              <Spinner data-testid="code-file-loading" />
            </div>

            <p
              v-else-if="fileError"
              class="py-6 text-sm text-muted-foreground"
              data-testid="code-file-unavailable"
            >
              {{ fileError }}
            </p>

            <template v-else-if="file">
              <CodeFileSource :file="file" />
            </template>
          </CardContent>
        </Card>
      </div>
    </template>
  </div>
</template>
