<script setup lang="ts">
import { AlertCircle, ChevronDown, ChevronRight, Container, Plus, Radar } from '@lucide/vue'
import { computed, ref, shallowRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import type { ContainerRegistryView, RegistryCatalogView } from '@/api/types'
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
import { useRegistriesStore } from '@/stores/registries'

const open = defineModel<boolean>('open', { default: false })

const { registry } = defineProps<{
  registry: ContainerRegistryView | null
}>()

const registries = useRegistriesStore()
const images = useImagesStore()
const { t } = useTidecheckI18n()

const loading = shallowRef(false)
const registering = shallowRef(false)
const error = shallowRef<string | null>(null)
const catalog = shallowRef<RegistryCatalogView | null>(null)
const selected = ref<Set<string>>(new Set())
const expandedImages = ref<Set<string>>(new Set())
const tagsByImage = ref<Record<string, string[]>>({})
const tagsTruncated = ref<Record<string, boolean>>({})
const loadingTags = ref<Set<string>>(new Set())
const architecture = shallowRef<ImageArchitecture>('amd64')

const existingReferences = computed(
  () => new Set(images.items.map((img) => img.reference.trim().toLowerCase())),
)

function stripTag(refName: string): string {
  const trimmed = refName.trim()
  const slash = trimmed.indexOf('/')
  const colon = trimmed.lastIndexOf(':')
  return colon > slash ? trimmed.slice(0, colon) : trimmed
}

const baseImages = computed(() => {
  const seen = new Set<string>()
  const result: string[] = []
  for (const refName of catalog.value?.images ?? []) {
    const base = stripTag(refName)
    if (base && !seen.has(base)) {
      seen.add(base)
      result.push(base)
    }
  }
  return result
})

const discoveredImages = computed(() => {
  const refs: string[] = []
  for (const base of baseImages.value) {
    for (const tag of tagsByImage.value[base] ?? []) {
      const fullRef = `${base}:${tag}`
      if (!existingReferences.value.has(fullRef.toLowerCase())) {
        refs.push(fullRef)
      }
    }
  }
  return refs
})

const {
  page,
  pageSize,
  totalItems,
  totalPages,
  paginatedItems,
} = usePagination(baseImages, 100)

const allSelected = computed(
  () =>
    discoveredImages.value.length > 0
    && selected.value.size === discoveredImages.value.length,
)

watch(
  () => [open.value, registry?.id] as const,
  ([isOpen, repoId]) => {
    if (isOpen && repoId) {
      void loadCatalog(repoId)
    } else {
      catalog.value = null
      selected.value = new Set()
      expandedImages.value = new Set()
      tagsByImage.value = {}
      tagsTruncated.value = {}
      loadingTags.value = new Set()
      error.value = null
    }
  },
  { immediate: true },
)

async function loadCatalog(repoId: string): Promise<void> {
  loading.value = true
  error.value = null
  selected.value = new Set()
  try {
    const [discovered] = await Promise.all([
      registries.discoverCatalog(repoId),
      images.load(),
    ])
    catalog.value = discovered
    const initialTags: Record<string, string[]> = {}
    for (const refName of discovered.images ?? []) {
      const base = stripTag(refName)
      const slash = refName.indexOf('/')
      const colon = refName.lastIndexOf(':')
      if (colon > slash) {
        const tag = refName.slice(colon + 1).trim()
        if (tag) {
          initialTags[base] = initialTags[base] ?? []
          if (!initialTags[base].includes(tag)) {
            initialTags[base].push(tag)
          }
        }
      }
    }
    tagsByImage.value = initialTags
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : t('common.errorPrefix')
  } finally {
    loading.value = false
  }
}

async function toggleExpand(baseImage: string): Promise<void> {
  const next = new Set(expandedImages.value)
  if (next.has(baseImage)) {
    next.delete(baseImage)
    expandedImages.value = next
    return
  }
  next.add(baseImage)
  expandedImages.value = next
  if (registry?.id && !loadingTags.value.has(baseImage)) {
    const nextLoading = new Set(loadingTags.value)
    nextLoading.add(baseImage)
    loadingTags.value = nextLoading
    try {
      const fetched = await registries.fetchImageTags(registry.id, baseImage)
      if (fetched.tags.length > 0) {
        tagsByImage.value = { ...tagsByImage.value, [baseImage]: fetched.tags }
        tagsTruncated.value = { ...tagsTruncated.value, [baseImage]: fetched.truncated }
      }
    } finally {
      const done = new Set(loadingTags.value)
      done.delete(baseImage)
      loadingTags.value = done
    }
  }
}

function tagsFor(baseImage: string): string[] {
  return tagsByImage.value[baseImage] ?? []
}

function isAlreadyRegistered(baseImage: string, tag: string): boolean {
  return existingReferences.value.has(`${baseImage}:${tag}`.toLowerCase())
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
    toast.success(t('registries.discoverRegistered', { count }))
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
          {{ t('registries.discoverTitle') }}
        </SheetTitle>
        <SheetDescription>{{ t('registries.discoverDescription') }}</SheetDescription>
        <div v-if="registry" class="flex flex-wrap items-center gap-2 pt-1">
          <Badge variant="secondary">{{ registry.name }}</Badge>
          <Badge variant="outline" class="font-mono text-xs">{{ registry.url }}</Badge>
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
          <p class="mb-3 flex items-center gap-2 text-xs text-muted-foreground">
            {{ catalog.message }}
            <Badge
              v-if="catalog.truncated"
              variant="outline"
              class="font-mono text-[10px]"
              :title="t('registries.discoverTruncated')"
            >
              {{ baseImages.length }}+
            </Badge>
          </p>

          <div v-if="baseImages.length" class="flex flex-col gap-3">
            <div class="flex flex-wrap items-center justify-between gap-2 border border-border bg-card px-3 py-2">
              <label class="flex cursor-pointer items-center gap-2 text-xs font-medium">
                <Checkbox :model-value="allSelected" @update:model-value="toggleAll" />
                {{ t('registries.discoverSelectAll') }} ({{ discoveredImages.length }})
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
                  {{ t('registries.discoverRegister', { count: selected.size }) }}
                </Button>
              </div>
            </div>

            <div class="max-h-[60vh] divide-y divide-border overflow-y-auto border border-border bg-card">
              <div v-for="baseImage in paginatedItems" :key="baseImage">
                <button
                  type="button"
                  class="flex w-full items-center justify-between gap-3 px-3 py-2.5 text-left hover:bg-muted/50"
                  @click="toggleExpand(baseImage)"
                >
                  <span class="flex items-center gap-2 font-mono text-xs text-foreground">
                    <ChevronDown v-if="expandedImages.has(baseImage)" class="size-3.5 text-muted-foreground" />
                    <ChevronRight v-else class="size-3.5 text-muted-foreground" />
                    {{ baseImage }}
                  </span>
                  <Badge variant="outline" class="font-mono text-[10px]">
                    {{ tagsFor(baseImage).length }}{{ tagsTruncated[baseImage] ? '+' : '' }}
                  </Badge>
                </button>
                <div v-if="expandedImages.has(baseImage)" class="border-t border-border bg-muted/20 px-6 py-2">
                  <div v-if="loadingTags.has(baseImage)" class="flex items-center gap-2 py-1 text-xs text-muted-foreground">
                    <Spinner class="size-3.5" />
                    Loading tags…
                  </div>
                  <div v-else-if="tagsFor(baseImage).length" class="flex flex-col gap-1.5">
                    <label
                      v-for="tag in tagsFor(baseImage)"
                      :key="`${baseImage}:${tag}`"
                      class="flex items-center gap-2.5 py-0.5"
                      :class="isAlreadyRegistered(baseImage, tag) ? 'cursor-default opacity-60' : 'cursor-pointer'"
                    >
                      <Checkbox
                        :model-value="isAlreadyRegistered(baseImage, tag) || selected.has(`${baseImage}:${tag}`)"
                        :disabled="isAlreadyRegistered(baseImage, tag)"
                        @update:model-value="(val) => toggleItem(`${baseImage}:${tag}`, val)"
                      />
                      <span class="font-mono text-xs text-foreground">{{ tag }}</span>
                    </label>
                  </div>
                  <p v-else class="py-1 text-xs text-muted-foreground">
                    {{ t('registries.discoverEmpty') }}
                  </p>
                </div>
              </div>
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
              <EmptyTitle>{{ t('registries.discoverEmpty') }}</EmptyTitle>
            </EmptyHeader>
          </Empty>
        </template>
      </div>
    </SheetContent>
  </Sheet>
</template>
