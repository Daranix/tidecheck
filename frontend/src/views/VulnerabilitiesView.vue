<script setup lang="ts">
import { watch } from 'vue'
import { toast } from 'vue-sonner'
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
import { useDomainLabels } from '@/i18n/domain'
import { useTidecheckI18n } from '@/i18n'
import { useFindingsStore } from '@/stores/findings'
import type { FindingStatus, Severity } from '@/api/types'

const findings = useFindingsStore()
const { t } = useTidecheckI18n()
const { severityLabels, findingStatusLabels } = useDomainLabels()
const severities: Severity[] = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']
const statuses: FindingStatus[] = ['OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED']

watch(
  [() => findings.severity, () => findings.status],
  () => void findings.load(),
  { immediate: true },
)

function severityClass(severity: Severity): string {
  return {
    CRITICAL: 'bg-red-100 text-red-800',
    HIGH: 'bg-orange-100 text-orange-800',
    MEDIUM: 'bg-amber-100 text-amber-800',
    LOW: 'bg-sky-100 text-sky-800',
    INFO: 'bg-slate-100 text-slate-700',
    UNKNOWN: 'bg-slate-100 text-slate-500',
  }[severity]
}

async function changeStatus(id: number, event: Event): Promise<void> {
  const next = (event.target as HTMLSelectElement).value as FindingStatus
  try {
    await findings.setStatus(id, next)
    toast.success(t('findings.statusUpdated'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}
</script>

<template>
  <div class="p-8">
    <PageHeader
      :title="t('findings.title')"
      :description="t('findings.description')"
    />
    <p v-if="findings.error" role="alert" class="mb-4 text-sm text-red-600">{{ findings.error }}</p>

    <Card class="p-5">
      <div class="flex flex-wrap gap-4">
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('findings.severity') }}</span>
          <select v-model="findings.severity" class="rounded-md border border-slate-300 px-3 py-2 text-sm">
            <option value="">{{ t('findings.all') }}</option>
            <option v-for="severity in severities" :key="severity" :value="severity">
              {{ severityLabels[severity] }}
            </option>
          </select>
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('findings.status') }}</span>
          <select v-model="findings.status" class="rounded-md border border-slate-300 px-3 py-2 text-sm">
            <option value="">{{ t('findings.all') }}</option>
            <option v-for="status in statuses" :key="status" :value="status">
              {{ findingStatusLabels[status] }}
            </option>
          </select>
        </label>
      </div>

      <p v-if="!findings.items.length" class="mt-6 text-sm text-slate-500">
        {{ t('findings.empty') }}
      </p>
      <table v-else class="mt-6 w-full text-left text-sm">
        <thead class="text-xs uppercase text-slate-400">
          <tr>
            <th class="pb-2">{{ t('findings.vulnerability') }}</th>
            <th class="pb-2">{{ t('findings.severity') }}</th>
            <th class="pb-2">{{ t('findings.component') }}</th>
            <th class="pb-2">{{ t('findings.scanner') }}</th>
            <th class="pb-2">{{ t('findings.status') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="finding in findings.items" :key="finding.id" class="border-t border-slate-100">
            <td class="py-2 font-mono text-xs text-slate-800">{{ finding.vulnId }}</td>
            <td class="py-2">
              <span class="rounded-full px-2 py-0.5 text-xs font-medium" :class="severityClass(finding.severity)">
                {{ severityLabels[finding.severity] }}
              </span>
            </td>
            <td class="py-2 text-slate-700">{{ finding.component }} {{ finding.version ?? '' }}</td>
            <td class="py-2 text-slate-500">{{ finding.scanner }}</td>
            <td class="py-2">
              <select
                :value="finding.status"
                class="rounded-md border border-slate-300 px-2 py-1 text-xs"
                @change="changeStatus(finding.id, $event)"
              >
                <option v-for="status in statuses" :key="status" :value="status">
                  {{ findingStatusLabels[status] }}
                </option>
              </select>
            </td>
          </tr>
        </tbody>
      </table>
    </Card>
  </div>
</template>
