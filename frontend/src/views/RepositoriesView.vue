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
import { onMounted, shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import type { RepositoryView } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import RepositoryCatalogSheet from '@/components/repositories/RepositoryCatalogSheet.vue'
import RepositoryFormSheet from '@/components/repositories/RepositoryFormSheet.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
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
import { useTidecheckI18n } from '@/i18n'
import { useImagesStore } from '@/stores/images'
import { useRepositoriesStore } from '@/stores/repositories'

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

onMounted(() => {
  void Promise.all([repositories.load(), repositories.loadTypes(), images.load()])
})

function extractRepoPrefix(repo: RepositoryView): string {
  const raw = repo.url.trim().replace(/^https?:\/\//i, '').replace(/\/+$/, '')
  if (repo.repositoryType === 'DOCKER_HUB') {
    const parts = raw.split('/').filter(Boolean)
    return parts.length > 1 ? `${parts[parts.length - 1]}/` : ''
  }
  const slashIdx = raw.indexOf('/')
  const host = slashIdx >= 0 ? raw.slice(0, slashIdx) : raw
  return host ? `${host}/` : ''
}

function relatedImageCount(repo: RepositoryView): number {
  const prefix = extractRepoPrefix(repo).toLowerCase()
  if (!prefix) return 0
  return images.items.filter((img) => img.reference.toLowerCase().startsWith(prefix)).length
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

    <Alert v-if="repositories.error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ repositories.error }}</AlertDescription>
    </Alert>

    <Card v-if="repositories.loading && !repositories.items.length">
      <TableSkeleton :rows="4" :columns="6" />
    </Card>

    <DataTableContainer
      v-else-if="repositories.items.length"
      :aria-label="t('repositories.title')"
    >
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>{{ t('repositories.name') }}</TableHead>
            <TableHead>{{ t('repositories.type') }}</TableHead>
            <TableHead>{{ t('repositories.url') }}</TableHead>
            <TableHead>{{ t('repositories.imagesColumn') }}</TableHead>
            <TableHead>{{ t('repositories.credentialColumn') }}</TableHead>
            <TableHead>{{ t('repositories.validationStatus') }}</TableHead>
            <TableHead>{{ t('repositories.created') }}</TableHead>
            <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          <TableRow v-for="repo in repositories.items" :key="repo.id">
            <TableCell class="font-medium text-foreground">{{ repo.name }}</TableCell>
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
                  @click="validate(repo.id)"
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
                  @click="syncRepo(repo.id)"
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
                  @click="openCatalog(repo)"
                >
                  <Radar aria-hidden="true" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  :aria-label="t('repositories.edit')"
                  :title="t('repositories.edit')"
                  @click="openEdit(repo)"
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
                  @click="askDelete(repo)"
                >
                  <Trash2 aria-hidden="true" />
                </Button>
              </div>
            </TableCell>
          </TableRow>
        </TableBody>
      </Table>
    </DataTableContainer>

    <Empty v-else class="border border-dashed border-border bg-card py-12">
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
