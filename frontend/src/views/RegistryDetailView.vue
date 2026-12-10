<script setup lang="ts">
import {
  ArrowLeft,
  Container,
  Play,
  Radar,
  RefreshCw,
  ServerCog,
  ShieldCheck,
  Trash2,
} from '@lucide/vue'
import { computed, ref, shallowRef, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { storeToRefs } from 'pinia'
import { toast } from 'vue-sonner'
import type { ContainerRegistryView, ImageScanOverviewView, ImageView } from '@/api/types'
import TriggerScanSheet from '@/components/images/TriggerScanSheet.vue'
import RegistryCatalogSheet from '@/components/registries/RegistryCatalogSheet.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import SortableTableHead from '@/components/shared/SortableTableHead.vue'
import TablePagination from '@/components/shared/TablePagination.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { Skeleton } from '@/components/ui/skeleton'
import { Spinner } from '@/components/ui/spinner'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { useListData } from '@/composables/useListData'
import { useListQuery } from '@/composables/useListQuery'
import { useTidecheckI18n } from '@/i18n'
import type { ImageSort } from '@/lib/imageSort'
import { useImagesStore } from '@/stores/images'
import { useRegistriesStore } from '@/stores/registries'
import { useScansStore } from '@/stores/scans'

const REGISTRY_IMAGE_SORTS: readonly ImageSort[] = ['risk', 'name', 'lastScan', 'arch', 'created']

const route = useRoute()
const registries = useRegistriesStore()
const images = useImagesStore()
const scans = useScansStore()
const { t } = useTidecheckI18n()

const registryId = computed(() => String(route.params.id))
const registry = computed<ContainerRegistryView | null>(
  () => registries.items.find((item) => item.id === registryId.value) ?? null,
)

const validating = shallowRef(false)
const syncing = shallowRef(false)
const catalogOpen = shallowRef(false)
const scanSheetOpen = shallowRef(false)
const scanTarget = shallowRef<ImageView | null>(null)
const scanTargets = shallowRef<ImageView[]>([])
const selectedIds = ref<Set<string>>(new Set())
const deleteDialogOpen = shallowRef(false)
const deleteTarget = shallowRef<ImageView | null>(null)
const bulkDeleteMode = shallowRef(false)
const deleting = shallowRef(false)
const listQuery = useListQuery({
  sorts: REGISTRY_IMAGE_SORTS,
  defaultSort: 'risk',
  defaultDir: 'desc',
  directionFor: (column) => (column === 'name' || column === 'arch' ? 'asc' : 'desc'),
})
const { sortBy, sortDir, page, pageSize } = listQuery

const imagesState = storeToRefs(images)
useListData(
  listQuery,
  {
    pageData: imagesState.pageData,
    loading: imagesState.loading,
    status: imagesState.status,
    error: imagesState.error,
    refresh: images.refresh,
    clear: images.clear,
  },
  {
    load: (params) =>
      Promise.all([
        images.loadWithQuery({ ...params, registryId: registryId.value }),
        scans.loadOverviewWithQuery(params),
      ]),
    initial: () => [registries.load()],
  },
)

watch(registryId, (id) => {
  void Promise.all([
    images.loadWithQuery({ ...listQuery.params.value, registryId: id }),
    scans.loadOverviewWithQuery(listQuery.params.value),
  ])
})

const overviewByImageId = computed(() => {
  const map = new Map<string, ImageScanOverviewView>()
  for (const item of scans.overview) {
    map.set(item.imageId, item)
  }
  return map
})

const relatedImages = computed(() => images.items)
const paginatedItems = relatedImages

function toggleSort(column: ImageSort): void {
  listQuery.setSort(column)
}

function onPageChange(nextPage: number): void {
  listQuery.setPage(nextPage)
}

const allVisibleSelected = computed(
  () =>
    paginatedItems.value.length > 0
    && paginatedItems.value.every((img) => selectedIds.value.has(img.id)),
)

async function validateRegistry(): Promise<void> {
  if (!registry.value) return
  validating.value = true
  try {
    const result = await registries.validate(registry.value.id)
    if (result.valid) toast.success(result.message)
    else toast.error(result.message)
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('registries.validate'))
  } finally {
    validating.value = false
  }
}

