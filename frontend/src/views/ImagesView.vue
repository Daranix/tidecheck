<script setup lang="ts">
import {
  AlertCircle,
  Check,
  Container,
  Copy,
  Play,
  Plus,
  Trash2,
  Upload,
} from '@lucide/vue'
import { useClipboard, useIntervalFn } from '@vueuse/core'
import type { AcceptableValue } from 'reka-ui'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, ref, shallowRef, useTemplateRef, watch } from 'vue'
import { storeToRefs } from 'pinia'
import { RouterLink } from 'vue-router'
import { toast } from 'vue-sonner'
import type { ImageScanOverviewView, ImageView } from '@/api/types'
import ImportArchiveSheet from '@/components/images/ImportArchiveSheet.vue'
import TriggerScanSheet from '@/components/images/TriggerScanSheet.vue'
import PageHeader from '@/components/PageHeader.vue'
import ScanSummaryBar from '@/components/scans/ScanSummaryBar.vue'
import { isInFlight, isCancelledStatus, matchesScanBucket } from '@/components/scans/scanBuckets'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import SortableTableHead from '@/components/shared/SortableTableHead.vue'
import TablePagination from '@/components/shared/TablePagination.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { Field, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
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
import { usePagination } from '@/composables/usePagination'
import { useTidecheckI18n } from '@/i18n'
import { sortImages, type ImageSort } from '@/lib/imageSort'
import type { ScanFilter } from '@/lib/scanFilters'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { SUPPORTED_ARCHITECTURES, type ImageArchitecture } from '@/schemas/constants'
import { createRegisterImageSchema } from '@/schemas/images'
import { useImagesStore } from '@/stores/images'
import { useScansStore } from '@/stores/scans'

const IMAGE_SORTS: readonly ImageSort[] = [
  'risk',
  'name',
  'lastScan',
  'source',
  'arch',
  'digest',
  'created',
]

const images = useImagesStore()
const scans = useScansStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const importOpen = shallowRef(false)
const scanSheetOpen = shallowRef(false)
const scanTarget = shallowRef<ImageView | null>(null)
const scanTargets = shallowRef<ImageView[]>([])
const scanFilter = shallowRef<ScanFilter>('all')
const listQuery = useListQuery({
  sorts: IMAGE_SORTS,
  defaultSort: 'risk',
  defaultDir: 'desc',
  directionFor: (column) =>
    column === 'name' || column === 'source' || column === 'arch' || column === 'digest'
      ? 'asc'
      : 'desc',
})
const { sortBy, sortDir, page, pageSize } = listQuery
const selectedIds = ref<Set<string>>(new Set())
const deleteDialogOpen = shallowRef(false)
const deleteTarget = shallowRef<ImageView | null>(null)
const bulkDeleteMode = shallowRef(false)
const deleting = shallowRef(false)
const { copy, copied, text: copiedText, isSupported: clipboardSupported } = useClipboard({
  copiedDuring: 1500,
})

const validationSchema = computed(() => toZodTypedSchema(createRegisterImageSchema(t)))

const { handleSubmit, isSubmitting, resetForm, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    reference: '',
    architecture: 'amd64' as ImageArchitecture,
  },
  validateOnMount: false,
})

const imagesState = storeToRefs(images)
const { data, pending, error } = useListData(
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
      Promise.all([images.loadWithQuery(params), scans.loadOverviewWithQuery(params)]),
  },
)

const overviewByImageId = computed(() => {
  const map = new Map<string, ImageScanOverviewView>()
  for (const item of scans.overview) {
    map.set(item.imageId, item)
  }
  return map
})

/**
 * While a job is in flight the aggregate still contains the previous scan's findings,
 * so the row must say so instead of presenting them as the running scan's own counts.
 */
function showsPreviousCounts(imageId: string): boolean {
  const overview = overviewByImageId.value.get(imageId)
  return !!overview && isInFlight(overview) && (overview.openFindings ?? 0) > 0
}

const filteredImages = computed(() => {
  const list =
    scanFilter.value === 'all'
      ? images.items
      : images.items.filter((image) => {
          const overview = overviewByImageId.value.get(image.id) ?? {
            imageId: image.id,
            reference: image.reference,
            architecture: image.architecture,
            sourceType: image.sourceType,
            scanCount: 0,
            lastJob: null,
          }
          return matchesScanBucket(overview, scanFilter.value)
        })
  return sortImages(list, overviewByImageId.value, sortBy.value, sortDir.value)
})

