<script setup lang="ts">
import {
  AlertCircle,
  Container,
  ExternalLink,
  History,
  Play,
  ShieldAlert,
  ShieldX,
  Terminal,
  Trash2,
  X,
} from '@lucide/vue'
import { useIntervalFn } from '@vueuse/core'
import { computed, nextTick, shallowRef, useTemplateRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import { apiFetch } from '@/api/client'
import type { FindingView, ImageView, ScanLogsView } from '@/api/types'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import ScanDiagnostics from '@/components/shared/ScanDiagnostics.vue'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Empty, EmptyHeader, EmptyMedia, EmptyTitle } from '@/components/ui/empty'
import { ScrollArea } from '@/components/ui/scroll-area'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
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
import { formatCompactDuration } from '@/lib/date'
import { useScansStore } from '@/stores/scans'

const open = defineModel<boolean>('open', { default: false })

const { image } = defineProps<{
  image: ImageView | null
}>()

const emit = defineEmits<{
  scan: [image: ImageView]
}>()

const scans = useScansStore()
const router = useRouter()
const { t } = useTidecheckI18n()
const { findingStatusLabels } = useDomainLabels()

const activeTab = shallowRef<'scans' | 'vulnerabilities'>('scans')
const clearingHistory = shallowRef(false)
const logJobId = shallowRef<string | null>(null)
const logContent = shallowRef('')
const logOffset = shallowRef(0)
const logFinished = shallowRef(false)
const logError = shallowRef<string | null>(null)
const logPreRef = useTemplateRef<HTMLPreElement>('logPre')

const findingsResource = useAsyncData<FindingView[], FindingView[], [id: string]>(
  ({ signal }, id) => apiFetch<FindingView[]>(`/findings?imageId=${id}`, { signal }),
  {
    default: () => [] as FindingView[],
    immediate: false,
    resetOnExecute: true,
  },
)

const hasActiveScan = computed(() =>
  scans.history.some((job) => job.status === 'QUEUED' || job.status === 'RUNNING'),
)

const hasFinishedScans = computed(() =>
  scans.history.some((job) => job.status === 'COMPLETED' || job.status === 'FAILED'),
)

