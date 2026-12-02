<script setup lang="ts">
import { AlertCircle, Code2, History } from '@lucide/vue'
import { computed, onBeforeUnmount, shallowRef, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import type { CodeAnalysisDetailView, CodeAnalysisJobView } from '@/api/types'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import {
  Empty,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { ScrollArea } from '@/components/ui/scroll-area'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { useTidecheckI18n } from '@/i18n'
import { useCodeRepositoriesStore } from '@/stores/codeRepositories'

const open = defineModel<boolean>('open', { default: false })
const props = defineProps<{
  codeRepositoryId: number
  findingId: string | null
  jobId?: number | null
}>()

const codeRepositories = useCodeRepositoriesStore()
const route = useRoute()
const { t } = useTidecheckI18n()
const jobs = shallowRef<CodeAnalysisJobView[]>([])
const loading = shallowRef(false)
const error = shallowRef<string | null>(null)
const selectedDetail = shallowRef<CodeAnalysisDetailView | null>(null)
const selectedJobId = shallowRef<number | null>(null)
const detailsByJob = new Map<number, CodeAnalysisDetailView>()
let pollTimer: ReturnType<typeof setTimeout> | null = null

const pendingJobs = computed(() =>
  jobs.value.filter((job) => job.status === 'QUEUED' || job.status === 'RUNNING'),
)

function findingCount(job: CodeAnalysisJobView): number {
  return Object.values(job.findingCounts).reduce((total, count) => total + (count ?? 0), 0)
}

function stopPolling(): void {
  if (pollTimer) clearTimeout(pollTimer)
  pollTimer = null
}

function schedulePolling(): void {
  stopPolling()
  if (!open.value || pendingJobs.value.length === 0) return
  pollTimer = setTimeout(() => {
    void loadHistory(props.findingId)
  }, 2500)
}

async function loadDetail(jobId: number): Promise<CodeAnalysisDetailView> {
  const cached = detailsByJob.get(jobId)
  if (cached) return cached
  const detail = await codeRepositories.loadCodeAnalysisDetail(props.codeRepositoryId, jobId)
  detailsByJob.set(jobId, detail)
  return detail
}

async function showFindings(jobId: number): Promise<void> {
  selectedJobId.value = jobId
  selectedDetail.value = null
  error.value = null
  try {
    selectedDetail.value = await loadDetail(jobId)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  }
}

async function revealFinding(findingId: string): Promise<void> {
  const targetId = Number(findingId)
  if (!Number.isSafeInteger(targetId) || targetId <= 0) return

  if (selectedDetail.value?.findings.some((finding) => finding.id === targetId)) return

  for (const job of jobs.value) {
    try {
      const detail = await loadDetail(job.id)
      if (detail.findings.some((finding) => finding.id === targetId)) {
        selectedJobId.value = job.id
        selectedDetail.value = detail
        return
      }
    } catch {
      continue
    }
  }
}

async function loadHistory(findingId: string | null): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const result = await codeRepositories.loadCodeAnalysisHistory(props.codeRepositoryId)
    jobs.value = result.items
    if (props.jobId) await showFindings(props.jobId)
    else if (findingId) await revealFinding(findingId)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : String(cause)
  } finally {
    loading.value = false
    schedulePolling()
  }
}

watch(
  () => [open.value, props.codeRepositoryId, props.findingId, props.jobId] as const,
  async ([isOpen, _codeRepositoryId, findingId]) => {
    if (!isOpen) {
      stopPolling()
      return
    }
    await loadHistory(findingId)
  },
  { immediate: true },
)

