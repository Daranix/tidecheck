<script setup lang="ts">
import { FolderTree } from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { CodeBlock, CodeBlockContent } from '@/components/ui/code-block'
import { useTidecheckI18n } from '@/i18n'
import type { AiFileTreeNode as AiFileTreeNodeType } from '@/lib/ai/types'
import AiFileTreeNode from './AiFileTreeNode.vue'

const { nodes } = defineProps<{
  nodes: AiFileTreeNodeType[]
}>()

const { t } = useTidecheckI18n()
const selectedNode = shallowRef<AiFileTreeNodeType | null>(null)

const activePreview = computed(() => selectedNode.value?.content ?? null)

function handleSelect(node: AiFileTreeNodeType): void {
  selectedNode.value = selectedNode.value?.id === node.id ? null : node
}
</script>

<template>
  <Card v-if="nodes.length > 0" data-slot="ai-file-tree" class="gap-3 py-3">
    <CardHeader class="px-4 py-0">
      <div class="flex items-center gap-2">
        <FolderTree class="size-4 text-primary" aria-hidden="true" />
        <CardTitle class="text-xs font-medium">{{ t('aiChat.fileTreeTitle') }}</CardTitle>
      </div>
    </CardHeader>

    <CardContent class="flex flex-col gap-3 px-4 py-0">
      <div class="flex flex-col gap-0.5 border border-border bg-background/60 p-1.5">
        <AiFileTreeNode
          v-for="node in nodes"
          :key="node.id"
          :node="node"
          :selected-id="selectedNode?.id ?? null"
          @select="handleSelect"
        />
      </div>

      <CodeBlock v-if="activePreview" size="sm">
        <CodeBlockContent :wrap="true">{{ activePreview }}</CodeBlockContent>
      </CodeBlock>
    </CardContent>
  </Card>
</template>