async function fetchLogChunk(): Promise<void> {
  if (!logJobId.value) return
  try {
    const chunk = await apiFetch<ScanLogsView>(
      `/scans/${logJobId.value}/logs?offset=${logOffset.value}`,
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

const { pause: pauseHistory, resume: resumeHistory } = useIntervalFn(
  () => {
    if (image && open.value) {
      void scans.loadHistory(image.id)
      void findingsResource.execute(image.id)
    }
  },
  2500,
  { immediate: false },
)

watch(
  () => [open.value, image?.id] as const,
  ([isOpen, imageId]) => {
    if (isOpen && imageId) {
      activeTab.value = 'scans'
      closeLogs()
      void scans.loadHistory(imageId)
      void findingsResource.execute(imageId)
    } else {
      pauseLogs()
      pauseHistory()
    }
  },
  { immediate: true },
)

watch(
  () => [open.value, hasActiveScan.value] as const,
  ([isOpen, active]) => {
    if (isOpen && active) resumeHistory()
    else pauseHistory()
  },
  { immediate: true },
)

function openLogs(jobId: string): void {
  pauseLogs()
  logJobId.value = jobId
  logContent.value = ''
  logOffset.value = 0
  logFinished.value = false
  logError.value = null
  void fetchLogChunk().then(() => {
    if (!logFinished.value && open.value) {
      resumeLogs()
    }
  })
}

function closeLogs(): void {
  pauseLogs()
  logJobId.value = null
  logContent.value = ''
  logOffset.value = 0
  logFinished.value = false
  logError.value = null
}

async function clearHistory(): Promise<void> {
  if (!image || clearingHistory.value) return
  clearingHistory.value = true
  try {
    closeLogs()
    await scans.clearHistory(image.id)
    await findingsResource.execute(image.id)
    toast.success(t('images.historyCleared'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('common.errorPrefix'))
  } finally {
    clearingHistory.value = false
  }
}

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

function duration(job: { startedAt: string | null; createdAt: string; finishedAt: string | null }): string {
  return (
    formatCompactDuration(
      job.startedAt ?? job.createdAt,
      job.finishedAt,
      t('common.durationLessThanSecond'),
    ) ?? t('common.noValue')
  )
}

function openInVulnerabilities(): void {
  if (!image) return
  open.value = false
  void router.push({ path: '/vulnerabilities', query: { imageId: String(image.id) } })
}
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-5xl">
      <SheetHeader>
        <div class="flex flex-wrap items-start justify-between gap-3 pr-6">
          <div class="flex flex-col gap-1">
            <SheetTitle class="flex items-center gap-2">
              <Container class="size-4 text-muted-foreground" aria-hidden="true" />
              {{ t('images.detailTitle') }}
            </SheetTitle>
            <SheetDescription>{{ t('images.detailDescription') }}</SheetDescription>
          </div>
          <Button
            v-if="image"
            type="button"
            variant="outline"
            size="sm"
            @click="emit('scan', image)"
          >
            <Play data-icon="inline-start" aria-hidden="true" />
            {{ t('images.scanNow') }}
          </Button>
        </div>

        <div v-if="image" class="flex flex-wrap items-center gap-2 pt-1">
          <Badge variant="secondary" class="font-mono">{{ image.reference }}</Badge>
          <Badge variant="outline" class="font-mono">{{ image.architecture }}</Badge>
          <Badge variant="outline">
            {{ image.sourceType === 'ARCHIVE' ? t('images.sourceArchive') : t('images.sourceRegistry') }}
          </Badge>
        </div>

        <div class="grid grid-cols-2 gap-3 pt-3 sm:grid-cols-4">
          <Card class="py-3">
            <CardContent class="px-4">
              <p class="text-xs text-muted-foreground">{{ t('images.statsTotalScans') }}</p>
              <p class="mt-1 font-mono text-xl font-semibold tabular-nums">{{ totalScans }}</p>
            </CardContent>
          </Card>
          <Card class="py-3">
            <CardContent class="px-4">
              <p class="text-xs text-muted-foreground">{{ t('images.statsCompletedScans') }}</p>
              <p class="mt-1 font-mono text-xl font-semibold tabular-nums">
                {{ completedScans }}
                <span v-if="failedScans > 0" class="text-xs font-normal text-severity-critical">
                  ({{ failedScans }} {{ t('scans.summaryFailing').toLowerCase() }})
                </span>
              </p>
            </CardContent>
          </Card>
          <Card class="py-3">
            <CardContent class="px-4">
              <p class="text-xs text-muted-foreground">{{ t('images.statsOpenVulns') }}</p>
              <p class="mt-1 font-mono text-xl font-semibold tabular-nums">
                {{ openFindings.length }}
              </p>
            </CardContent>
          </Card>
          <Card class="py-3">
            <CardContent class="px-4">
              <p class="text-xs text-muted-foreground">{{ t('images.statsCriticalHigh') }}</p>
              <p
                class="mt-1 font-mono text-xl font-semibold tabular-nums"
                :class="criticalHighCount > 0 ? 'text-severity-critical' : 'text-foreground'"
              >
                {{ criticalHighCount }}
              </p>
            </CardContent>
          </Card>
        </div>
      </SheetHeader>

      <ScrollArea class="min-h-0 flex-1 px-4 pb-6">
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
              v-if="activeTab === 'scans' && hasFinishedScans && image"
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

            <Button
              v-if="activeTab === 'vulnerabilities' && image"
              type="button"
              variant="ghost"
              size="sm"
              @click="openInVulnerabilities"
            >
              {{ t('images.openInVulnerabilities') }}
              <ExternalLink data-icon="inline-end" aria-hidden="true" />
            </Button>
          </div>

          <TabsContent value="scans">
            <Alert v-if="scans.historyError" variant="destructive" class="mb-4">
              <AlertCircle aria-hidden="true" />
              <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
              <AlertDescription>{{ scans.historyError }}</AlertDescription>
            </Alert>

            <TableSkeleton v-if="scans.historyLoading" :rows="5" :columns="6" />

            <div v-else-if="scans.history.length" class="border border-border">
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
                    <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  <TableRow v-for="job in scans.history" :key="job.id">
                    <TableCell class="font-mono text-xs tabular-nums text-muted-foreground">
                      {{ job.id }}
                    </TableCell>
                    <TableCell>
                      <JobStatusBadge :status="job.status" />
                    </TableCell>
                    <TableCell>
                      <div class="flex flex-wrap gap-1">
                        <Badge
                          v-for="scanner in job.scanners"
                          :key="scanner"
                          variant="secondary"
                        >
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
                    <TableCell class="min-w-56 whitespace-normal align-top">
                      <Alert
                        v-if="job.status === 'FAILED' && job.errorMessage"
                        variant="destructive"
                        class="px-3 py-2"
                      >
                        <ShieldX aria-hidden="true" />
                        <AlertTitle>{{ t('scans.scanFailedTitle') }}</AlertTitle>
                        <AlertDescription>
                          <ScanDiagnostics :message="job.errorMessage" />
                        </AlertDescription>
                      </Alert>
                      <div
                        v-else-if="job.errorMessage"
                        class="flex flex-col gap-1 text-muted-foreground"
                      >
                        <span class="label-micro">{{ t('scans.warnings') }}</span>
                        <ScanDiagnostics :message="job.errorMessage" />
                      </div>
                      <span v-else class="text-xs text-muted-foreground">{{ t('common.noValue') }}</span>
                    </TableCell>
                    <TableCell class="text-right">
                      <Button
                        type="button"
                        :variant="logJobId === job.id ? 'secondary' : 'outline'"
                        size="sm"
                        @click="openLogs(job.id)"
                      >
                        <Terminal data-icon="inline-start" aria-hidden="true" />
                        {{ t('images.viewLogs') }}
                      </Button>
                    </TableCell>
                  </TableRow>
                </TableBody>
              </Table>
            </div>

            <div
              v-if="logJobId !== null"
              class="mt-4 flex flex-col border border-border bg-card"
            >
              <div class="flex items-center justify-between border-b border-border px-3 py-2">
                <div class="flex items-center gap-2">
                  <Terminal class="size-3.5 text-muted-foreground" aria-hidden="true" />
                  <span class="font-mono text-xs font-medium">
                    {{ t('images.logsTitle', { id: logJobId }) }}
                  </span>
                  <Badge v-if="!logFinished" variant="secondary" class="text-[10px]">
                    {{ t('images.logsLive') }}
                  </Badge>
                </div>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-xs"
                  :aria-label="t('common.close')"
                  @click="closeLogs"
                >
                  <X aria-hidden="true" />
                </Button>
              </div>
              <Alert v-if="logError" variant="destructive" class="m-3">
                <AlertCircle aria-hidden="true" />
                <AlertDescription>{{ logError }}</AlertDescription>
              </Alert>
              <pre
                ref="logPre"
                class="max-h-64 overflow-y-auto p-3 font-mono text-xs leading-relaxed text-foreground whitespace-pre-wrap"
              >{{ logContent || t('images.logsEmpty') }}</pre>
            </div>

            <Empty v-else class="border border-dashed border-border bg-card py-12">
              <EmptyHeader>
                <EmptyMedia variant="icon">
                  <History aria-hidden="true" />
                </EmptyMedia>
                <EmptyTitle>{{ t('scans.historyEmpty') }}</EmptyTitle>
              </EmptyHeader>
            </Empty>
          </TabsContent>

          <TabsContent value="vulnerabilities">
            <Alert v-if="findingsResource.error.value" variant="destructive" class="mb-4">
              <AlertCircle aria-hidden="true" />
              <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
              <AlertDescription>{{ findingsResource.error.value }}</AlertDescription>
            </Alert>

            <TableSkeleton v-if="findingsResource.pending.value" :rows="5" :columns="5" />

            <div v-else-if="findingsResource.data.value.length" class="border border-border">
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
      </ScrollArea>
    </SheetContent>
  </Sheet>
</template>