async function syncRegistry(): Promise<void> {
  if (!registry.value) return
  syncing.value = true
  try {
    const res = await registries.sync(registry.value.id)
    await Promise.all([images.load(), scans.load()])
    if (res.added > 0 || res.discovered > 0) {
      toast.success(t('registries.syncDone', { added: res.added, discovered: res.discovered }))
    } else {
      toast.info(res.message)
    }
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('registries.sync'))
  } finally {
    syncing.value = false
  }
}

function toggleAllVisible(checked: boolean | 'indeterminate'): void {
  const next = new Set(selectedIds.value)
  if (checked === true) {
    for (const img of paginatedItems.value) next.add(img.id)
  } else {
    for (const img of paginatedItems.value) next.delete(img.id)
  }
  selectedIds.value = next
}

function toggleSelect(id: string, checked: boolean | 'indeterminate'): void {
  const next = new Set(selectedIds.value)
  if (checked === true) next.add(id)
  else next.delete(id)
  selectedIds.value = next
}

function openScanSheet(image: ImageView): void {
  scanTarget.value = image
  scanTargets.value = [image]
  scanSheetOpen.value = true
}

function openBulkScan(): void {
  const list = relatedImages.value.filter((img) => selectedIds.value.has(img.id))
  if (!list.length) return
  scanTarget.value = list[0]
  scanTargets.value = list
  scanSheetOpen.value = true
}

function askDelete(image: ImageView): void {
  bulkDeleteMode.value = false
  deleteTarget.value = image
  deleteDialogOpen.value = true
}

function askBulkDelete(): void {
  if (selectedIds.value.size === 0) return
  bulkDeleteMode.value = true
  deleteTarget.value = null
  deleteDialogOpen.value = true
}