const showSkeleton = computed(() => pending.value && !data.value.items.length)
const showFilterEmpty = computed(
  () => !showSkeleton.value && !filteredImages.value.length && data.value.items.length > 0,
)
const showEmpty = computed(
  () => !showSkeleton.value && !filteredImages.value.length && data.value.items.length === 0,
)

const { pause: pausePoll, resume: resumePoll } = useIntervalFn(
  () => {
    void scans.load()
  },
  3000,
  { immediate: false },
)

watch(
  () => scans.hasActiveJob,
  (active) => {
    if (active) resumePoll()
    else pausePoll()
  },
  { immediate: true },
)

watch(scanSheetOpen, (isOpen, wasOpen) => {
  if (wasOpen && !isOpen) {
    void scans.load()
  }
})

function onArchitectureChange(value: AcceptableValue): void {
  if (typeof value === 'string') {
    setFieldValue('architecture', value as ImageArchitecture, true)
  }
}

const register = handleSubmit(
  async (formValues) => {
    try {
      await images.register(formValues.reference, formValues.architecture)
      resetForm({ values: { reference: '', architecture: formValues.architecture } })
      toast.success(t('images.registered'))
    } catch (cause) {
      toast.error(cause instanceof Error ? cause.message : t('images.register'))
    }
  },
  ({ errors }) => {
    focusFirstInvalidField(formRef.value, errors)
  },
)

function shortDigest(digest: string | null): string {
  if (!digest) return t('common.noValue')
  if (digest.length <= 22) return digest
  return `${digest.slice(0, 19)}…`
}

async function copyDigest(image: ImageView): Promise<void> {
  if (!image.digest || !clipboardSupported.value) return
  try {
    await copy(image.digest)
    toast.success(t('common.copied'))
  } catch {
    // Ignore clipboard write failure in restricted contexts.
  }
}

const serverImageTotal = computed(() =>
  scanFilter.value === 'all' ? images.totalItems : filteredImages.value.length,
)

const {
  totalItems,
  totalPages,
  paginatedItems,
} = usePagination(filteredImages, 100, serverImageTotal, { page, pageSize })

