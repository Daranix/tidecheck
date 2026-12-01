<script setup lang="ts">
import {
  AlertCircle,
  CheckCircle2,
  Pencil,
  Plus,
  Radar,
  RefreshCw,
  ServerCog,
  ShieldCheck,
  Trash2,
  XCircle,
} from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import { storeToRefs } from 'pinia'
import { RouterLink } from 'vue-router'
import { toast } from 'vue-sonner'
import type { RepositoryView } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import RepositoryCatalogSheet from '@/components/repositories/RepositoryCatalogSheet.vue'
import RepositoryFormSheet from '@/components/repositories/RepositoryFormSheet.vue'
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
import { filterRepositoryImages } from '@/lib/repositoryImages'
import { useImagesStore } from '@/stores/images'
import { useRepositoriesStore } from '@/stores/repositories'

type RepoSort = 'name' | 'type' | 'url' | 'images' | 'credential' | 'validation' | 'created'
const REPO_SORTS: readonly RepoSort[] = [
  'name',
  'type',
  'url',
  'images',
  'credential',
  'validation',
  'created',
]

const repositories = useRepositoriesStore()
const images = useImagesStore()
const { t } = useTidecheckI18n()

const formOpen = shallowRef(false)
const editingRepo = shallowRef<RepositoryView | null>(null)
const catalogOpen = shallowRef(false)
const catalogRepo = shallowRef<RepositoryView | null>(null)
const validatingId = shallowRef<number | null>(null)
const syncingId = shallowRef<number | null>(null)
const deleteDialogOpen = shallowRef(false)
const deleteTarget = shallowRef<RepositoryView | null>(null)
const deleting = shallowRef(false)

function relatedImageCount(repo: RepositoryView): number {
  return filterRepositoryImages(images.items, repo).length
}

const listQuery = useListQuery({
  sorts: REPO_SORTS,
  defaultSort: 'name',
  defaultDir: 'asc',
  directionFor: (column) =>
    column === 'images' || column === 'created' || column === 'validation' ? 'desc' : 'asc',
})
const { sortBy, sortDir, page, pageSize } = listQuery

const repositoriesState = storeToRefs(repositories)
const { data, pending, error } = useListData(
  listQuery,
  {
    pageData: repositoriesState.pageData,
    loading: repositoriesState.loading,
    status: repositoriesState.status,
    error: repositoriesState.error,
    refresh: repositories.refresh,
    clear: repositories.clear,
  },
  {
    load: (params) => repositories.loadWithQuery(params),
    initial: () => [repositories.loadTypes(), images.load()],
  },
)

function validationRank(repo: RepositoryView): number {
  const result = repositories.validationResults[repo.id]
  if (!result) return 0
  return result.valid ? 2 : 1
}

function compareRepositories(a: RepositoryView, b: RepositoryView, col: RepoSort): number {
  switch (col) {
    case 'name':
      return a.name.localeCompare(b.name)
    case 'type':
      return t(`repositories.types.${a.repositoryType}`).localeCompare(
        t(`repositories.types.${b.repositoryType}`),
      )
    case 'url':
      return a.url.localeCompare(b.url)
    case 'images':
      return relatedImageCount(a) - relatedImageCount(b)
    case 'credential':
      return (a.credentialFingerprint ?? '').localeCompare(b.credentialFingerprint ?? '')
    case 'validation':
      return validationRank(a) - validationRank(b)
    case 'created':
      return a.createdAt.localeCompare(b.createdAt)
  }
}

const sortedRepositories = computed(() => {
  const dir = sortDir.value === 'asc' ? 1 : -1
  return [...repositories.items].sort((a, b) => {
    const diff = compareRepositories(a, b, sortBy.value)
    if (diff !== 0) return diff * dir
    return a.name.localeCompare(b.name) || a.id - b.id
  })
})

const {
  totalItems,
  totalPages,
  paginatedItems,
} = usePagination(
  sortedRepositories,
  100,
  computed(() => data.value.totalItems),
  { page, pageSize },
)

