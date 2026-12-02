<script setup lang="ts">
import {
  AlertCircle,
  Code2,
  History,
  Pencil,
  Plus,
  Trash2,
} from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import { storeToRefs } from 'pinia'
import { RouterLink } from 'vue-router'
import { toast } from 'vue-sonner'
import type { CodeRepositoryView } from '@/api/types'
import CodeAnalysisHistorySheet from '@/components/codeRepositories/CodeAnalysisHistorySheet.vue'
import CodeRepositoryFormSheet from '@/components/codeRepositories/CodeRepositoryFormSheet.vue'
import PageHeader from '@/components/PageHeader.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import SortableTableHead from '@/components/shared/SortableTableHead.vue'
import TablePagination from '@/components/shared/TablePagination.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import {
  Empty,
  EmptyContent,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { Spinner } from '@/components/ui/spinner'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useListData } from '@/composables/useListData'
import { useListQuery } from '@/composables/useListQuery'
import { usePagination } from '@/composables/usePagination'
import { useTidecheckI18n } from '@/i18n'
import { severityBadgeClass, severityBreakdown } from '@/lib/analysisInsights'
import { cn } from '@/lib/utils'
import { useCodeRepositoriesStore } from '@/stores/codeRepositories'

type CodeRepositorySort = 'name' | 'branch' | 'url' | 'credential' | 'created'
const CODE_REPOSITORY_SORTS: readonly CodeRepositorySort[] = [
  'name',
  'branch',
  'url',
  'credential',
  'created',
]

const codeRepositories = useCodeRepositoriesStore()
const { t } = useTidecheckI18n()

const formOpen = shallowRef(false)
const editingRepository = shallowRef<CodeRepositoryView | null>(null)
const analysisHistoryOpen = shallowRef(false)
const historyTarget = shallowRef<CodeRepositoryView | null>(null)
const analysisStartingId = shallowRef<number | null>(null)
const deleteDialogOpen = shallowRef(false)
const deleteTarget = shallowRef<CodeRepositoryView | null>(null)
const deleting = shallowRef(false)

const listQuery = useListQuery({
  sorts: CODE_REPOSITORY_SORTS,
  defaultSort: 'name',
  defaultDir: 'asc',
  directionFor: (column) => (column === 'created' ? 'desc' : 'asc'),
})
const { sortBy, sortDir, page, pageSize } = listQuery

const codeRepositoriesState = storeToRefs(codeRepositories)
const { data, pending, error } = useListData(
  listQuery,
  {
    pageData: codeRepositoriesState.pageData,
    loading: codeRepositoriesState.loading,
    status: codeRepositoriesState.status,
    error: codeRepositoriesState.error,
    refresh: codeRepositories.refresh,
    clear: codeRepositories.clear,
  },
  {
    load: (params) => codeRepositories.loadWithQuery(params),
    initial: () => [codeRepositories.load()],
  },
)

function compareRepositories(
  a: CodeRepositoryView,
  b: CodeRepositoryView,
  col: CodeRepositorySort,
): number {
  switch (col) {
    case 'name':
      return a.name.localeCompare(b.name)
    case 'branch':
      return a.branch.localeCompare(b.branch)
    case 'url':
      return a.gitUrl.localeCompare(b.gitUrl)
    case 'credential':
      return (a.credentialFingerprint ?? '').localeCompare(b.credentialFingerprint ?? '')
    case 'created':
      return a.createdAt.localeCompare(b.createdAt)
  }
}

const sortedRepositories = computed(() => {
  const dir = sortDir.value === 'asc' ? 1 : -1
  return [...codeRepositories.items].sort((a, b) => {
    const diff = compareRepositories(a, b, sortBy.value)
    if (diff !== 0) return diff * dir
    return a.name.localeCompare(b.name) || a.id - b.id
  })
})

