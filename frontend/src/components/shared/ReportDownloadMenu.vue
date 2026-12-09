<script setup lang="ts">
import { Download } from '@lucide/vue'
import { shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import {
  downloadCodeAnalysisReport,
  downloadScanReport,
  REPORT_TYPES,
  type ReportType,
} from '@/api/reports'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { useTidecheckI18n, type MessageKey } from '@/i18n'

/** Downloads a PDF report: exactly one target (scan or code analysis job) is supplied. */
const props = defineProps<{
  scanId?: string
  codeRepositoryId?: string
  codeAnalysisJobId?: string
}>()

const { t, locale } = useTidecheckI18n()
const downloading = shallowRef<ReportType | null>(null)

const REPORT_TYPE_LABELS: Record<ReportType, MessageKey> = {
  executive: 'reports.types.executive',
  technical: 'reports.types.technical',
  combined: 'reports.types.combined',
}

async function download(type: ReportType): Promise<void> {
  if (downloading.value) return
  downloading.value = type
  try {
    if (props.scanId) {
      await downloadScanReport(props.scanId, type, locale.value)
    } else if (props.codeRepositoryId && props.codeAnalysisJobId) {
      await downloadCodeAnalysisReport(
        props.codeRepositoryId,
        props.codeAnalysisJobId,
        type,
        locale.value,
      )
    }
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('reports.downloadFailed'))
  } finally {
    downloading.value = null
  }
}
</script>

<template>
  <DropdownMenu>
    <DropdownMenuTrigger as-child>
      <Button type="button" variant="outline" size="sm" :disabled="downloading !== null">
        <Download data-icon="inline-start" aria-hidden="true" />
        {{ t('reports.download') }}
      </Button>
    </DropdownMenuTrigger>
    <DropdownMenuContent align="end">
      <DropdownMenuItem
        v-for="type in REPORT_TYPES"
        :key="type"
        :disabled="downloading !== null"
        @select="download(type)"
      >
        {{ t(REPORT_TYPE_LABELS[type]) }}
      </DropdownMenuItem>
    </DropdownMenuContent>
  </DropdownMenu>
</template>
