<script setup lang="ts">
import { computed } from 'vue'
import type { CodeAnalysisFindingView } from '@/api/types'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import {
  CodeBlock,
  CodeBlockContent,
  CodeBlockLine,
  CodeBlockToken,
  useHighlightedCode,
} from '@/components/ui/code-block'
import {
  HoverCard,
  HoverCardContent,
  HoverCardTrigger,
} from '@/components/ui/hover-card'
import { useTidecheckI18n } from '@/i18n'
import { severityMarkClass } from '@/lib/analysisInsights'
import { snippetLanguage } from '@/lib/codeSnippet'
import { cn } from '@/lib/utils'

const props = defineProps<{
  finding: CodeAnalysisFindingView
}>()

const { t } = useTidecheckI18n()

const snippetLines = useHighlightedCode(
  () => props.finding.codeSnippet ?? '',
  () => snippetLanguage(props.finding.filePath),
)

const mark = computed(() => severityMarkClass(props.finding.severity))
const lineRange = computed(() =>
  t('codeRepositories.findingsLinesRange', {
    startLine: props.finding.startLine,
    endLine: props.finding.endLine,
  }),
)
</script>

<template>
  <HoverCard :open-delay="120" :close-delay="80">
    <HoverCardTrigger as-child>
      <div
        class="flex flex-col gap-1.5 rounded-lg outline-none"
        :data-testid="`finding-card-${finding.id}`"
      >
        <div class="flex flex-wrap items-center gap-2">
          <SeverityBadge :severity="finding.severity" />
          <code
            class="min-w-0 truncate font-mono text-[11px] font-medium text-foreground"
            :title="finding.ruleId"
            :data-testid="`finding-rule-${finding.id}`"
          >
            {{ finding.ruleId }}
          </code>
          <span class="ms-auto shrink-0 font-mono text-[11px] text-muted-foreground">
            {{ lineRange }}
          </span>
        </div>

        <CodeBlock
          v-if="finding.codeSnippet"
          size="sm"
          :data-testid="`finding-snippet-${finding.id}`"
        >
          <CodeBlockContent :line-numbers="true" :start-line="finding.startLine" wrap>
            <CodeBlockLine
              v-for="(line, index) in snippetLines"
              :key="index"
              :class="cn('border-s-2', mark)"
            >
              <CodeBlockToken
                v-for="(token, tokenIndex) in line"
                :key="tokenIndex"
                :token="token"
              />
            </CodeBlockLine>
          </CodeBlockContent>
        </CodeBlock>
        <p v-else class="text-[11px] text-muted-foreground">
          {{ t('codeRepositories.findingsSnippetUnavailable') }}
        </p>

        <p class="line-clamp-1 text-xs text-muted-foreground">{{ finding.message }}</p>
      </div>
    </HoverCardTrigger>

    <HoverCardContent
      align="start"
      :side-offset="6"
      :collision-padding="16"
      class="w-[min(22rem,calc(100vw-2rem))] max-w-[min(22rem,calc(100vw-2rem))] p-3"
    >
      <div class="flex max-h-[min(22rem,70vh)] flex-col gap-2 overflow-y-auto">
        <div class="flex items-start gap-2">
          <SeverityBadge :severity="finding.severity" />
          <code class="min-w-0 flex-1 break-all font-mono text-[11px] text-foreground">
            {{ finding.ruleId }}
          </code>
        </div>
        <p
          class="whitespace-pre-wrap break-words text-sm leading-relaxed text-foreground"
          :data-testid="`finding-description-${finding.id}`"
        >
          {{ finding.message }}
        </p>
        <p class="break-all font-mono text-[11px] text-muted-foreground">
          {{ finding.filePath }} · {{ lineRange }}
        </p>
      </div>
    </HoverCardContent>
  </HoverCard>
</template>