const { totalItems, totalPages, paginatedItems } = usePagination(
  sortedRepositories,
  100,
  computed(() => data.value.totalItems),
  { page, pageSize },
)

function toggleSort(column: CodeRepositorySort): void {
  listQuery.setSort(column)
}

function onPageChange(nextPage: number): void {
  listQuery.setPage(nextPage)
}

function openCreate(): void {
  editingRepository.value = null
  formOpen.value = true
}

function openEdit(repository: CodeRepositoryView): void {
  editingRepository.value = repository
  formOpen.value = true
}

function openHistory(repository: CodeRepositoryView): void {
  historyTarget.value = repository
  analysisHistoryOpen.value = true
}

async function analyze(repository: CodeRepositoryView): Promise<void> {
  analysisStartingId.value = repository.id
  try {
    await codeRepositories.runCodeAnalysis(repository.id)
    toast.success(t('codeRepositories.codeAnalysisStarted'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('codeRepositories.analyzeCode'))
  } finally {
    analysisStartingId.value = null
  }
}

function askDelete(repository: CodeRepositoryView): void {
  deleteTarget.value = repository
  deleteDialogOpen.value = true
}

async function confirmDelete(): Promise<void> {
  if (!deleteTarget.value) return
  deleting.value = true
  try {
    await codeRepositories.remove(deleteTarget.value.id)
    toast.success(t('codeRepositories.removed'))
    deleteDialogOpen.value = false
    deleteTarget.value = null
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('codeRepositories.deleteTitle'))
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader :title="t('codeRepositories.title')" :description="t('codeRepositories.description')">
      <template #actions>
        <Button type="button" data-testid="add-code-repository" @click="openCreate">
          <Plus data-icon="inline-start" aria-hidden="true" />
          {{ t('codeRepositories.add') }}
        </Button>
      </template>
    </PageHeader>

    <Alert v-if="error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ error }}</AlertDescription>
    </Alert>

    <Card v-if="pending && !data.items.length">
      <TableSkeleton :rows="4" :columns="7" />
    </Card>

    <DataTableContainer v-else-if="data.items.length" :aria-label="t('codeRepositories.title')">
      <Table>
        <TableHeader>
          <TableRow>
            <SortableTableHead
              :label="t('codeRepositories.name')"
              :active="sortBy === 'name'"
              :direction="sortDir"
              @sort="toggleSort('name')"
            />
            <SortableTableHead
              :label="t('codeRepositories.gitUrl')"
              :active="sortBy === 'url'"
              :direction="sortDir"
              @sort="toggleSort('url')"
            />
            <SortableTableHead
              :label="t('codeRepositories.branch')"
              :active="sortBy === 'branch'"
              :direction="sortDir"
              @sort="toggleSort('branch')"
            />
            <SortableTableHead
              :label="t('codeRepositories.credential')"
              :active="sortBy === 'credential'"
              :direction="sortDir"
              @sort="toggleSort('credential')"
            />
            <TableHead>{{ t('codeRepositories.vulnerabilities') }}</TableHead>
            <SortableTableHead
              :label="t('codeRepositories.created')"
              :active="sortBy === 'created'"
              :direction="sortDir"
              @sort="toggleSort('created')"
            />
            <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          <TableRow v-for="repository in paginatedItems" :key="repository.id">
            <TableCell class="font-medium text-foreground">
              <RouterLink
                :to="{ name: 'code-repository-detail', params: { id: repository.id } }"
                :data-testid="`code-repository-${repository.id}`"
                class="cursor-pointer text-left hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
              >
                {{ repository.name }}
              </RouterLink>
            </TableCell>
            <TableCell
              class="max-w-64 truncate font-mono text-xs text-muted-foreground"
              :title="repository.gitUrl"
            >
              {{ repository.gitUrl }}
            </TableCell>
            <TableCell>
              <Badge variant="outline" class="font-mono">{{ repository.branch }}</Badge>
            </TableCell>
            <TableCell>
              <Badge
                v-if="repository.credentialFingerprint"
                variant="outline"
                :title="repository.credentialFingerprint"
                class="font-mono text-xs"
              >
                {{ repository.credentialFingerprint.slice(0, 12) }}
              </Badge>
              <span v-else class="text-xs text-muted-foreground">
                {{ t('registries.anonymous') }}
              </span>
            </TableCell>
            <TableCell :data-testid="`code-repository-vulnerabilities-${repository.id}`">
              <div v-if="repository.latestAnalysis" class="flex flex-wrap items-center gap-1">
                <Badge
                  v-for="slice in severityBreakdown(repository.latestAnalysis.severityCounts)"
                  :key="slice.severity"
                  variant="outline"
                  :class="cn('text-xs', severityBadgeClass(slice.severity))"
                  :title="t(`severity.${slice.severity}`)"
                >
                  {{ slice.count }}
                </Badge>
                <span
                  v-if="repository.latestAnalysis.totalFindings === 0"
                  class="text-xs text-muted-foreground"
                >
                  0
                </span>
              </div>
              <span v-else class="text-xs text-muted-foreground">{{ t('common.noValue') }}</span>
            </TableCell>
            <TableCell class="text-xs">
              <TimestampCell :value="repository.createdAt" mode="relative" />
            </TableCell>
            <TableCell class="text-right">
              <div class="flex justify-end gap-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="analysisStartingId === repository.id"
                  @click.stop="analyze(repository)"
                >
                  <Spinner v-if="analysisStartingId === repository.id" data-icon="inline-start" />
                  <Code2 v-else data-icon="inline-start" aria-hidden="true" />
                  {{ t('codeRepositories.analyzeCode') }}
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  :aria-label="t('codeRepositories.codeAnalysisHistoryTitle')"
                  :title="t('codeRepositories.codeAnalysisHistoryTitle')"
                  @click.stop="openHistory(repository)"
                >
                  <History aria-hidden="true" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  :aria-label="t('codeRepositories.edit')"
                  :title="t('codeRepositories.edit')"
                  @click.stop="openEdit(repository)"
                >
                  <Pencil aria-hidden="true" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  class="text-destructive hover:text-destructive"
                  :aria-label="t('common.remove')"
                  :title="t('common.remove')"
                  @click.stop="askDelete(repository)"
                >
                  <Trash2 aria-hidden="true" />
                </Button>
              </div>
            </TableCell>
          </TableRow>
        </TableBody>
      </Table>
    </DataTableContainer>

    <TablePagination
      v-if="data.items.length"
      :page="page"
      v-model:page-size="pageSize"
      :total-items="totalItems"
      :total-pages="totalPages"
      @update:page="onPageChange"
    />

    <Empty v-else-if="!pending" class="border border-dashed border-border bg-card py-12">
      <EmptyHeader>
        <EmptyMedia variant="icon">
          <Code2 aria-hidden="true" />
        </EmptyMedia>
        <EmptyTitle>{{ t('codeRepositories.empty') }}</EmptyTitle>
      </EmptyHeader>
      <EmptyContent>
        <Button type="button" @click="openCreate">
          <Plus data-icon="inline-start" aria-hidden="true" />
          {{ t('codeRepositories.add') }}
        </Button>
      </EmptyContent>
    </Empty>

    <CodeRepositoryFormSheet v-model:open="formOpen" :repository="editingRepository" />
    <CodeAnalysisHistorySheet
      v-if="historyTarget"
      v-model:open="analysisHistoryOpen"
      :code-repository-id="historyTarget.id"
      :finding-id="null"
    />
    <ConfirmDeleteDialog
      v-model:open="deleteDialogOpen"
      :title="t('codeRepositories.deleteTitle')"
      :description="t('codeRepositories.deleteDescription', { name: deleteTarget?.name ?? '' })"
      :pending="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>
