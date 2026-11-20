<script setup lang="ts">
import { AlertTriangle } from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import {
  CodeBlock,
  CodeBlockActions,
  CodeBlockContent,
  CodeBlockCopyButton,
  CodeBlockHeader,
  CodeBlockLine,
  CodeBlockTitle,
} from '@/components/ui/code-block'
import {
  Trace,
  TraceCollapsible,
  TraceCollapsibleContent,
  TraceCollapsibleTrigger,
  TraceIcon,
  TraceLine,
  TraceTitle,
} from '@/components/ui/trace'
import { useTidecheckI18n } from '@/i18n'
import type { AiStackTraceInfo } from '@/lib/ai/types'

const { stackTrace } = defineProps<{
  stackTrace: AiStackTraceInfo
}>()

const { t } = useTidecheckI18n()
const open = shallowRef(true)

const copyText = computed(() =>
  [stackTrace.title, stackTrace.message, ...stackTrace.frames].join('\n'),
)
</script>

<template>
  <Trace data-slot="ai-stack-trace">
    <TraceCollapsible v-model:open="open">
      <TraceCollapsibleTrigger>
        <TraceLine status="error">
          <TraceIcon>
            <AlertTriangle />
          </TraceIcon>
          <TraceTitle>{{ t('aiChat.stackTraceTitle') }}: {{ stackTrace.title }}</TraceTitle>
        </TraceLine>
      </TraceCollapsibleTrigger>

      <TraceCollapsibleContent>
        <CodeBlock variant="destructive" size="sm">
          <CodeBlockHeader>
            <CodeBlockTitle>{{ stackTrace.message }}</CodeBlockTitle>
            <CodeBlockActions>
              <CodeBlockCopyButton :value="copyText" />
            </CodeBlockActions>
          </CodeBlockHeader>
          <CodeBlockContent :wrap="true" :line-numbers="false">
            <CodeBlockLine v-for="(frame, idx) in stackTrace.frames" :key="idx" variant="removed">
              {{ frame }}
            </CodeBlockLine>
          </CodeBlockContent>
        </CodeBlock>
      </TraceCollapsibleContent>
    </TraceCollapsible>
  </Trace>
</template>
