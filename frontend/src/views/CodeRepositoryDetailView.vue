<script setup lang="ts">
import {
  AlertCircle,
  ArrowLeft,
  ChevronLeft,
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
  CodeAnalysisJobView,
  CodeAnalysisSummary,
  CodeRepositoryView,
} from '@/api/types'
import CodeAnalysisHistorySheet from '@/components/codeRepositories/CodeAnalysisHistorySheet.vue'
import CodeRepositoryFormSheet from '@/components/codeRepositories/CodeRepositoryFormSheet.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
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
import { useTidecheckI18n } from '@/i18n'
import {
  findingTotal,
  formatCount,
  formatDuration,
  isTruncated,
  languageShare,
  severityBadgeClass,
  severityBreakdown,
} from '@/lib/analysisInsights'
import { cn } from '@/lib/utils'
import { useCodeRepositoriesStore } from '@/stores/codeRepositories'

const FILE_PAGE_SIZE = 20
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
const analysisFindingId = computed(() => {
  const value = route.query.analysisFindingId
  return typeof value === 'string' ? value : null
})

const analysisHistoryOpen = shallowRef(Boolean(analysisFindingId.value))
const historyJobId = shallowRef<number | null>(null)
const analysisStarting = shallowRef(false)
const formOpen = shallowRef(false)
const deleteDialogOpen = shallowRef(false)
const deleting = shallowRef(false)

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

const fileFilter = shallowRef('')
const filePage = shallowRef(1)
const filteredFiles = computed(() => {
  const needle = fileFilter.value.trim().toLowerCase()
  const files = inventory.value?.files ?? []
  if (!needle) return files
  return files.filter(
    (file) =>
      file.path.toLowerCase().includes(needle) || file.language.toLowerCase().includes(needle),
  )
})
const fileTotalPages = computed(() =>
  Math.max(1, Math.ceil(filteredFiles.value.length / FILE_PAGE_SIZE)),
)
const pagedFiles = computed(() =>
  filteredFiles.value.slice((filePage.value - 1) * FILE_PAGE_SIZE, filePage.value * FILE_PAGE_SIZE),
)

watch(fileFilter, () => {
  filePage.value = 1
})
watch(fileTotalPages, (pages) => {
  if (filePage.value > pages) filePage.value = pages
})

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

function openFindings(jobId: number): void {
  historyJobId.value = jobId
  analysisHistoryOpen.value = true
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
  filePage.value = 1
  await refreshInsights()
})

watch(analysisFindingId, (findingId, previousId) => {
  if (findingId) analysisHistoryOpen.value = true
  else if (previousId) analysisHistoryOpen.value = false
})

watch(analysisHistoryOpen, (isOpen, wasOpen) => {
  if (!isOpen && wasOpen && analysisFindingId.value) {
    const query = { ...route.query }
    delete query.analysisFindingId
    void router.replace({ query })
  }
  if (!isOpen) historyJobId.value = null
})

