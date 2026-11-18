<script setup lang="ts">
import { computed } from 'vue'
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
import { useDomainLabels } from '@/i18n/domain'
import { useTidecheckI18n } from '@/i18n'
import { useDashboardStore } from '@/stores/dashboard'
import type { Severity } from '@/api/types'

const dashboard = useDashboardStore()
const { t, n, d } = useTidecheckI18n()
const { severityLabels, jobStatusLabels } = useDomainLabels()
void dashboard.load()

const metrics = computed(() => {
  const summary = dashboard.summary
  return [
    {
      id: 'images',
      label: t('dashboard.imagesTracked'),
      value: summary?.activeImages ?? 0,
      hint: t('dashboard.activeImagesHint'),
    },
    {
      id: 'findings',
      label: t('dashboard.openFindings'),
      value: summary?.openFindings ?? 0,
      hint: t('dashboard.openFindingsHint'),
    },
    {
      id: 'critical',
      label: t('dashboard.criticalFindings'),
      value: summary?.criticalOpenFindings ?? 0,
      hint: t('dashboard.criticalFindingsHint'),
    },
    {
      id: 'scans',
      label: t('dashboard.scans24h'),
      value: summary?.scansLast24Hours ?? 0,
      hint: t('dashboard.scans24hHint'),
    },
  ]
})

const severities = computed(() =>
  Object.entries(dashboard.summary?.findingsBySeverity ?? {}) as [Severity, number][],
)
</script>

<template>
  <div class="p-8">
    <PageHeader :title="t('dashboard.title')" :description="t('dashboard.description')" />
    <p v-if="dashboard.error" role="alert" class="mb-4 text-sm text-red-600">
      {{ dashboard.error }}
    </p>
    <p v-if="dashboard.loading" role="status" class="mb-4 text-sm text-slate-500">
      {{ t('common.loading') }}
    </p>

    <div class="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <Card v-for="metric in metrics" :key="metric.id" class="p-5">
        <p class="text-sm text-slate-500">{{ metric.label }}</p>
        <p class="mt-2 text-3xl font-semibold text-slate-900">{{ n(metric.value, 'integer') }}</p>
        <p class="mt-1 text-xs text-slate-400">{{ metric.hint }}</p>
      </Card>
    </div>

    <div class="mt-6 grid gap-4 lg:grid-cols-2">
      <Card class="p-5">
        <h2 class="text-sm font-semibold text-slate-900">{{ t('dashboard.findingsBySeverity') }}</h2>
        <ul v-if="severities.length" class="mt-4 flex flex-col gap-3">
          <li v-for="[severity, count] in severities" :key="severity" class="flex justify-between text-sm">
            <span class="text-slate-600">{{ severityLabels[severity] }}</span>
            <span class="font-medium text-slate-900">{{ n(count, 'integer') }}</span>
          </li>
        </ul>
        <p v-else class="mt-4 text-sm text-slate-500">{{ t('dashboard.noFindings') }}</p>
      </Card>

      <Card class="p-5">
        <h2 class="text-sm font-semibold text-slate-900">{{ t('dashboard.recentScans') }}</h2>
        <table v-if="dashboard.summary?.recentJobs.length" class="mt-4 w-full text-left text-sm">
          <thead class="text-xs uppercase text-slate-400">
            <tr>
              <th class="pb-2">{{ t('dashboard.image') }}</th>
              <th class="pb-2">{{ t('dashboard.status') }}</th>
              <th class="pb-2">{{ t('dashboard.started') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="job in dashboard.summary.recentJobs" :key="job.id" class="border-t border-slate-100">
              <td class="py-2 text-slate-700">#{{ job.imageId }}</td>
              <td class="py-2 text-slate-700">{{ jobStatusLabels[job.status] }}</td>
              <td class="py-2 text-slate-500">
                {{ job.startedAt ? d(job.startedAt, 'short') : t('common.noValue') }}
              </td>
            </tr>
          </tbody>
        </table>
        <p v-else class="mt-4 text-sm text-slate-500">{{ t('dashboard.noScans') }}</p>
      </Card>
    </div>
  </div>
</template>
