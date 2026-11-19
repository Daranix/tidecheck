<script setup lang="ts">
import {
  AlertCircle,
  ArrowLeft,
  Container,
  History,
  Play,
  ShieldAlert,
  ShieldX,
  Terminal,
  Trash2,
  X,
} from '@lucide/vue'
import { useIntervalFn } from '@vueuse/core'
import { computed, nextTick, onMounted, shallowRef, useTemplateRef, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { toast } from 'vue-sonner'
import { apiFetch } from '@/api/client'
import type { FindingView, ImageView, JobView, ScanLogsView } from '@/api/types'
import TriggerScanSheet from '@/components/images/TriggerScanSheet.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import ScanDiagnostics from '@/components/shared/ScanDiagnostics.vue'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Empty, EmptyHeader, EmptyMedia, EmptyTitle } from '@/components/ui/empty'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { useAsyncData } from '@/composables/useAsyncData'
import { useTidecheckI18n } from '@/i18n'
import { useDomainLabels } from '@/i18n/domain'
import { parseAnsiSegments } from '@/lib/ansi'
import { formatCompactDuration } from '@/lib/date'
import { useImagesStore } from '@/stores/images'
import { useScansStore } from '@/stores/scans'

const route = useRoute()
const images = useImagesStore()
const scans = useScansStore()
const { t } = useTidecheckI18n()
const { findingStatusLabels } = useDomainLabels()

const imageId = computed(() => Number(route.params.id))
const image = computed<ImageView | null>(
  () => images.items.find((item) => item.id === imageId.value) ?? null,
)

const activeTab = shallowRef<'scans' | 'vulnerabilities'>('scans')
const scanSheetOpen = shallowRef(false)
const clearingHistory = shallowRef(false)
const selectedScanId = shallowRef<number | null>(null)
const logContent = shallowRef('')
const logOffset = shallowRef(0)
const logFinished = shallowRef(false)
const logError = shallowRef<string | null>(null)
const logPreRef = useTemplateRef<HTMLPreElement>('logPre')

const findingsResource = useAsyncData<FindingView[], FindingView[], [id: number]>(
  ({ signal }, id) => apiFetch<FindingView[]>(`/findings?imageId=${id}`, { signal }),
  {
    default: () => [] as FindingView[],
    immediate: false,
    resetOnExecute: true,
  },
)

const selectedScan = computed<JobView | null>(
  () => scans.history.find((job) => job.id === selectedScanId.value) ?? null,
)

const selectedScanFindings = computed(() =>
  selectedScanId.value === null
    ? []
    : findingsResource.data.value.filter((f) => f.scanJobId === selectedScanId.value),
)

const totalScans = computed(() => scans.history.length)
const completedScans = computed(
  () => scans.history.filter((job) => job.status === 'COMPLETED').length,
)
const failedScans = computed(
  () => scans.history.filter((job) => job.status === 'FAILED').length,
)
const openFindings = computed(() =>
  findingsResource.data.value.filter((item) => item.status === 'OPEN'),
)
const criticalHighCount = computed(
  () =>
    openFindings.value.filter(
      (item) => item.severity === 'CRITICAL' || item.severity === 'HIGH',
    ).length,
)
const hasFinishedScans = computed(() =>
  scans.history.some((job) => job.status === 'COMPLETED' || job.status === 'FAILED'),
)

const logSegments = computed(() =>
  logContent.value ? parseAnsiSegments(logContent.value) : [],
)

async function fetchLogChunk(): Promise<void> {
  if (!selectedScanId.value) return
  try {
    const wasFinished = logFinished.value
    const chunk = await apiFetch<ScanLogsView>(
      `/scans/${selectedScanId.value}/logs?offset=${logOffset.value}`,
    )
    if (chunk.content) {
      logContent.value += chunk.content
      await nextTick()
      if (logPreRef.value) {
        logPreRef.value.scrollTop = logPreRef.value.scrollHeight
      }
    }
    logOffset.value = chunk.offset
    logFinished.value = chunk.finished
    logError.value = null
    if (!wasFinished && chunk.finished && imageId.value > 0) {
      void scans.loadHistory(imageId.value)
      void findingsResource.execute(imageId.value)
    }
  } catch (cause) {
    logError.value = cause instanceof Error ? cause.message : t('common.errorPrefix')
  }
}

const { pause: pauseLogs, resume: resumeLogs } = useIntervalFn(
  () => {
    if (!logFinished.value) {
      void fetchLogChunk()
    } else {
      pauseLogs()
    }
  },
  1000,
  { immediate: false },
)

onMounted(() => {
  if (!images.items.length) {
    void images.load()
  }
})

watch(
  imageId,
  (id) => {
    closeScanDetail()
    if (id > 0) {
      void scans.loadHistory(id)
      void findingsResource.execute(id)
    }
  },
  { immediate: true },
)

watch(scanSheetOpen, (isOpen, wasOpen) => {
  if (wasOpen && !isOpen && imageId.value > 0) {
    void scans.loadHistory(imageId.value)
  }
})

function selectScan(job: JobView): void {
  pauseLogs()
  selectedScanId.value = job.id
  logContent.value = ''
  logOffset.value = 0
  logFinished.value = false
  logError.value = null
  void fetchLogChunk().then(() => {
    if (!logFinished.value) {
      resumeLogs()
    }
  })
}

function closeScanDetail(): void {
  pauseLogs()
  selectedScanId.value = null
  logContent.value = ''
  logOffset.value = 0
  logFinished.value = false
  logError.value = null
}

async function clearHistory(): Promise<void> {
  if (imageId.value <= 0 || clearingHistory.value) return
  clearingHistory.value = true
  try {
    closeScanDetail()
    await scans.clearHistory(imageId.value)
    await findingsResource.execute(imageId.value)
    toast.success(t('images.historyCleared'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('common.errorPrefix'))
  } finally {
    clearingHistory.value = false
  }
}

function duration(job: { startedAt: string | null; createdAt: string; finishedAt: string | null }): string {
  return (
    formatCompactDuration(
      job.startedAt ?? job.createdAt,
      job.finishedAt,
      t('common.durationLessThanSecond'),
    ) ?? t('common.noValue')
  )
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <div class="flex flex-wrap items-center justify-between gap-4">
      <div class="flex flex-col gap-2">
        <RouterLink
          to="/images"
          class="inline-flex w-fit items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft class="size-3.5" aria-hidden="true" />
          {{ t('nav.images') }}
        </RouterLink>
        <div class="flex flex-wrap items-center gap-2.5">
          <Container class="size-5 text-muted-foreground" aria-hidden="true" />
          <h1 class="font-mono text-xl font-semibold tracking-tight text-foreground">
            {{ image?.reference ?? `#${imageId}` }}
          </h1>
          <Badge v-if="image" variant="outline" class="font-mono">{{ image.architecture }}</Badge>
          <Badge v-if="image" variant="secondary">
            {{ image.sourceType === 'ARCHIVE' ? t('images.sourceArchive') : t('images.sourceRegistry') }}
          </Badge>
        </div>
        <p class="text-sm text-muted-foreground">{{ t('images.detailDescription') }}</p>
      </div>

      <Button v-if="image" type="button" @click="scanSheetOpen = true">
        <Play data-icon="inline-start" aria-hidden="true" />
        {{ t('images.scanNow') }}
      </Button>
    </div>

    <div class="grid grid-cols-2 gap-4 lg:grid-cols-4">
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('images.statsTotalScans') }}</p>
          <p class="mt-1 font-mono text-2xl font-semibold tabular-nums">{{ totalScans }}</p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('images.statsCompletedScans') }}</p>
          <p class="mt-1 font-mono text-2xl font-semibold tabular-nums">
            {{ completedScans }}
            <span v-if="failedScans > 0" class="text-xs font-normal text-severity-critical">
              ({{ failedScans }} {{ t('scans.summaryFailing').toLowerCase() }})
            </span>
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('images.statsOpenVulns') }}</p>
          <p class="mt-1 font-mono text-2xl font-semibold tabular-nums">{{ openFindings.length }}</p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('images.statsCriticalHigh') }}</p>
          <p
            class="mt-1 font-mono text-2xl font-semibold tabular-nums"
            :class="criticalHighCount > 0 ? 'text-severity-critical' : 'text-foreground'"
          >
            {{ criticalHighCount }}
          </p>
        </CardContent>
      </Card>
    </div>

    <Tabs v-model="activeTab" class="w-full">
      <div class="mb-4 flex flex-wrap items-center justify-between gap-2">
        <TabsList>
          <TabsTrigger value="scans">
            <History class="size-3.5" aria-hidden="true" />
            {{ t('images.tabScans') }} ({{ totalScans }})
          </TabsTrigger>
          <TabsTrigger value="vulnerabilities">
            <ShieldAlert class="size-3.5" aria-hidden="true" />
            {{ t('images.tabVulnerabilities') }} ({{ findingsResource.data.value.length }})
          </TabsTrigger>
        </TabsList>

        <Button
          v-if="activeTab === 'scans' && hasFinishedScans"
          type="button"
          variant="ghost"
          size="sm"
          class="text-destructive hover:text-destructive"
          :disabled="clearingHistory || scans.historyLoading"
          @click="clearHistory"
        >
          <Trash2 data-icon="inline-start" aria-hidden="true" />
          {{ t('images.clearHistory') }}
        </Button>
      </div>

      <TabsContent value="scans" class="flex flex-col gap-4">
        <Alert v-if="scans.historyError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ scans.historyError }}</AlertDescription>
        </Alert>

        <TableSkeleton v-if="scans.historyLoading && !scans.history.length" :rows="5" :columns="6" />

        <div v-else-if="scans.history.length" class="border border-border bg-card">
          <Table>
            <TableHeader>
              <TableRow class="hover:bg-transparent">
                <TableHead class="w-0">#</TableHead>
                <TableHead>{{ t('scans.lastScan') }}</TableHead>
                <TableHead>{{ t('schedules.scanners') }}</TableHead>
                <TableHead>{{ t('scans.started') }}</TableHead>
                <TableHead class="text-right">{{ t('scans.duration') }}</TableHead>
                <TableHead>{{ t('schedules.runTrigger') }}</TableHead>
                <TableHead>{{ t('scans.failureReason') }}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow
                v-for="job in scans.history"
                :key="job.id"
                class="cursor-pointer"
                :class="selectedScanId === job.id ? 'bg-muted/60' : ''"
                @click="selectScan(job)"
              >
                <TableCell class="font-mono text-xs tabular-nums text-muted-foreground">
                  {{ job.id }}
                </TableCell>
                <TableCell>
                  <JobStatusBadge :status="job.status" />
                </TableCell>
                <TableCell>
                  <div class="flex flex-wrap gap-1">
                    <Badge v-for="scanner in job.scanners" :key="scanner" variant="secondary">
                      {{ scanner }}
                    </Badge>
                  </div>
                </TableCell>
                <TableCell class="text-xs">
                  <TimestampCell :value="job.startedAt ?? job.createdAt" mode="relative" />
                </TableCell>
                <TableCell class="text-right font-mono text-xs tabular-nums text-muted-foreground">
                  {{ duration(job) }}
                </TableCell>
                <TableCell>
                  <span class="label-micro">{{ job.triggeredBy }}</span>
                </TableCell>
                <TableCell class="max-w-md truncate text-xs text-muted-foreground">
                  {{ job.errorMessage || t('common.noValue') }}
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>

        <Empty v-else class="border border-dashed border-border bg-card py-12">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <History aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('scans.historyEmpty') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>

        <Card v-if="selectedScan">
          <CardHeader class="flex flex-row items-center justify-between gap-2 pb-3">
            <div class="flex flex-wrap items-center gap-2">
              <CardTitle class="font-mono text-sm">
                {{ t('images.logsTitle', { id: selectedScan.id }) }}
              </CardTitle>
              <JobStatusBadge :status="selectedScan.status" />
              <Badge v-if="!logFinished" variant="secondary" class="text-[10px]">
                {{ t('images.logsLive') }}
              </Badge>
            </div>
            <Button
              type="button"
              variant="ghost"
              size="icon-xs"
              :aria-label="t('common.close')"
              @click="closeScanDetail"
            >
              <X aria-hidden="true" />
            </Button>
          </CardHeader>
          <CardContent class="flex flex-col gap-4">
            <Alert
              v-if="selectedScan.status === 'FAILED' && selectedScan.errorMessage"
              variant="destructive"
            >
              <ShieldX aria-hidden="true" />
              <AlertTitle>{{ t('scans.scanFailedTitle') }}</AlertTitle>
              <AlertDescription>
                <ScanDiagnostics :message="selectedScan.errorMessage" />
              </AlertDescription>
            </Alert>
            <div
              v-else-if="selectedScan.errorMessage"
              class="flex flex-col gap-1 text-muted-foreground"
            >
              <span class="label-micro">{{ t('scans.warnings') }}</span>
              <ScanDiagnostics :message="selectedScan.errorMessage" />
            </div>

            <div class="flex flex-col border border-border bg-background">
              <div class="flex items-center gap-2 border-b border-border px-3 py-1.5 text-xs text-muted-foreground">
                <Terminal class="size-3.5" aria-hidden="true" />
                <span>{{ t('images.viewLogs') }}</span>
              </div>
              <Alert v-if="logError" variant="destructive" class="m-3">
                <AlertCircle aria-hidden="true" />
                <AlertDescription>{{ logError }}</AlertDescription>
              </Alert>
              <pre
                ref="logPre"
                class="max-h-72 overflow-y-auto p-3 font-mono text-xs leading-relaxed text-foreground whitespace-pre-wrap"
              ><template v-if="logSegments.length"><span
                  v-for="(seg, idx) in logSegments"
                  :key="idx"
                  :class="seg.className"
                >{{ seg.text }}</span></template><template v-else>{{ logFinished ? t('images.logsUnavailable') : t('images.logsEmpty') }}</template></pre>
            </div>

            <div v-if="selectedScanFindings.length" class="flex flex-col gap-2">
              <h3 class="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
                {{ t('images.tabVulnerabilities') }} ({{ selectedScanFindings.length }})
              </h3>
              <div class="border border-border">
                <Table>
                  <TableHeader>
                    <TableRow class="hover:bg-transparent">
                      <TableHead>{{ t('findings.vulnerability') }}</TableHead>
                      <TableHead>{{ t('findings.severity') }}</TableHead>
                      <TableHead>{{ t('findings.component') }}</TableHead>
                      <TableHead>{{ t('findings.scanner') }}</TableHead>
                      <TableHead>{{ t('findings.status') }}</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    <TableRow v-for="finding in selectedScanFindings" :key="finding.id">
                      <TableCell class="font-mono text-xs font-medium">{{ finding.vulnId }}</TableCell>
                      <TableCell><SeverityBadge :severity="finding.severity" /></TableCell>
                      <TableCell class="font-mono text-xs">
                        {{ finding.component }}
                        <span v-if="finding.version" class="text-muted-foreground">
                          @ {{ finding.version }}
                        </span>
                      </TableCell>
                      <TableCell><Badge variant="secondary">{{ finding.scanner }}</Badge></TableCell>
                      <TableCell>
                        <Badge variant="outline">{{ findingStatusLabels[finding.status] }}</Badge>
                      </TableCell>
                    </TableRow>
                  </TableBody>
                </Table>
              </div>
            </div>
          </CardContent>
        </Card>
      </TabsContent>

      <TabsContent value="vulnerabilities">
        <Alert v-if="findingsResource.error.value" variant="destructive" class="mb-4">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ findingsResource.error.value }}</AlertDescription>
        </Alert>

        <TableSkeleton v-if="findingsResource.pending.value" :rows="5" :columns="5" />

        <div v-else-if="findingsResource.data.value.length" class="border border-border bg-card">
          <Table>
            <TableHeader>
              <TableRow class="hover:bg-transparent">
                <TableHead>{{ t('findings.vulnerability') }}</TableHead>
                <TableHead>{{ t('findings.severity') }}</TableHead>
                <TableHead>{{ t('findings.component') }}</TableHead>
                <TableHead>{{ t('findings.scanner') }}</TableHead>
                <TableHead>{{ t('findings.status') }}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-for="finding in findingsResource.data.value" :key="finding.id">
                <TableCell class="font-mono text-xs font-medium text-foreground">
                  {{ finding.vulnId }}
                </TableCell>
                <TableCell>
                  <SeverityBadge :severity="finding.severity" />
                </TableCell>
                <TableCell class="font-mono text-xs text-foreground">
                  {{ finding.component }}
                  <span v-if="finding.version" class="text-muted-foreground">
                    @ {{ finding.version }}
                  </span>
                </TableCell>
                <TableCell>
                  <Badge variant="secondary">{{ finding.scanner }}</Badge>
                </TableCell>
                <TableCell>
                  <Badge variant="outline">
                    {{ findingStatusLabels[finding.status] }}
                  </Badge>
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>

        <Empty v-else class="border border-dashed border-border bg-card py-12">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <ShieldAlert aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('images.vulnerabilitiesEmpty') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>
      </TabsContent>
    </Tabs>

    <TriggerScanSheet v-model:open="scanSheetOpen" :image="image" />
  </div>
</template>