onBeforeUnmount(stopPolling)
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
      <Card class="xl:col-span-2" data-testid="code-summary">
        <CardHeader class="flex flex-row items-center justify-between gap-3">
          <CardTitle class="text-base">{{ t('codeRepositories.latestAnalysisTitle') }}</CardTitle>
          <JobStatusBadge v-if="latestJob" :status="latestJob.status" />
        </CardHeader>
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
      </Card>

      <Card data-testid="code-languages">
        <CardHeader>
          <CardTitle class="flex items-center gap-2 text-base">
            <Languages class="size-4 text-muted-foreground" aria-hidden="true" />
            {{ t('codeRepositories.languagesTitle') }}
          </CardTitle>
        </CardHeader>
        <CardContent class="flex flex-col gap-3">
          <p v-if="!inventory || inventory.languages.length === 0" class="text-sm text-muted-foreground">
            {{ t('codeRepositories.filesEmpty') }}
          </p>
          <div
            v-for="language in inventory?.languages ?? []"
            :key="language.language"
            class="flex flex-col gap-1"
          >
            <div class="flex items-center justify-between gap-2 text-xs">
              <span class="font-medium text-foreground">{{ language.language }}</span>
              <span class="tabular-nums text-muted-foreground">
                {{ formatCount(language.files) }} · {{ formatCount(language.lines) }}
              </span>
            </div>
            <div class="h-1.5 overflow-hidden rounded-full bg-muted">
              <div
                class="h-full rounded-full bg-primary"
                :style="{ width: `${languageShare(language.lines, inventory?.lineCount ?? 0)}%` }"
              />
            </div>
          </div>
        </CardContent>
      </Card>
    </div>

    <Card data-testid="code-files">
      <CardHeader class="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div class="flex flex-col gap-1">
          <CardTitle class="flex items-center gap-2 text-base">
            <FileCode2 class="size-4 text-muted-foreground" aria-hidden="true" />
            {{ t('codeRepositories.filesTitle') }}
          </CardTitle>
          <p class="text-xs text-muted-foreground">{{ t('codeRepositories.filesDescription') }}</p>
        </div>
        <Input
          v-model="fileFilter"
          class="w-full sm:max-w-64"
          :placeholder="t('codeRepositories.filterFiles')"
          :aria-label="t('codeRepositories.filterFiles')"
        />
      </CardHeader>
      <CardContent class="flex flex-col gap-3">
        <p v-if="filteredFiles.length === 0" class="text-sm text-muted-foreground">
          {{ t('codeRepositories.filesEmpty') }}
        </p>

        <Table v-else>
          <TableHeader>
            <TableRow>
              <TableHead>{{ t('codeRepositories.filePath') }}</TableHead>
              <TableHead>{{ t('codeRepositories.fileLanguage') }}</TableHead>
              <TableHead class="text-right">{{ t('codeRepositories.fileLines') }}</TableHead>
              <TableHead class="text-right">{{ t('codeRepositories.fileFindings') }}</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            <TableRow v-for="file in pagedFiles" :key="file.path" data-testid="code-file-row">
              <TableCell class="max-w-96 truncate font-mono text-xs" :title="file.path">
                {{ file.path }}
              </TableCell>
              <TableCell>
                <Badge variant="outline" class="font-mono text-xs">{{ file.language }}</Badge>
              </TableCell>
              <TableCell class="text-right text-xs tabular-nums text-muted-foreground">
                {{ formatCount(file.lines) }}
              </TableCell>
              <TableCell class="text-right">
                <div class="flex flex-wrap items-center justify-end gap-1">
                  <Badge
                    v-for="slice in severityBreakdown(file.findingCounts)"
                    :key="slice.severity"
                    variant="outline"
                    :class="cn('text-xs', severityBadgeClass(slice.severity))"
                    :title="t(`severity.${slice.severity}`)"
                  >
                    {{ slice.count }}
                  </Badge>
                  <span
                    v-if="severityBreakdown(file.findingCounts).length === 0"
                    class="text-xs text-muted-foreground"
                  >
                    {{ t('common.noValue') }}
                  </span>
                </div>
              </TableCell>
            </TableRow>
          </TableBody>
        </Table>

        <div
          v-if="filteredFiles.length > 0"
          class="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground"
        >
          <span>
            {{ t('codeRepositories.showingFiles', { shown: filteredFiles.length, total: inventory?.files.length ?? 0 }) }}
          </span>
          <div v-if="fileTotalPages > 1" class="flex items-center gap-1">
            <Button
              type="button"
              variant="outline"
              size="icon"
              :disabled="filePage <= 1"
              :aria-label="t('common.previous')"
              @click="filePage = Math.max(1, filePage - 1)"
            >
              <ChevronLeft aria-hidden="true" />
            </Button>
            <span class="px-2 tabular-nums">{{ filePage }} / {{ fileTotalPages }}</span>
            <Button
              type="button"
              variant="outline"
              size="icon"
              :disabled="filePage >= fileTotalPages"
              :aria-label="t('common.next')"
              @click="filePage = Math.min(fileTotalPages, filePage + 1)"
            >
              <ChevronRight aria-hidden="true" />
            </Button>
          </div>
        </div>
      </CardContent>
    </Card>

    <Card data-testid="code-analyses">
      <CardHeader class="flex flex-row items-center justify-between gap-3">
        <div class="flex flex-col gap-1">
          <CardTitle class="flex items-center gap-2 text-base">
            <History class="size-4 text-muted-foreground" aria-hidden="true" />
            {{ t('codeRepositories.analysesTitle') }}
          </CardTitle>
          <p class="text-xs text-muted-foreground">{{ t('codeRepositories.analysesDescription') }}</p>
        </div>
        <span v-if="historyTotal > history.length" class="text-xs text-muted-foreground">
          {{ history.length }} / {{ historyTotal }}
        </span>
      </CardHeader>
      <CardContent>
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
                <TimestampCell :value="job.startedAt ?? job.finishedAt ?? repository?.createdAt ?? ''" mode="relative" />
              </TableCell>
              <TableCell class="text-right text-xs tabular-nums">
                {{ findingTotal(job.findingCounts) }}
              </TableCell>
              <TableCell class="text-right">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :data-testid="`analysis-findings-${job.id}`"
                  :aria-label="t('codeRepositories.codeAnalysisViewFindings', { id: job.id })"
                  @click="openFindings(job.id)"
                >
                  <ShieldAlert data-icon="inline-start" aria-hidden="true" />
                  {{ t('codeRepositories.viewFindings') }}
                </Button>
              </TableCell>
            </TableRow>
          </TableBody>
        </Table>
      </CardContent>
    </Card>

    <CodeRepositoryFormSheet v-if="repository" v-model:open="formOpen" :repository="repository" />
    <CodeAnalysisHistorySheet
      v-if="repository"
      v-model:open="analysisHistoryOpen"
      :code-repository-id="repository.id"
      :finding-id="analysisFindingId"
      :job-id="historyJobId"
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
