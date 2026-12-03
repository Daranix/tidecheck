<script setup lang="ts">
import type { FileTreeFile, FileTreeNode } from '@/lib/fileTree'
import CodeFileTreeNode from './CodeFileTreeNode.vue'

withDefaults(defineProps<{
  nodes: FileTreeNode[]
  forceExpand?: boolean
  activePath?: string | null
}>(), {
  forceExpand: false,
  activePath: null,
})

const emit = defineEmits<{
  open: [file: FileTreeFile]
}>()
</script>

<template>
  <ul v-if="nodes.length > 0" class="flex flex-col gap-0.5" data-testid="code-file-tree">
    <CodeFileTreeNode
      v-for="node in nodes"
      :key="node.path"
      :node="node"
      :depth="0"
      :force-expand="forceExpand"
      :active-path="activePath"
      @open="emit('open', $event)"
    />
  </ul>
</template>
