<script setup lang="ts">
import { AlertCircle, ArrowLeft, FilterX, ShieldAlert } from '@lucide/vue'
import { computed, onBeforeUnmount, onMounted, shallowRef, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import type { CodeAnalysisDetailView, Severity } from '@/api/types'
import CodeFileFindingGroup from '@/components/codeRepositories/CodeFileFindingGroup.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import {
  Empty,
  EmptyContent,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { Input } from '@/components/ui/input'
import { Separator } from '@/components/ui/separator'
import { Skeleton } from '@/components/ui/skeleton'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import {
  findingTotal,
  formatDuration,
  severityBadgeClass,
  severityBreakdown,
} from '@/lib/analysisInsights'
import { groupFindingsByFile } from '@/lib/findingGroups'
import { cn } from '@/lib/utils'
import { useCodeRepositoriesStore } from '@/stores/codeRepositories'

const POLL_INTERVAL = 3000

const route = useRoute()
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

const repository = computed(
  () => codeRepositories.items.find((item) => item.id === codeRepositoryId.value) ?? null,
)

const detail = shallowRef<CodeAnalysisDetailView | null>(null)
const loading = shallowRef(false)
const error = shallowRef<string | null>(null)
const severityFilter = shallowRef<Severity | null>(null)
const search = shallowRef('')
let pollTimer: ReturnType<typeof setTimeout> | null = null

const job = computed(() => detail.value?.job ?? null)
const findings = computed(() => detail.value?.findings ?? [])
const total = computed(() => findingTotal(job.value?.findingCounts))
const severitySlices = computed(() => severityBreakdown(job.value?.findingCounts))
const duration = computed(() => formatDuration(job.value?.startedAt ?? null, job.value?.finishedAt ?? null))
const pending = computed(
  () => job.value?.status === 'QUEUED' || job.value?.status === 'RUNNING',
)
const failed = computed(() => job.value?.status === 'FAILED')

const filteredFindings = computed(() => {
  const needle = search.value.trim().toLowerCase()
  return findings.value.filter((finding) => {
    if (severityFilter.value && finding.severity !== severityFilter.value) return false
    if (!needle) return true
    return (
      finding.ruleId.toLowerCase().includes(needle)
      || finding.filePath.toLowerCase().includes(needle)
      || finding.message.toLowerCase().includes(needle)
    )
  })
})

/** File groups, most urgent first; the lib keeps each file's findings together by line. */
const fileGroups = computed(() => groupFindingsByFile(filteredFindings.value))

const filtersActive = computed(
  () => severityFilter.value !== null || search.value.trim().length > 0,
)

const hasFindings = computed(() => findings.value.length > 0)

function toggleSeverity(severity: Severity): void {
  severityFilter.value = severityFilter.value === severity ? null : severity
}

function clearFilters(): void {
  severityFilter.value = null
  search.value = ''
}

function fileTo(path: string) {
  return {
    name: 'code-file' as const,
    params: {
      id: codeRepositoryId.value,
      scanId: scanId.value,
      pathMatch: path.split('/').filter(Boolean),
    },
  }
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
  loading.value = true
  error.value = null
  try {
    detail.value = await codeRepositories.loadCodeAnalysisDetail(
      codeRepositoryId.value,
      scanId.value,
    )
  } catch (cause) {
    detail.value = null
    error.value = cause instanceof Error ? cause.message : String(cause)
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  if (!repository.value) {
    void codeRepositories.load()
  }
  await loadScan()
  schedulePolling()
})

watch([codeRepositoryId, scanId], async () => {
  detail.value = null
  error.value = null
  clearFilters()
  await loadScan()
  schedulePolling()
})

onBeforeUnmount(stopPolling)
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8" data-testid="code-findings-page">
    <div class="flex flex-col gap-2">
      <RouterLink
        :to="{ name: 'code-repository-detail', params: { id: codeRepositoryId } }"
        class="inline-flex w-fit items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
        data-testid="code-findings-back"
      >
        <ArrowLeft class="size-3.5" aria-hidden="true" />
        {{ repository?.name ?? t('nav.codeRepositories') }}
      </RouterLink>
      <div class="flex flex-wrap items-center gap-2.5">
        <ShieldAlert class="size-5 text-muted-foreground" aria-hidden="true" />
        <h1
          class="text-xl font-semibold tracking-tight text-foreground"
          data-testid="code-findings-title"
        >
          {{ t('codeRepositories.findingsPageTitle') }}
          <template v-if="validParams">#{{ scanId }}</template>
        </h1>
        <JobStatusBadge v-if="job" :status="job.status" data-testid="scan-status" />
        <Badge v-if="job?.branch" variant="outline" class="font-mono">
          {{ job.branch }}
        </Badge>
      </div>
      <p
        v-if="repository"
        class="max-w-3xl truncate font-mono text-xs text-muted-foreground"
        :title="repository.gitUrl"
        data-testid="code-findings-repository"
      >
        {{ repository.gitUrl }}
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
      <Alert v-if="error" variant="destructive" data-testid="findings-error">
        <AlertCircle aria-hidden="true" />
        <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
        <AlertDescription>{{ error }}</AlertDescription>
      </Alert>

      <Card v-if="loading && !job" data-testid="findings-loading">
        <CardContent class="flex flex-col gap-3 pt-6">
          <Skeleton class="h-5 w-1/3" />
          <Skeleton class="h-4 w-2/3" />
          <Skeleton class="h-24 w-full" />
          <Skeleton class="h-24 w-full" />
        </CardContent>
      </Card>

      <Card v-else-if="job" data-testid="scan-summary">
        <CardContent class="flex flex-col gap-4 pt-6">
          <div class="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <div class="flex min-w-0 flex-col gap-1">
              <p class="text-xs font-medium uppercase tracking-wide text-muted-foreground">
                {{ t('codeRepositories.codeAnalysisCommit') }}
              </p>
              <code
                class="truncate font-mono text-xs text-foreground"
                :title="job.commit ?? undefined"
                data-testid="scan-commit"
              >
                {{ job.commit?.slice(0, 12) ?? t('common.noValue') }}
              </code>
            </div>
            <div class="flex flex-col gap-1">
              <p class="text-xs font-medium uppercase tracking-wide text-muted-foreground">
                {{ t('codeRepositories.findingsStarted') }}
              </p>
              <span class="text-xs" data-testid="scan-started">
                <TimestampCell :value="job.startedAt ?? job.finishedAt ?? ''" mode="relative" />
              </span>
            </div>
            <div class="flex flex-col gap-1">
              <p class="text-xs font-medium uppercase tracking-wide text-muted-foreground">
                {{ t('codeRepositories.findingsFinished') }}
              </p>
              <span class="text-xs" data-testid="scan-finished">
                <TimestampCell :value="job.finishedAt" mode="relative" />
              </span>
            </div>
            <div class="flex flex-col gap-1">
              <p class="text-xs font-medium uppercase tracking-wide text-muted-foreground">
                {{ t('codeRepositories.findingsDuration') }}
              </p>
              <span class="text-xs tabular-nums text-foreground" data-testid="scan-duration">
                {{ duration ?? t('common.noValue') }}
              </span>
            </div>
          </div>

          <Separator />

          <div class="flex flex-col gap-3">
            <div class="flex flex-wrap items-center gap-2" data-testid="findings-filters">
              <Button
                type="button"
                size="sm"
                :variant="severityFilter === null ? 'secondary' : 'outline'"
                :aria-pressed="severityFilter === null"
                data-testid="findings-filter-all"
                @click="severityFilter = null"
              >
                {{ t('codeRepositories.findingsAll') }}
                <span class="tabular-nums">{{ total }}</span>
              </Button>
              <Button
                v-for="slice in severitySlices"
                :key="slice.severity"
                type="button"
                size="sm"
                variant="outline"
                :class="cn(
                  severityBadgeClass(slice.severity),
                  severityFilter === slice.severity && 'ring-2 ring-ring',
                )"
                :aria-pressed="severityFilter === slice.severity"
                :data-testid="`findings-filter-${slice.severity.toLowerCase()}`"
                @click="toggleSeverity(slice.severity)"
              >
                {{ t(`severity.${slice.severity}`) }}
                <span class="tabular-nums">{{ slice.count }}</span>
              </Button>
              <Button
                v-if="filtersActive"
                type="button"
                size="sm"
                variant="ghost"
                data-testid="findings-clear-filters"
                @click="clearFilters"
              >
                <FilterX data-icon="inline-start" aria-hidden="true" />
                {{ t('codeRepositories.findingsClearFilters') }}
              </Button>
              <Input
                v-model="search"
                class="w-full sm:ms-auto sm:max-w-72"
                :placeholder="t('codeRepositories.findingsFilter')"
                :aria-label="t('codeRepositories.findingsFilter')"
                data-testid="findings-search"
              />
            </div>

            <Alert v-if="pending" data-testid="findings-running">
              <Spinner aria-hidden="true" />
              <AlertTitle>{{ t('codeRepositories.analysisRunning') }}</AlertTitle>
              <AlertDescription>{{ t('codeRepositories.findingsRunning') }}</AlertDescription>
            </Alert>
            <Alert v-else-if="failed" variant="destructive" data-testid="findings-failed">
              <AlertCircle aria-hidden="true" />
              <AlertTitle>{{ t('codeRepositories.findingsFailed') }}</AlertTitle>
              <AlertDescription>
                {{ job.errorMessage ?? t('codeRepositories.codeAnalysisFindingsEmpty') }}
              </AlertDescription>
            </Alert>
          </div>
        </CardContent>
      </Card>

      <template v-if="job && !pending && !failed">
        <Empty
          v-if="!hasFindings"
          class="border border-dashed border-border py-12"
          data-testid="findings-empty"
        >
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <ShieldAlert aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('codeRepositories.codeAnalysisFindingsEmpty') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>

        <template v-else>
          <div class="flex flex-wrap items-center justify-between gap-2">
            <p class="text-xs text-muted-foreground" data-testid="findings-count">
              {{
                t('codeRepositories.findingsShown', {
                  shown: filteredFindings.length,
                  total: findings.length,
                })
              }}
            </p>
          </div>

          <Empty
            v-if="filteredFindings.length === 0"
            class="border border-dashed border-border py-12"
            data-testid="findings-filter-empty"
          >
            <EmptyHeader>
              <EmptyMedia variant="icon">
                <FilterX aria-hidden="true" />
              </EmptyMedia>
              <EmptyTitle>{{ t('codeRepositories.findingsFilterEmpty') }}</EmptyTitle>
            </EmptyHeader>
            <EmptyContent>
              <Button type="button" variant="outline" size="sm" @click="clearFilters">
                {{ t('codeRepositories.findingsClearFilters') }}
              </Button>
            </EmptyContent>
          </Empty>

          <div v-else class="flex flex-col gap-3" data-testid="findings-list">
            <CodeFileFindingGroup
              v-for="group in fileGroups"
              :key="group.filePath"
              :group="group"
              :file-to="fileTo(group.filePath)"
            />
          </div>
        </template>
      </template>
    </template>
  </div>
</template>
