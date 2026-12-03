<script setup lang="ts">
import { ChevronRight, FileCode2, Folder, FolderOpen } from '@lucide/vue'
import { computed, ref, watch } from 'vue'
import type { ScanFileNode } from '@/lib/scanFileTree'
import { Badge } from '@/components/ui/badge'
import { useTidecheckI18n } from '@/i18n'
import { formatCount, severityBadgeClass, severityBreakdown } from '@/lib/analysisInsights'
import { cn } from '@/lib/utils'

const props = defineProps<{
  node: ScanFileNode
  depth: number
  activePath: string
}>()

const emit = defineEmits<{
  select: [path: string]
}>()

const { t } = useTidecheckI18n()
const open = ref(false)
const holdsActive = computed(
  () =>
    props.node.type === 'directory'
    && (props.activePath === props.node.path || props.activePath.startsWith(`${props.node.path}/`)),
)
const expanded = computed(() => open.value || holdsActive.value)
const indent = computed(() => `${8 + props.depth * 14}px`)
const active = computed(() => props.node.type === 'file' && props.node.path === props.activePath)

watch(
  () => props.activePath,
  () => {
    if (holdsActive.value) open.value = true
  },
  { immediate: true },
)
</script>

<template>
  <li v-if="node.type === 'directory'" :data-testid="`scan-file-dir-${node.path}`">
    <button
      type="button"
      class="flex w-full items-center gap-1.5 rounded-md py-1 pe-2 text-start text-xs hover:bg-muted/60"
      :style="{ paddingInlineStart: indent }"
      :aria-expanded="expanded"
      :data-testid="`scan-file-toggle-${node.path}`"
      @click="open = !open"
    >
      <ChevronRight
        class="size-3.5 shrink-0 text-muted-foreground transition-transform"
        :class="expanded && 'rotate-90'"
        aria-hidden="true"
      />
      <FolderOpen v-if="expanded" class="size-3.5 shrink-0 text-muted-foreground" aria-hidden="true" />
      <Folder v-else class="size-3.5 shrink-0 text-muted-foreground" aria-hidden="true" />
      <span class="truncate font-medium text-foreground">{{ node.name }}</span>
      <span class="ms-auto shrink-0 tabular-nums text-muted-foreground">
        {{ formatCount(node.findingCount) }}
      </span>
    </button>

    <ul v-if="expanded" class="flex flex-col">
      <ScanFileTreeNode
        v-for="child in node.children"
        :key="child.path"
        :node="child"
        :depth="depth + 1"
        :active-path="activePath"
        @select="emit('select', $event)"
      />
    </ul>
  </li>

  <li v-else :data-testid="`scan-file-${node.path}`">
    <button
      type="button"
      class="flex w-full items-center gap-1.5 rounded-md py-1 pe-2 text-start text-xs"
      :class="active ? 'bg-muted text-foreground' : 'hover:bg-muted/60'"
      :style="{ paddingInlineStart: `calc(${indent} + 18px)` }"
      :aria-current="active ? 'page' : undefined"
      :data-testid="`scan-file-open-${node.path}`"
      @click="emit('select', node.path)"
    >
      <FileCode2 class="size-3.5 shrink-0 text-muted-foreground" aria-hidden="true" />
      <span class="min-w-0 truncate font-mono text-foreground">{{ node.name }}</span>
      <span class="ms-auto flex shrink-0 items-center gap-1">
        <Badge
          v-for="slice in severityBreakdown(node.severityCounts)"
          :key="slice.severity"
          variant="outline"
          :class="cn('text-[10px]', severityBadgeClass(slice.severity))"
          :title="t(`severity.${slice.severity}`)"
        >
          {{ slice.count }}
        </Badge>
      </span>
    </button>
  </li>
</template>