watch(scanFilter, () => {
  page.value = 1
})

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
  const list = images.items.filter((img) => selectedIds.value.has(img.id))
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
    <PageHeader :title="t('images.title')" :description="t('images.description')">
      <template #actions>
        <Button type="button" variant="outline" @click="importOpen = true">
          <Upload data-icon="inline-start" aria-hidden="true" />
          {{ t('images.importArchive') }}
        </Button>
      </template>
    </PageHeader>

    <Card>
      <CardHeader>
        <CardTitle class="text-base">{{ t('images.registerTitle') }}</CardTitle>
        <CardDescription>{{ t('images.registerSubtitle') }}</CardDescription>
      </CardHeader>
      <CardContent>
        <form ref="formElement" novalidate @submit="register">
          <FieldGroup class="grid gap-4 md:grid-cols-[1fr_11rem_auto] md:items-start">
            <VeeField
              v-slot="{ componentField, errors }"
              name="reference"
              :validate-on-blur="true"
              :validate-on-change="false"
              :validate-on-input="false"
            >
              <Field :data-invalid="!!errors.length || undefined">
                <FieldLabel for="image-reference">{{ t('images.reference') }}</FieldLabel>
                <Input
                  id="image-reference"
                  v-bind="componentField"
                  placeholder="registry.example.com/app:1.0"
                  autocapitalize="none"
                  autocorrect="off"
                  spellcheck="false"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <FieldError v-if="errors.length" :errors="errors" />
              </Field>
            </VeeField>

            <VeeField v-slot="{ errors }" name="architecture">
              <Field :data-invalid="!!errors.length || undefined">
                <FieldLabel for="image-architecture">{{ t('images.architecture') }}</FieldLabel>
                <Select :model-value="values.architecture" @update:model-value="onArchitectureChange">
                  <SelectTrigger
                    id="image-architecture"
                    class="w-full"
                    :aria-label="t('images.architecture')"
                  >
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectGroup>
                      <SelectItem v-for="arch in SUPPORTED_ARCHITECTURES" :key="arch" :value="arch">
                        {{ arch }}
                      </SelectItem>
                    </SelectGroup>
                  </SelectContent>
                </Select>
                <FieldError v-if="errors.length" :errors="errors" />
              </Field>
            </VeeField>

            <div class="flex md:pt-7">
              <Button type="submit" class="w-full md:w-auto" :disabled="isSubmitting || images.loading">
                <Spinner v-if="isSubmitting" data-icon="inline-start" />
                <Plus v-else data-icon="inline-start" aria-hidden="true" />
                {{ t('images.register') }}
              </Button>
            </div>
          </FieldGroup>
        </form>
      </CardContent>
    </Card>

    <Alert v-if="error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ error }}</AlertDescription>
    </Alert>

    <section class="flex flex-col gap-3">
      <h2 id="tracked-images-heading" class="text-base font-semibold text-foreground">
        {{ t('images.tracked') }}
      </h2>

      <ScanSummaryBar
        v-if="scans.overview.length"
        v-model:filter="scanFilter"
        :items="scans.overview"
      />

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

      <Card v-if="showSkeleton">
        <TableSkeleton :rows="5" :columns="9" />
      </Card>

      <DataTableContainer
        v-else-if="filteredImages.length"
        label-id="tracked-images-heading"
      >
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
                :label="t('images.source')"
                :active="sortBy === 'source'"
                :direction="sortDir"
                @sort="toggleSort('source')"
              />
              <SortableTableHead
                :label="t('images.arch')"
                :active="sortBy === 'arch'"
                :direction="sortDir"
                @sort="toggleSort('arch')"
              />
              <SortableTableHead
                :label="t('images.digest')"
                :active="sortBy === 'digest'"
                :direction="sortDir"
                @sort="toggleSort('digest')"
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
            <TableRow
              v-for="image in paginatedItems"
              :key="image.id"
            >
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
                <Badge
                  v-if="isCancelledStatus(overviewByImageId.get(image.id)?.lastJob?.status)"
                  variant="outline"
                >
                  {{ t('jobStatus.CANCELLED') }}
                </Badge>
                <JobStatusBadge
                  v-else-if="overviewByImageId.get(image.id)?.lastJob"
                  :status="overviewByImageId.get(image.id)!.lastJob!.status"
                  :partial="overviewByImageId.get(image.id)!.lastJob!.partial"
                />
                <span v-else class="text-xs text-muted-foreground">
                  {{ t('scans.neverScanned') }}
                </span>
              </TableCell>
              <TableCell>
                <div class="flex flex-wrap items-center gap-1.5 font-mono text-xs tabular-nums">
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
                  <Badge
                    v-if="showsPreviousCounts(image.id)"
                    variant="secondary"
                    class="uppercase tracking-wide"
                  >
                    {{ t('images.previousScanCounts') }}
                  </Badge>
                </div>
              </TableCell>
              <TableCell>
                <Badge variant="secondary">
                  {{ image.sourceType === 'ARCHIVE' ? t('images.sourceArchive') : t('images.sourceRegistry') }}
                </Badge>
              </TableCell>
              <TableCell>
                <Badge variant="outline" class="font-mono">{{ image.architecture }}</Badge>
              </TableCell>
              <TableCell>
                <div v-if="image.digest" class="flex items-center gap-1.5">
                  <span :title="image.digest" class="font-mono text-xs text-muted-foreground">
                    {{ shortDigest(image.digest) }}
                  </span>
                  <Button
                    type="button"
                    variant="ghost"
                    size="icon-xs"
                    :aria-label="t('common.copy')"
                    @click.stop="copyDigest(image)"
                  >
                    <Check v-if="copied && copiedText === image.digest" aria-hidden="true" />
                    <Copy v-else aria-hidden="true" />
                  </Button>
                </div>
                <span v-else class="text-muted-foreground">{{ t('common.noValue') }}</span>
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
        v-if="filteredImages.length"
        :page="page"
        v-model:page-size="pageSize"
        :total-items="totalItems"
        :total-pages="totalPages"
        @update:page="onPageChange"
      />

      <Empty v-if="showFilterEmpty" class="border border-dashed border-border bg-card py-12">
        <EmptyHeader>
          <EmptyMedia variant="icon">
            <Container aria-hidden="true" />
          </EmptyMedia>
          <EmptyTitle>{{ t('scans.filterEmpty') }}</EmptyTitle>
        </EmptyHeader>
      </Empty>

      <Empty v-if="showEmpty" class="border border-dashed border-border bg-card py-12">
        <EmptyHeader>
          <EmptyMedia variant="icon">
            <Container aria-hidden="true" />
          </EmptyMedia>
          <EmptyTitle>{{ t('images.empty') }}</EmptyTitle>
          <EmptyDescription>{{ t('images.registerSubtitle') }}</EmptyDescription>
        </EmptyHeader>
      </Empty>
    </section>

    <ImportArchiveSheet v-model:open="importOpen" />
    <TriggerScanSheet v-model:open="scanSheetOpen" :image="scanTarget" :targets="scanTargets" />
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
