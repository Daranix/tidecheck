<script setup lang="ts">
import { ChevronRight, Eye, FileCode2, Folder, FolderOpen } from '@lucide/vue'
import { computed, ref } from 'vue'
import type { FileTreeFile, FileTreeNode } from '@/lib/fileTree'
import { Badge } from '@/components/ui/badge'
import { useTidecheckI18n } from '@/i18n'
import { formatCount, severityBadgeClass, severityBreakdown } from '@/lib/analysisInsights'
import { cn } from '@/lib/utils'

const props = defineProps<{
  node: FileTreeNode
  depth: number
  forceExpand: boolean
  activePath?: string | null
}>()

const emit = defineEmits<{
  open: [file: FileTreeFile]
}>()

const { t } = useTidecheckI18n()
const open = ref(false)
const expanded = computed(() => props.forceExpand || open.value)
const indent = computed(() => `${8 + props.depth * 14}px`)
const hasFindings = computed(
  () => props.node.type === 'file' && severityBreakdown(props.node.file.findingCounts).length > 0,
)
const isActive = computed(
  () => props.node.type === 'file' && props.activePath === props.node.path,
)

function openFile(): void {
  if (props.node.type === 'file' && hasFindings.value) {
    emit('open', props.node)
  }
}
</script>

<template>
  <li v-if="node.type === 'directory'" :data-testid="`file-tree-dir-${node.path}`">
    <button
      type="button"
      class="flex w-full items-center gap-1.5 rounded-md py-1 pe-2 text-start text-xs hover:bg-muted/60"
      :style="{ paddingInlineStart: indent }"
      :aria-expanded="expanded"
      :data-testid="`file-tree-toggle-${node.path}`"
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
      <span class="shrink-0 tabular-nums text-muted-foreground">{{ formatCount(node.fileCount) }}</span>
      <span class="ms-auto flex shrink-0 flex-wrap items-center justify-end gap-1">
        <Badge
          v-for="slice in severityBreakdown(node.findingCounts)"
          :key="slice.severity"
          as="span"
          variant="outline"
          :class="cn('text-[10px]', severityBadgeClass(slice.severity))"
          :title="t(`severity.${slice.severity}`)"
        >
          {{ slice.count }}
        </Badge>
      </span>
    </button>

    <ul v-if="expanded" class="flex flex-col">
      <CodeFileTreeNode
        v-for="child in node.children"
        :key="child.path"
        :node="child"
        :depth="depth + 1"
        :force-expand="forceExpand"
        :active-path="activePath"
        @open="emit('open', $event)"
      />
    </ul>
  </li>

  <li v-else :data-testid="`file-tree-file-${node.path}`" :title="node.path">
    <component
      :is="hasFindings ? 'button' : 'div'"
      :type="hasFindings ? 'button' : undefined"
      class="flex w-full items-center gap-1.5 rounded-md py-1 pe-2 text-start text-xs"
      :class="[
        hasFindings ? 'cursor-pointer hover:bg-muted/60 focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-ring' : 'cursor-default',
        isActive && 'bg-primary/10 ring-1 ring-primary/40 ring-inset',
      ]"
      :style="{ paddingInlineStart: `calc(${indent} + 18px)` }"
      :aria-label="hasFindings ? t('codeRepositories.openFileSource', { path: node.path }) : undefined"
      :aria-current="isActive ? 'true' : undefined"
      :data-testid="hasFindings ? `file-tree-open-${node.path}` : undefined"
      @click="openFile"
    >
      <FileCode2 class="size-3.5 shrink-0 text-muted-foreground" aria-hidden="true" />
      <span
        class="min-w-0 truncate font-mono"
        :class="isActive ? 'font-medium text-primary' : hasFindings ? 'text-foreground' : 'text-muted-foreground'"
      >
        {{ node.name }}
      </span>
      <Badge variant="outline" class="shrink-0 font-mono text-[10px]">{{ node.file.language }}</Badge>
      <span class="ms-auto flex shrink-0 items-center gap-2">
        <span class="tabular-nums text-muted-foreground">{{ formatCount(node.file.lines) }}</span>
        <span class="flex items-center gap-1">
          <Badge
            v-for="slice in severityBreakdown(node.file.findingCounts)"
            :key="slice.severity"
            variant="outline"
            :class="cn('text-[10px]', severityBadgeClass(slice.severity))"
            :title="t(`severity.${slice.severity}`)"
          >
            {{ slice.count }}
          </Badge>
          <span
            v-if="severityBreakdown(node.file.findingCounts).length === 0"
            class="text-muted-foreground"
          >
            {{ t('common.noValue') }}
          </span>
        </span>
        <Eye
          v-if="hasFindings"
          class="size-3.5 text-primary"
          :title="t('codeRepositories.openFileSource', { path: node.path })"
          aria-hidden="true"
        />
      </span>
    </component>
  </li>
</template>
