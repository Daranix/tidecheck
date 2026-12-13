import { computed } from 'vue'
import type { JobStatus, Severity } from '@/api/types'
import { useTidecheckI18n } from './index'

/** Localized labels for API enum values, keeping wire values unchanged. */
export function useDomainLabels() {
  const { t } = useTidecheckI18n()

  const severityLabels = computed<Record<Severity, string>>(() => ({
    CRITICAL: t('severity.CRITICAL'),
    HIGH: t('severity.HIGH'),
    MEDIUM: t('severity.MEDIUM'),
    LOW: t('severity.LOW'),
    INFO: t('severity.INFO'),
    UNKNOWN: t('severity.UNKNOWN'),
  }))

  const jobStatusLabels = computed<Record<JobStatus, string>>(() => ({
    QUEUED: t('jobStatus.QUEUED'),
    RUNNING: t('jobStatus.RUNNING'),
    COMPLETED: t('jobStatus.COMPLETED'),
    FAILED: t('jobStatus.FAILED'),
    CANCELLED: t('jobStatus.CANCELLED'),
  }))

  return { severityLabels, jobStatusLabels }
}
