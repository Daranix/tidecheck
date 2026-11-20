<script setup lang="ts">
import { CheckCircle2, CircleAlert, Wrench } from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import { Badge } from '@/components/ui/badge'
import {
  CodeBlock,
  CodeBlockActions,
  CodeBlockContent,
  CodeBlockCopyButton,
  CodeBlockHeader,
  CodeBlockTitle,
} from '@/components/ui/code-block'
import { Spinner } from '@/components/ui/spinner'
import {
  Trace,
  TraceCollapsible,
  TraceCollapsibleContent,
  TraceCollapsibleTrigger,
  TraceDescription,
  TraceIcon,
  TraceLine,
  TraceTitle,
} from '@/components/ui/trace'
import { useTidecheckI18n } from '@/i18n'

const {
  toolName,
  state,
  input,
  output,
  errorText,
} = defineProps<{
  toolName: string
  state: string
  input?: unknown
  output?: unknown
  errorText?: string
}>()

const { t } = useTidecheckI18n()
const open = shallowRef(state === 'output-error')

const isRunning = computed(() => state === 'input-streaming' || state === 'input-available')
const isError = computed(() => state === 'output-error' || state === 'output-denied')

const formattedInput = computed(() => {
  try {
    return JSON.stringify(input ?? {}, null, 2)
  } catch {
    return String(input ?? '')
  }
})

const formattedOutput = computed(() => {
  if (errorText) return errorText
  if (output === undefined) return ''
  try {
    return JSON.stringify(output, null, 2)
  } catch {
    return String(output)
  }
})
</script>

<template>
  <Trace data-slot="ai-tool">
    <TraceCollapsible v-model:open="open">
      <TraceCollapsibleTrigger>
        <TraceLine :status="isError ? 'error' : isRunning ? 'running' : undefined">
          <TraceIcon>
            <Spinner v-if="isRunning" class="size-3.5" />
            <CircleAlert v-else-if="isError" />
            <CheckCircle2 v-else-if="state === 'output-available'" class="text-primary" />
            <Wrench v-else />
          </TraceIcon>
          <TraceTitle class="font-mono text-xs">{{ t('aiChat.toolTitle') }}: {{ toolName }}</TraceTitle>
          <TraceDescription>
            <Badge :variant="isError ? 'destructive' : 'secondary'" class="font-mono text-[10px]">
              {{ state }}
            </Badge>
          </TraceDescription>
        </TraceLine>
      </TraceCollapsibleTrigger>

      <TraceCollapsibleContent>
        <div class="flex flex-col gap-2">
          <CodeBlock size="sm">
            <CodeBlockHeader>
              <CodeBlockTitle>{{ t('aiChat.toolInput') }}</CodeBlockTitle>
              <CodeBlockActions>
                <CodeBlockCopyButton :value="formattedInput" />
              </CodeBlockActions>
            </CodeBlockHeader>
            <CodeBlockContent :wrap="true" class="max-h-40">{{ formattedInput }}</CodeBlockContent>
          </CodeBlock>

          <CodeBlock
            v-if="formattedOutput"
            size="sm"
            :variant="isError ? 'destructive' : 'default'"
          >
            <CodeBlockHeader>
              <CodeBlockTitle>{{ t('aiChat.toolOutput') }}</CodeBlockTitle>
              <CodeBlockActions>
                <CodeBlockCopyButton :value="formattedOutput" />
              </CodeBlockActions>
            </CodeBlockHeader>
            <CodeBlockContent :wrap="true" class="max-h-48">{{ formattedOutput }}</CodeBlockContent>
          </CodeBlock>
        </div>
      </TraceCollapsibleContent>
    </TraceCollapsible>
  </Trace>
</template>
