<script setup lang="ts">
import { CheckCircle2, FlaskConical, XCircle } from '@lucide/vue'
import { computed } from 'vue'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import {
  Trace,
  TraceDescription,
  TraceIcon,
  TraceLine,
  TraceTitle,
} from '@/components/ui/trace'
import { useTidecheckI18n } from '@/i18n'
import type { AiTestResultSuite } from '@/lib/ai/types'

const { suite } = defineProps<{
  suite: AiTestResultSuite
}>()

const { t } = useTidecheckI18n()

const passedCount = computed(() => suite.checks.filter((c) => c.passed).length)
const failedCount = computed(() => suite.checks.filter((c) => !c.passed).length)
</script>

<template>
  <Card data-slot="ai-test-results" class="gap-3 py-3">
    <CardHeader class="px-4 py-0">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex min-w-0 items-center gap-2">
          <FlaskConical class="size-4 shrink-0 text-primary" aria-hidden="true" />
          <CardTitle class="truncate text-xs font-medium">
            {{ t('aiChat.testResultsTitle') }} · {{ suite.imageReference }} (#{{ suite.jobId }})
          </CardTitle>
        </div>
        <div class="flex items-center gap-1.5">
          <Badge variant="secondary" class="font-mono text-[10px]">
            {{ t('aiChat.testsPassed', { count: passedCount }) }}
          </Badge>
          <Badge v-if="failedCount > 0" variant="destructive" class="font-mono text-[10px]">
            {{ t('aiChat.testsFailed', { count: failedCount }) }}
          </Badge>
        </div>
      </div>
    </CardHeader>

    <CardContent class="px-4 py-0">
      <Trace>
        <div v-for="check in suite.checks" :key="check.name" class="flex flex-col gap-0.5">
          <TraceLine :status="check.passed ? undefined : 'error'">
            <TraceIcon>
              <CheckCircle2 v-if="check.passed" class="text-primary" />
              <XCircle v-else />
            </TraceIcon>
            <TraceTitle class="font-mono text-xs">{{ check.scanner }} · {{ check.name }}</TraceTitle>
            <TraceDescription v-if="check.severitySummary" class="font-mono text-[11px]">
              {{ check.severitySummary }}
            </TraceDescription>
          </TraceLine>
          <p class="pl-6 text-xs text-muted-foreground">
            {{ check.message }}
          </p>
        </div>
      </Trace>
    </CardContent>
  </Card>
</template>
