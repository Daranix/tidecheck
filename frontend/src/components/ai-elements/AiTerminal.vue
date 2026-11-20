<script setup lang="ts">
import { Terminal as TerminalIcon } from '@lucide/vue'
import { computed } from 'vue'
import { Badge } from '@/components/ui/badge'
import {
  CodeBlock,
  CodeBlockActions,
  CodeBlockContent,
  CodeBlockCopyButton,
  CodeBlockHeader,
  CodeBlockLine,
  CodeBlockTitle,
} from '@/components/ui/code-block'
import { useTidecheckI18n } from '@/i18n'
import type { AiTerminalEntry } from '@/lib/ai/types'

const { terminal } = defineProps<{
  terminal: AiTerminalEntry
}>()

const { t } = useTidecheckI18n()

const lines = computed(() => {
  const raw = terminal.content.trim()
  if (!raw) return [terminal.command, t('images.logsEmpty')]
  return [terminal.command, ...raw.split(/\r?\n/)]
})

const copyValue = computed(() => lines.value.join('\n'))

const statusVariant = computed<'secondary' | 'outline' | 'destructive'>(() => {
  if (terminal.status === 'FAILED') return 'destructive'
  if (terminal.status === 'COMPLETED') return 'secondary'
  return 'outline'
})
</script>

<template>
  <CodeBlock
    data-slot="ai-terminal"
    :variant="terminal.status === 'FAILED' ? 'destructive' : 'default'"
    size="sm"
  >
    <CodeBlockHeader class="justify-between border-b border-border/60 pb-2">
      <div class="flex min-w-0 items-center gap-2">
        <TerminalIcon class="size-3.5 shrink-0 text-primary" aria-hidden="true" />
        <CodeBlockTitle>{{ terminal.title || t('aiChat.terminalTitle') }}</CodeBlockTitle>
      </div>
      <div class="flex items-center gap-2">
        <Badge :variant="statusVariant" class="font-mono text-[10px]">
          {{ !terminal.finished ? t('aiChat.terminalLive') : t(`jobStatus.${terminal.status}`) }}
        </Badge>
        <CodeBlockActions class="static opacity-100">
          <CodeBlockCopyButton :value="copyValue" />
        </CodeBlockActions>
      </div>
    </CodeBlockHeader>

    <CodeBlockContent :wrap="true" :line-numbers="true" class="max-h-56">
      <CodeBlockLine
        v-for="(line, index) in lines"
        :key="index"
        :variant="index === 0 ? 'highlighted' : 'default'"
      >
        {{ line }}
      </CodeBlockLine>
    </CodeBlockContent>
  </CodeBlock>
</template>