function toggleSort(column: RepoSort): void {
  listQuery.setSort(column)
}

function onPageChange(nextPage: number): void {
  listQuery.setPage(nextPage)
}

async function syncRepo(id: number): Promise<void> {
  syncingId.value = id
  try {
    const res = await repositories.sync(id)
    await images.load()
    if (res.added > 0 || res.discovered > 0) {
      toast.success(t('repositories.syncDone', { added: res.added, discovered: res.discovered }))
    } else {
      toast.info(res.message)
    }
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('repositories.sync'))
  } finally {
    syncingId.value = null
  }
}

function openCreate(): void {
  editingRepo.value = null
  formOpen.value = true
}

function openEdit(repo: RepositoryView): void {
  editingRepo.value = repo
  formOpen.value = true
}

function openCatalog(repo: RepositoryView): void {
  catalogRepo.value = repo
  catalogOpen.value = true
}

async function validate(id: number): Promise<void> {
  validatingId.value = id
  try {
    const result = await repositories.validate(id)
    if (result.valid) {
      toast.success(result.message)
    } else {
      toast.error(result.message)
    }
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('repositories.validate'))
  } finally {
    validatingId.value = null
  }
}

function askDelete(repo: RepositoryView): void {
  deleteTarget.value = repo
  deleteDialogOpen.value = true
}