onBeforeUnmount(stopPolling)
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-6xl" data-testid="analysis-sheet">
      <SheetHeader>
        <SheetTitle class="flex items-center gap-2">
          <History class="size-4 text-muted-foreground" aria-hidden="true" />
          {{ t('codeRepositories.codeAnalysisHistoryTitle') }}
        </SheetTitle>
        <SheetDescription>
          {{ t('codeRepositories.codeAnalysisHistoryDescription') }}
        </SheetDescription>
      </SheetHeader>

      <ScrollArea class="min-h-0 flex-1 px-4 pb-6">
        <Alert v-if="error" variant="destructive" class="mb-4">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ error }}</AlertDescription>
        </Alert>

        <p v-if="loading && !jobs.length" class="py-8 text-center text-sm text-muted-foreground">
          {{ t('common.loading') }}
        </p>

        <Empty v-else-if="!jobs.length" class="border border-dashed border-border py-12">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <History aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('codeRepositories.codeAnalysisHistoryEmpty') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>

        <div v-else class="grid gap-4 lg:grid-cols-[minmax(18rem,0.8fr)_minmax(0,1.2fr)]">
          <div class="flex flex-col gap-3">
            <Card v-for="job in jobs" :key="job.id">
              <CardHeader class="flex-row items-start justify-between gap-3 space-y-0">
                <div class="flex min-w-0 flex-col gap-2">
                  <CardTitle class="text-sm">#{{ job.id }} · {{ job.branch }}</CardTitle>
                  <JobStatusBadge :status="job.status" :data-testid="`analysis-status-${job.id}`" />
                </div>
                <Badge variant="outline">
                  {{ t('codeRepositories.codeAnalysisFindingsCount', { count: findingCount(job) }) }}
                </Badge>
              </CardHeader>
              <CardContent class="flex flex-col gap-3 pt-0">
                <p v-if="job.commit" class="truncate font-mono text-xs text-muted-foreground">
                  {{ t('codeRepositories.codeAnalysisCommit') }}: {{ job.commit }}
                </p>
                <p v-if="job.errorMessage" class="text-xs text-destructive">
                  {{ job.errorMessage }}
                </p>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :aria-label="t('codeRepositories.codeAnalysisViewFindings', { id: job.id })"
                  @click="showFindings(job.id)"
                >
                  {{
                    selectedJobId === job.id
                      ? t('codeRepositories.codeAnalysisHideFindings')
                      : t('codeRepositories.codeAnalysisViewFindings', { id: job.id })
                  }}
                </Button>
              </CardContent>
            </Card>
            <p v-if="pendingJobs.length" role="status" class="text-xs text-muted-foreground">
              {{ t('codeRepositories.analyzingCode') }}
            </p>
          </div>

          <section
            v-if="selectedDetail"
            class="flex min-w-0 flex-col gap-3"
            data-testid="analysis-findings"
            :aria-label="t('codeRepositories.codeAnalysisFindingsTitle')"
          >
            <h3 class="text-sm font-semibold text-foreground">
              {{ t('codeRepositories.codeAnalysisFindingsTitle') }}
            </h3>
            <Empty
              v-if="!selectedDetail.findings.length"
              class="border border-dashed border-border py-8"
            >
              <EmptyHeader>
                <EmptyMedia variant="icon"><Code2 aria-hidden="true" /></EmptyMedia>
                <EmptyTitle>{{ t('codeRepositories.codeAnalysisFindingsEmpty') }}</EmptyTitle>
              </EmptyHeader>
            </Empty>
            <Card
              v-for="finding in selectedDetail.findings"
              :key="finding.id"
              class="min-w-0"
            >
              <CardContent class="flex flex-col gap-3 pt-5">
                <div class="flex flex-wrap items-center justify-between gap-2">
                  <Badge variant="outline">{{ t(`severity.${finding.severity}`) }}</Badge>
                  <RouterLink
                    :to="{
                      name: 'code-repository-detail',
                      params: { id: codeRepositoryId },
                      query: { ...route.query, analysisFindingId: String(finding.id) },
                    }"
                    class="font-mono text-xs font-medium text-primary underline-offset-4 hover:underline"
                    :data-testid="`finding-link-${finding.id}`"
                    :aria-label="
                      t('codeRepositories.codeAnalysisOpenFinding', { ruleId: finding.ruleId })
                    "
                  >
                    {{ finding.ruleId }}
                  </RouterLink>
                </div>
                <p class="text-xs text-muted-foreground">
                  {{
                    t('codeRepositories.codeAnalysisFileLocation', {
                      filePath: finding.filePath,
                      startLine: finding.startLine,
                      endLine: finding.endLine,
                    })
                  }}
                </p>
                <p class="whitespace-pre-wrap text-sm text-foreground">{{ finding.message }}</p>
                <pre
                  v-if="finding.codeSnippet"
                  class="overflow-x-auto border border-border bg-muted p-3 font-mono text-xs"
                  :data-testid="`finding-snippet-${finding.id}`"
                ><code>{{ finding.codeSnippet }}</code></pre>
              </CardContent>
            </Card>
          </section>
        </div>
      </ScrollArea>
    </SheetContent>
  </Sheet>
</template>
