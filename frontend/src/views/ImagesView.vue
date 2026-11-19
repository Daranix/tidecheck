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
import { computed, onMounted, shallowRef, useTemplateRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import type { ImageScanOverviewView, ImageView } from '@/api/types'
import ImportArchiveSheet from '@/components/images/ImportArchiveSheet.vue'
import TriggerScanSheet from '@/components/images/TriggerScanSheet.vue'
import PageHeader from '@/components/PageHeader.vue'
import ScanSummaryBar from '@/components/scans/ScanSummaryBar.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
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
import { useTidecheckI18n } from '@/i18n'
import { matchesScanFilter, type ScanFilter } from '@/lib/scanFilters'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { SUPPORTED_ARCHITECTURES, type ImageArchitecture } from '@/schemas/constants'
import { createRegisterImageSchema } from '@/schemas/images'
import { useImagesStore } from '@/stores/images'
import { useScansStore } from '@/stores/scans'

const images = useImagesStore()
const scans = useScansStore()
const router = useRouter()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const importOpen = shallowRef(false)
const scanSheetOpen = shallowRef(false)
const scanTarget = shallowRef<ImageView | null>(null)
const scanFilter = shallowRef<ScanFilter>('all')
const deleteDialogOpen = shallowRef(false)
const deleteTarget = shallowRef<ImageView | null>(null)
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

const overviewByImageId = computed(() => {
  const map = new Map<number, ImageScanOverviewView>()
  for (const item of scans.overview) {
    map.set(item.imageId, item)
  }
  return map
})

const filteredImages = computed(() => {
  if (scanFilter.value === 'all') return images.items
  return images.items.filter((image) => {
    const overview = overviewByImageId.value.get(image.id) ?? {
      imageId: image.id,
      reference: image.reference,
      architecture: image.architecture,
      sourceType: image.sourceType,
      scanCount: 0,
      lastJob: null,
    }
    return matchesScanFilter(overview, scanFilter.value)
  })
})

onMounted(() => {
  void images.load()
  void scans.load()
})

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

function formatSize(bytes: number | null): string {
  if (bytes === null || bytes <= 0) return t('common.noValue')
  const mb = bytes / (1024 * 1024)
  return mb >= 1 ? `${mb.toFixed(1)} MB` : `${Math.round(bytes / 1024)} KB`
}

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

function openDetail(image: ImageView): void {
  void router.push({ name: 'image-detail', params: { id: image.id } })
}

function openScanSheet(image: ImageView): void {
  scanTarget.value = image
  scanSheetOpen.value = true
}

function askDelete(image: ImageView): void {
  deleteTarget.value = image
  deleteDialogOpen.value = true
}

async function confirmDelete(): Promise<void> {
  if (!deleteTarget.value) return
  deleting.value = true
  try {
    await images.remove(deleteTarget.value.id)
    toast.success(t('images.removed'))
    deleteDialogOpen.value = false
    deleteTarget.value = null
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

    <Alert v-if="images.error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ images.error }}</AlertDescription>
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

      <Card v-if="images.loading && !images.items.length">
        <TableSkeleton :rows="4" :columns="6" />
      </Card>

      <DataTableContainer
        v-else-if="filteredImages.length"
        label-id="tracked-images-heading"
      >
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>{{ t('images.referenceColumn') }}</TableHead>
              <TableHead>{{ t('images.lastScan') }}</TableHead>
              <TableHead>{{ t('images.source') }}</TableHead>
              <TableHead>{{ t('images.arch') }}</TableHead>
              <TableHead>{{ t('images.digest') }}</TableHead>
              <TableHead>{{ t('images.size') }}</TableHead>
              <TableHead>{{ t('images.created') }}</TableHead>
              <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            <TableRow
              v-for="image in filteredImages"
              :key="image.id"
              class="cursor-pointer"
              @click="openDetail(image)"
            >
              <TableCell class="font-mono text-xs font-medium text-foreground">
                <button
                  type="button"
                  class="text-left hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                  @click.stop="openDetail(image)"
                >
                  {{ image.reference }}
                </button>
              </TableCell>
              <TableCell>
                <JobStatusBadge
                  v-if="overviewByImageId.get(image.id)?.lastJob"
                  :status="overviewByImageId.get(image.id)!.lastJob!.status"
                />
                <span v-else class="text-xs text-muted-foreground">
                  {{ t('scans.neverScanned') }}
                </span>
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
              <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
                {{ formatSize(image.sizeBytes) }}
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

      <Empty v-else-if="images.items.length" class="border border-dashed border-border bg-card py-12">
        <EmptyHeader>
          <EmptyMedia variant="icon">
            <Container aria-hidden="true" />
          </EmptyMedia>
          <EmptyTitle>{{ t('scans.filterEmpty') }}</EmptyTitle>
        </EmptyHeader>
      </Empty>

      <Empty v-else class="border border-dashed border-border bg-card py-12">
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
    <TriggerScanSheet v-model:open="scanSheetOpen" :image="scanTarget" />
    <ConfirmDeleteDialog
      v-model:open="deleteDialogOpen"
      :title="t('images.deleteTitle')"
      :description="t('images.deleteDescription', { reference: deleteTarget?.reference ?? '' })"
      :pending="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>