async function confirmDelete(): Promise<void> {
  if (!deleteTarget.value) return
  deleting.value = true
  try {
    await repositories.remove(deleteTarget.value.id)
    toast.success(t('repositories.removed'))
    deleteDialogOpen.value = false
    deleteTarget.value = null
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('repositories.remove'))
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader :title="t('repositories.title')" :description="t('repositories.description')">
      <template #actions>
        <Button type="button" @click="openCreate">
          <Plus data-icon="inline-start" aria-hidden="true" />
          {{ t('repositories.add') }}
        </Button>
      </template>
    </PageHeader>

    <Alert v-if="error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ error }}</AlertDescription>
    </Alert>

    <Card v-if="pending && !data.items.length">
      <TableSkeleton :rows="4" :columns="6" />
    </Card>

    <DataTableContainer
      v-else-if="data.items.length"
      :aria-label="t('repositories.title')"
    >
      <Table>
        <TableHeader>
          <TableRow>
            <SortableTableHead
              :label="t('repositories.name')"
              :active="sortBy === 'name'"
              :direction="sortDir"
              @sort="toggleSort('name')"
            />
            <SortableTableHead
              :label="t('repositories.type')"
              :active="sortBy === 'type'"
              :direction="sortDir"
              @sort="toggleSort('type')"
            />
            <SortableTableHead
              :label="t('repositories.url')"
              :active="sortBy === 'url'"
              :direction="sortDir"
              @sort="toggleSort('url')"
            />
            <SortableTableHead
              :label="t('repositories.imagesColumn')"
              :active="sortBy === 'images'"
              :direction="sortDir"
              @sort="toggleSort('images')"
            />
            <SortableTableHead
              :label="t('repositories.credentialColumn')"
              :active="sortBy === 'credential'"
              :direction="sortDir"
              @sort="toggleSort('credential')"
            />
            <SortableTableHead
              :label="t('repositories.validationStatus')"
              :active="sortBy === 'validation'"
              :direction="sortDir"
              @sort="toggleSort('validation')"
            />
            <SortableTableHead
              :label="t('repositories.created')"
              :active="sortBy === 'created'"
              :direction="sortDir"
              @sort="toggleSort('created')"
            />
            <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          <TableRow
            v-for="repo in paginatedItems"
            :key="repo.id"
          >
            <TableCell class="font-medium text-foreground">
              <RouterLink
                :to="{ name: 'repository-detail', params: { id: repo.id } }"
                class="cursor-pointer text-left hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
              >
                {{ repo.name }}
              </RouterLink>
            </TableCell>
            <TableCell>
              <Badge variant="secondary">{{ t(`repositories.types.${repo.repositoryType}`) }}</Badge>
            </TableCell>
            <TableCell
              class="max-w-56 truncate font-mono text-xs text-muted-foreground"
              :title="repo.url"
            >
              {{ repo.url }}
            </TableCell>
            <TableCell>
              <Badge variant="outline" class="font-mono tabular-nums">
                {{ relatedImageCount(repo) }}
              </Badge>
            </TableCell>
            <TableCell>
              <Badge
                v-if="repo.credentialFingerprint"
                variant="outline"
                :title="repo.credentialFingerprint"
                class="font-mono text-xs"
              >
                {{ repo.credentialFingerprint.slice(0, 12) }}
              </Badge>
              <span v-else class="text-xs text-muted-foreground">
                {{ t('repositories.anonymous') }}
              </span>
            </TableCell>
            <TableCell>
              <template v-if="repositories.validationResults[repo.id]">
                <Badge
                  v-if="repositories.validationResults[repo.id].valid"
                  variant="outline"
                  :title="repositories.validationResults[repo.id].message"
                  class="border-status-success/30 bg-status-success-bg text-status-success"
                >
                  <CheckCircle2 aria-hidden="true" />
                  {{ t('repositories.validationValid') }}
                </Badge>
                <Badge
                  v-else
                  variant="outline"
                  :title="repositories.validationResults[repo.id].message"
                  class="border-severity-critical/30 bg-severity-critical-bg text-severity-critical"
                >
                  <XCircle aria-hidden="true" />
                  {{ t('repositories.validationInvalid') }}
                </Badge>
              </template>
              <span v-else class="text-xs text-muted-foreground">
                {{ t('repositories.notValidated') }}
              </span>
            </TableCell>
            <TableCell class="text-xs">
              <TimestampCell :value="repo.createdAt" mode="relative" />
            </TableCell>
            <TableCell class="text-right">
              <div class="flex justify-end gap-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="validatingId === repo.id"
                  @click.stop="validate(repo.id)"
                >
                  <Spinner v-if="validatingId === repo.id" data-icon="inline-start" />
                  <ShieldCheck v-else data-icon="inline-start" aria-hidden="true" />
                  {{ t('repositories.validate') }}
                </Button>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="syncingId === repo.id"
                  @click.stop="syncRepo(repo.id)"
                >
                  <RefreshCw
                    data-icon="inline-start"
                    aria-hidden="true"
                    :class="syncingId === repo.id ? 'animate-spin' : ''"
                  />
                  {{ t('repositories.sync') }}
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  :aria-label="t('repositories.discover')"
                  :title="t('repositories.discover')"
                  @click.stop="openCatalog(repo)"
                >
                  <Radar aria-hidden="true" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  :aria-label="t('repositories.edit')"
                  :title="t('repositories.edit')"
                  @click.stop="openEdit(repo)"
                >
                  <Pencil aria-hidden="true" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  class="text-destructive hover:text-destructive"
                  :aria-label="t('repositories.remove')"
                  :title="t('repositories.remove')"
                  @click.stop="askDelete(repo)"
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
          <ServerCog aria-hidden="true" />
        </EmptyMedia>
        <EmptyTitle>{{ t('repositories.empty') }}</EmptyTitle>
      </EmptyHeader>
      <EmptyContent>
        <Button type="button" @click="openCreate">
          <Plus data-icon="inline-start" aria-hidden="true" />
          {{ t('repositories.add') }}
        </Button>
      </EmptyContent>
    </Empty>

    <RepositoryFormSheet v-model:open="formOpen" :repository="editingRepo" />
    <RepositoryCatalogSheet v-model:open="catalogOpen" :repository="catalogRepo" />
    <ConfirmDeleteDialog
      v-model:open="deleteDialogOpen"
      :title="t('repositories.deleteTitle')"
      :description="t('repositories.deleteDescription', { name: deleteTarget?.name ?? '' })"
      :pending="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>