async function confirmDelete(): Promise<void> {
  deleting.value = true
  try {
    if (bulkDeleteMode.value) {
      const ids = Array.from(selectedIds.value)
      let count = 0
      for (const id of ids) {
        await images.remove(id)
        count++
      }
      selectedIds.value = new Set()
      void scans.load()
      toast.success(t('images.bulkRemoved', { count }))
    } else if (deleteTarget.value) {
      const removedId = deleteTarget.value.id
      await images.remove(removedId)
      const next = new Set(selectedIds.value)
      next.delete(removedId)
      selectedIds.value = next
      void scans.load()
      toast.success(t('images.removed'))
    }
    deleteDialogOpen.value = false
    deleteTarget.value = null
    bulkDeleteMode.value = false
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('images.remove'))
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <div class="flex flex-wrap items-center justify-between gap-4">
      <div class="flex flex-col gap-2">
        <RouterLink
          to="/registries"
          class="inline-flex w-fit items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft class="size-3.5" aria-hidden="true" />
          {{ t('nav.registries') }}
        </RouterLink>
        <div class="flex flex-wrap items-center gap-2.5">
          <ServerCog class="size-5 text-muted-foreground" aria-hidden="true" />
          <h1 class="text-xl font-semibold tracking-tight text-foreground">
            {{ registry?.name ?? `#${registryId}` }}
          </h1>
          <Badge v-if="registry" variant="secondary">
            {{ t(`registries.types.${registry.registryType}`) }}
          </Badge>
        </div>
        <p class="text-sm text-muted-foreground">{{ t('registries.detailDescription') }}</p>
      </div>

      <div v-if="registry" class="flex flex-wrap items-center gap-2">
        <Button type="button" variant="outline" :disabled="validating" @click="validateRegistry">
          <Spinner v-if="validating" data-icon="inline-start" />
          <ShieldCheck v-else data-icon="inline-start" aria-hidden="true" />
          {{ t('registries.validate') }}
        </Button>
        <Button type="button" variant="outline" :disabled="syncing" @click="syncRegistry">
          <RefreshCw
            data-icon="inline-start"
            aria-hidden="true"
            :class="syncing ? 'animate-spin' : ''"
          />
          {{ t('registries.sync') }}
        </Button>
        <Button type="button" @click="catalogOpen = true">
          <Radar data-icon="inline-start" aria-hidden="true" />
          {{ t('registries.discover') }}
        </Button>
      </div>
    </div>

    <div class="grid grid-cols-2 gap-4 lg:grid-cols-4">
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('registries.associatedImages') }}</p>
          <Skeleton v-if="(registries.loading || images.loading) && !registry" class="mt-1 h-7 w-16" />
          <p v-else class="mt-1 font-mono text-2xl font-semibold tabular-nums">
            {{ relatedImages.length }}
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('registries.type') }}</p>
          <Skeleton v-if="registries.loading && !registry" class="mt-1 h-6 w-24" />
          <p v-else class="mt-1 text-sm font-medium text-foreground">
            {{ registry ? t(`registries.types.${registry.registryType}`) : t('common.noValue') }}
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('registries.url') }}</p>
          <Skeleton v-if="registries.loading && !registry" class="mt-1 h-5 w-32" />
          <p v-else class="mt-1 truncate font-mono text-xs text-foreground" :title="registry?.url">
            {{ registry?.url ?? t('common.noValue') }}
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('registries.credentialColumn') }}</p>
          <Skeleton v-if="registries.loading && !registry" class="mt-1 h-5 w-20" />
          <p v-else class="mt-1 font-mono text-xs text-foreground">
            {{
              registry?.credentialFingerprint
                ? registry.credentialFingerprint.slice(0, 12)
                : t('registries.anonymous')
            }}
          </p>
        </CardContent>
      </Card>
    </div>

    <section class="flex flex-col gap-3">
      <h2 id="registry-images-heading" class="text-base font-semibold text-foreground">
        {{ t('registries.associatedImages') }} ({{ relatedImages.length }})
      </h2>

      <div
        v-if="selectedIds.size > 0"
        class="flex flex-wrap items-center justify-between gap-3 border border-border bg-card px-4 py-2.5"
      >
        <span class="text-xs font-medium text-foreground">
          {{ t('images.selectedCount', { count: selectedIds.size }) }}
        </span>
        <div class="flex flex-wrap items-center gap-2">
          <Button type="button" variant="outline" size="sm" @click="openBulkScan">
            <Play data-icon="inline-start" aria-hidden="true" />
            {{ t('images.scanSelected', { count: selectedIds.size }) }}
          </Button>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            class="text-destructive hover:text-destructive"
            @click="askBulkDelete"
          >
            <Trash2 data-icon="inline-start" aria-hidden="true" />
            {{ t('images.removeSelected', { count: selectedIds.size }) }}
          </Button>
        </div>
      </div>

      <Card v-if="(registries.loading || images.loading) && !relatedImages.length">
        <TableSkeleton :rows="5" :columns="7" />
      </Card>

      <DataTableContainer v-else-if="relatedImages.length" label-id="registry-images-heading">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead class="w-10">
                <Checkbox :model-value="allVisibleSelected" @update:model-value="toggleAllVisible" />
              </TableHead>
              <SortableTableHead
                :label="t('images.referenceColumn')"
                :active="sortBy === 'name'"
                :direction="sortDir"
                @sort="toggleSort('name')"
              />
              <SortableTableHead
                :label="t('images.lastScan')"
                :active="sortBy === 'lastScan'"
                :direction="sortDir"
                @sort="toggleSort('lastScan')"
              />
              <SortableTableHead
                :label="t('images.vulnerabilitiesColumn')"
                :active="sortBy === 'risk'"
                :direction="sortDir"
                @sort="toggleSort('risk')"
              />
              <SortableTableHead
                :label="t('images.arch')"
                :active="sortBy === 'arch'"
                :direction="sortDir"
                @sort="toggleSort('arch')"
              />
              <SortableTableHead
                :label="t('images.created')"
                :active="sortBy === 'created'"
                :direction="sortDir"
                @sort="toggleSort('created')"
              />
              <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            <TableRow v-for="image in paginatedItems" :key="image.id">
              <TableCell @click.stop>
                <Checkbox
                  :model-value="selectedIds.has(image.id)"
                  @update:model-value="(val) => toggleSelect(image.id, val)"
                />
              </TableCell>
              <TableCell class="font-mono text-xs font-medium text-foreground">
                <RouterLink
                  :to="{ name: 'image-detail', params: { id: image.id } }"
                  class="cursor-pointer text-left hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                >
                  {{ image.reference }}
                </RouterLink>
              </TableCell>
              <TableCell>
                <JobStatusBadge
                  v-if="overviewByImageId.get(image.id)?.lastJob"
                  :status="overviewByImageId.get(image.id)!.lastJob!.status"
                  :partial="overviewByImageId.get(image.id)!.lastJob!.partial"
                />
                <span v-else class="text-xs text-muted-foreground">
                  {{ t('scans.neverScanned') }}
                </span>
              </TableCell>
              <TableCell>
                <div class="flex items-center gap-1.5 font-mono text-xs tabular-nums">
                  <Badge
                    :variant="(overviewByImageId.get(image.id)?.openFindings ?? 0) > 0 ? 'outline' : 'secondary'"
                  >
                    {{ overviewByImageId.get(image.id)?.openFindings ?? 0 }}
                  </Badge>
                  <Tooltip
                    v-if="(overviewByImageId.get(image.id)?.criticalFindings ?? 0) + (overviewByImageId.get(image.id)?.highFindings ?? 0) > 0"
                  >
                    <TooltipTrigger as-child>
                      <Badge
                        variant="outline"
                        class="border-severity-critical/40 text-severity-critical"
                      >
                        {{
                          (overviewByImageId.get(image.id)?.criticalFindings ?? 0)
                          + (overviewByImageId.get(image.id)?.highFindings ?? 0)
                        }} C/H
                      </Badge>
                    </TooltipTrigger>
                    <TooltipContent>
                      {{
                        t('images.criticalHighTooltip', {
                          critical: overviewByImageId.get(image.id)?.criticalFindings ?? 0,
                          high: overviewByImageId.get(image.id)?.highFindings ?? 0,
                        })
                      }}
                    </TooltipContent>
                  </Tooltip>
                </div>
              </TableCell>
              <TableCell>
                <Badge variant="outline" class="font-mono">{{ image.architecture }}</Badge>
              </TableCell>
              <TableCell class="text-xs">
                <TimestampCell :value="image.createdAt" mode="relative" />
              </TableCell>
              <TableCell class="text-right">
                <div class="flex justify-end gap-2">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    @click.stop="openScanSheet(image)"
                  >
                    <Play data-icon="inline-start" aria-hidden="true" />
                    {{ t('images.scanNow') }}
                  </Button>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    class="text-destructive hover:text-destructive"
                    @click.stop="askDelete(image)"
                  >
                    <Trash2 data-icon="inline-start" aria-hidden="true" />
                    {{ t('images.remove') }}
                  </Button>
                </div>
              </TableCell>
            </TableRow>
          </TableBody>
        </Table>
      </DataTableContainer>

      <TablePagination
        v-if="relatedImages.length"
        :page="page"
        :page-size="pageSize"
        :total-items="images.totalItems"
        :total-pages="images.totalPages"
        @update:page="onPageChange"
        @update:page-size="(size) => listQuery.setPageSize(size)"
      />

      <Empty v-else class="border border-dashed border-border bg-card py-12">
        <EmptyHeader>
          <EmptyMedia variant="icon">
            <Container aria-hidden="true" />
          </EmptyMedia>
          <EmptyTitle>{{ t('registries.associatedImages') }}</EmptyTitle>
          <EmptyDescription>{{ t('registries.associatedImagesEmpty') }}</EmptyDescription>
        </EmptyHeader>
      </Empty>
    </section>

    <RegistryCatalogSheet v-model:open="catalogOpen" :registry="registry" />
    <TriggerScanSheet
      v-model:open="scanSheetOpen"
      :image="scanTarget"
      :targets="scanTargets"
      @queued="scans.load()"
    />
    <ConfirmDeleteDialog
      v-model:open="deleteDialogOpen"
      :title="t('images.deleteTitle')"
      :description="
        bulkDeleteMode
          ? t('images.bulkDeleteDescription', { count: selectedIds.size })
          : t('images.deleteDescription', { reference: deleteTarget?.reference ?? '' })
      "
      :pending="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>
