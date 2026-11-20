<script setup lang="ts">
import { AlertCircle, Container, Plus, Radar } from '@lucide/vue'
import { computed, ref, shallowRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import type { RepositoryCatalogView, RepositoryView } from '@/api/types'
import TablePagination from '@/components/shared/TablePagination.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Empty, EmptyHeader, EmptyMedia, EmptyTitle } from '@/components/ui/empty'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { Spinner } from '@/components/ui/spinner'
import { usePagination } from '@/composables/usePagination'
import { useTidecheckI18n } from '@/i18n'
import { SUPPORTED_ARCHITECTURES, type ImageArchitecture } from '@/schemas/constants'
import { useImagesStore } from '@/stores/images'
import { useRepositoriesStore } from '@/stores/repositories'

const open = defineModel<boolean>('open', { default: false })

const { repository } = defineProps<{
  repository: RepositoryView | null
}>()

const repositories = useRepositoriesStore()
const images = useImagesStore()
const { t } = useTidecheckI18n()

const loading = shallowRef(false)
const registering = shallowRef(false)
const error = shallowRef<string | null>(null)
const catalog = shallowRef<RepositoryCatalogView | null>(null)
const selected = ref<Set<string>>(new Set())
const architecture = shallowRef<ImageArchitecture>('amd64')

const existingReferences = computed(
  () => new Set(images.items.map((img) => img.reference.trim().toLowerCase())),
)

const discoveredImages = computed(() =>
  (catalog.value?.images ?? []).filter(
    (refName) => !existingReferences.value.has(refName.trim().toLowerCase()),
  ),
)
const {
  page,
  pageSize,
  totalItems,
  totalPages,
  paginatedItems,
} = usePagination(discoveredImages, 100)

const allSelected = computed(
  () =>
    discoveredImages.value.length > 0
    && selected.value.size === discoveredImages.value.length,
)

watch(
  () => [open.value, repository?.id] as const,
  ([isOpen, repoId]) => {
    if (isOpen && repoId) {
      void loadCatalog(repoId)
    } else {
      catalog.value = null
      selected.value = new Set()
      error.value = null
    }
  },
  { immediate: true },
)

async function loadCatalog(repoId: number): Promise<void> {
  loading.value = true
  error.value = null
  selected.value = new Set()
  try {
    const [discovered] = await Promise.all([
      repositories.discoverCatalog(repoId),
      images.load(),
    ])
    catalog.value = discovered
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('common.errorPrefix')
  } finally {
    loading.value = false
  }
}

function toggleAll(checked: boolean | 'indeterminate'): void {
  if (!discoveredImages.value.length) return
  if (checked === true) {
    selected.value = new Set(discoveredImages.value)
  } else {
    selected.value = new Set()
  }
}

function toggleItem(refName: string, checked: boolean | 'indeterminate'): void {
  const next = new Set(selected.value)
  if (checked === true) next.add(refName)
  else next.delete(refName)
  selected.value = next
}

async function registerSelected(): Promise<void> {
  if (selected.value.size === 0 || registering.value) return
  registering.value = true
  let count = 0
  try {
    for (const refName of selected.value) {
      try {
        await images.register(refName, architecture.value)
        count++
      } catch {
        // Ignore duplicates or individual registration errors and continue.
      }
    }
    toast.success(t('repositories.discoverRegistered', { count }))
    if (count > 0) {
      open.value = false
    }
  } finally {
    registering.value = false
  }
}
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="flex max-h-dvh flex-col overflow-hidden sm:max-w-2xl">
      <SheetHeader>
        <SheetTitle class="flex items-center gap-2">
          <Radar class="size-4 text-muted-foreground" aria-hidden="true" />
          {{ t('repositories.discoverTitle') }}
        </SheetTitle>
        <SheetDescription>{{ t('repositories.discoverDescription') }}</SheetDescription>
        <div v-if="repository" class="flex flex-wrap items-center gap-2 pt-1">
          <Badge variant="secondary">{{ repository.name }}</Badge>
          <Badge variant="outline" class="font-mono text-xs">{{ repository.url }}</Badge>
        </div>
      </SheetHeader>

      <div class="min-h-0 flex-1 overflow-y-auto px-4 pb-6">
        <Alert v-if="error" variant="destructive" class="mb-4">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ error }}</AlertDescription>
        </Alert>

        <TableSkeleton v-if="loading" :rows="6" :columns="2" />

        <template v-else-if="catalog">
          <p class="mb-3 text-xs text-muted-foreground">{{ catalog.message }}</p>

          <div v-if="discoveredImages.length" class="flex flex-col gap-3">
            <div class="flex flex-wrap items-center justify-between gap-2 border border-border bg-card px-3 py-2">
              <label class="flex cursor-pointer items-center gap-2 text-xs font-medium">
                <Checkbox :model-value="allSelected" @update:model-value="toggleAll" />
                {{ t('repositories.discoverSelectAll') }} ({{ discoveredImages.length }})
              </label>

              <div class="flex items-center gap-2">
                <Select v-model="architecture">
                  <SelectTrigger class="h-8 w-28 font-mono text-xs">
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

                <Button
                  type="button"
                  size="sm"
                  :disabled="selected.size === 0 || registering"
                  @click="registerSelected"
                >
                  <Spinner v-if="registering" data-icon="inline-start" />
                  <Plus v-else data-icon="inline-start" aria-hidden="true" />
                  {{ t('repositories.discoverRegister', { count: selected.size }) }}
                </Button>
              </div>
            </div>

            <div class="max-h-[60vh] divide-y divide-border overflow-y-auto border border-border bg-card">
              <label
                v-for="refName in paginatedItems"
                :key="refName"
                class="flex cursor-pointer items-center gap-3 px-3 py-2.5 hover:bg-muted/50"
              >
                <Checkbox
                  :model-value="selected.has(refName)"
                  @update:model-value="(val) => toggleItem(refName, val)"
                />
                <span class="font-mono text-xs text-foreground">{{ refName }}</span>
              </label>
            </div>

            <TablePagination
              v-model:page="page"
              v-model:page-size="pageSize"
              :total-items="totalItems"
              :total-pages="totalPages"
            />
          </div>

          <Empty v-else class="border border-dashed border-border bg-card py-12">
            <EmptyHeader>
              <EmptyMedia variant="icon">
                <Container aria-hidden="true" />
              </EmptyMedia>
              <EmptyTitle>{{ t('repositories.discoverEmpty') }}</EmptyTitle>
            </EmptyHeader>
          </Empty>
        </template>
      </div>
    </SheetContent>
  </Sheet>
</template>
