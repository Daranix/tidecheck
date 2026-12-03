<script setup lang="ts">
import { ArrowUpRight, FileCode2 } from '@lucide/vue'
import type { RouteLocationRaw } from 'vue-router'
import { RouterLink } from 'vue-router'
import type { FindingFileGroup } from '@/lib/findingGroups'
import CodeFindingHunk from '@/components/codeRepositories/CodeFindingHunk.vue'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardHeader } from '@/components/ui/card'
import { useTidecheckI18n } from '@/i18n'
import { severityBadgeClass, severityBreakdown } from '@/lib/analysisInsights'
import { cn } from '@/lib/utils'

defineProps<{
  group: FindingFileGroup
  fileTo?: RouteLocationRaw
}>()

const { t } = useTidecheckI18n()
</script>

<template>
  <Card :data-testid="`finding-file-${group.filePath}`">
    <CardHeader class="flex flex-row flex-wrap items-center justify-between gap-2 space-y-0">
      <div class="flex min-w-0 items-center gap-2">
        <FileCode2 class="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
        <code class="min-w-0 truncate font-mono text-xs font-medium text-foreground" :title="group.filePath">
          {{ group.filePath }}
        </code>
        <RouterLink
          v-if="fileTo"
          :to="fileTo"
          class="inline-flex shrink-0 items-center gap-1 rounded-md px-1.5 py-0.5 text-[11px] font-medium text-muted-foreground hover:bg-muted hover:text-foreground"
          :aria-label="t('codeRepositories.openFileSource', { path: group.filePath })"
          :data-testid="`finding-file-open-${group.filePath}`"
        >
          {{ t('codeRepositories.viewFile') }}
          <ArrowUpRight class="size-3" aria-hidden="true" />
        </RouterLink>
      </div>
      <div class="flex shrink-0 flex-wrap items-center justify-end gap-1.5">
        <Badge
          v-for="slice in severityBreakdown(group.severityCounts)"
          :key="slice.severity"
          variant="outline"
          :class="cn('font-medium', severityBadgeClass(slice.severity))"
          :title="t(`severity.${slice.severity}`)"
        >
          {{ slice.count }}
        </Badge>
      </div>
    </CardHeader>
    <CardContent class="flex flex-col gap-4">
      <CodeFindingHunk
        v-for="finding in group.findings"
        :key="finding.id"
        :finding="finding"
      />
    </CardContent>
  </Card>
</template>
