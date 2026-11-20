<script setup lang="ts">
import { ChevronRight, FileText, Folder, FolderOpen } from '@lucide/vue'
import { shallowRef } from 'vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import type { AiFileTreeNode } from '@/lib/ai/types'
import { cn } from '@/lib/utils'

const { node, selectedId = null, depth = 0 } = defineProps<{
  node: AiFileTreeNode
  selectedId?: string | null
  depth?: number
}>()

const emit = defineEmits<{
  select: [node: AiFileTreeNode]
}>()

const expanded = shallowRef(depth === 0)
</script>

<template>
  <div class="flex flex-col gap-0.5">
    <Collapsible v-if="node.type === 'folder'" v-model:open="expanded">
      <CollapsibleTrigger as-child>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          class="h-7 w-full justify-start gap-2 px-2 font-mono text-xs"
          :style="{ paddingLeft: `${depth * 14 + 8}px` }"
        >
          <ChevronRight
            :class="cn('size-3.5 transition-transform', expanded && 'rotate-90')"
            aria-hidden="true"
          />
          <FolderOpen v-if="expanded" class="size-3.5 text-primary" aria-hidden="true" />
          <Folder v-else class="size-3.5 text-muted-foreground" aria-hidden="true" />
          <span class="truncate">{{ node.name }}</span>
          <Badge v-if="node.children?.length" variant="secondary" class="ml-auto font-mono text-[10px]">
            {{ node.children.length }}
          </Badge>
        </Button>
      </CollapsibleTrigger>
      <CollapsibleContent class="flex flex-col gap-0.5">
        <AiFileTreeNode
          v-for="child in node.children ?? []"
          :key="child.id"
          :node="child"
          :selected-id="selectedId"
          :depth="depth + 1"
          @select="emit('select', $event)"
        />
      </CollapsibleContent>
    </Collapsible>

    <Button
      v-else
      type="button"
      :variant="selectedId === node.id ? 'secondary' : 'ghost'"
      size="sm"
      class="h-7 w-full justify-start gap-2 px-2 font-mono text-xs"
      :style="{ paddingLeft: `${depth * 14 + 22}px` }"
      @click="emit('select', node)"
    >
      <FileText class="size-3.5 text-muted-foreground" aria-hidden="true" />
      <span class="truncate">{{ node.name }}</span>
      <span v-if="node.meta" class="ml-auto shrink-0 text-[11px] text-muted-foreground">
        {{ node.meta }}
      </span>
    </Button>
  </div>
</template>
