<script setup lang="ts">
import { Check, Container, Layers, Search } from '@lucide/vue'
import { computed, shallowRef, watch } from 'vue'
import type { ImageView } from '@/api/types'
import TablePagination from '@/components/shared/TablePagination.vue'
import { Badge } from '@/components/ui/badge'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  Empty,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import {
  InputGroup,
  InputGroupAddon,
  InputGroupInput,
} from '@/components/ui/input-group'
import { Separator } from '@/components/ui/separator'
import { usePagination } from '@/composables/usePagination'
import { useTidecheckI18n } from '@/i18n'
import { cn } from '@/lib/utils'

const open = defineModel<boolean>('open', { default: false })

const { modelValue = null, images } = defineProps<{
  modelValue?: string | null
  images: ImageView[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: string | null]
}>()

const { t } = useTidecheckI18n()

const searchQuery = shallowRef('')

const filteredImages = computed(() => {
  const query = searchQuery.value.trim().toLowerCase()
  if (!query) return images
  return images.filter(
    (img) =>
      img.reference.toLowerCase().includes(query)
      || img.architecture.toLowerCase().includes(query)
      || img.sourceType.toLowerCase().includes(query),
  )
})

const {
  page,
  pageSize,
  totalItems,
  totalPages,
  paginatedItems,
} = usePagination(filteredImages, 50)

watch(open, (isOpen) => {
  if (isOpen) {
    searchQuery.value = ''
    page.value = 1
  }
})

watch(searchQuery, () => {
  page.value = 1
})

function choose(value: string | null): void {
  emit('update:modelValue', value)
  open.value = false
}
</script>

<template>
  <Dialog v-model:open="open">
    <DialogContent class="flex max-h-[85vh] flex-col overflow-hidden sm:max-w-xl">
      <DialogHeader>
        <DialogTitle>{{ t('schedules.imagePickerTitle') }}</DialogTitle>
        <DialogDescription>{{ t('schedules.imagePickerDescription') }}</DialogDescription>
      </DialogHeader>

      <InputGroup>
        <InputGroupAddon align="inline-start">
          <Search aria-hidden="true" />
        </InputGroupAddon>
        <InputGroupInput
          id="schedule-image-search"
          v-model="searchQuery"
          type="search"
          :aria-label="t('schedules.imagePickerSearchPlaceholder')"
          :placeholder="t('schedules.imagePickerSearchPlaceholder')"
          autocapitalize="none"
          autocorrect="off"
          spellcheck="false"
        />
      </InputGroup>

      <div
        role="listbox"
        :aria-label="t('schedules.image')"
        class="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto pr-1"
      >
        <button
          type="button"
          role="option"
          data-testid="schedule-image-option-all"
          :aria-label="t('schedules.allImages')"
          :aria-selected="modelValue === null"
          :class="cn(
            'flex w-full items-center justify-between gap-3 rounded-lg border border-border bg-card px-3 py-2.5 text-left transition-colors hover:bg-muted/50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
            modelValue === null && 'border-primary/50 bg-accent/60',
          )"
          @click="choose(null)"
        >
          <span class="flex min-w-0 items-center gap-3">
            <Layers class="size-4 shrink-0 text-primary" aria-hidden="true" />
            <span class="flex min-w-0 flex-col">
              <span class="text-sm font-medium text-foreground">{{ t('schedules.allImages') }}</span>
              <span class="text-xs text-muted-foreground">
                {{ t('schedules.allImagesDescription', { count: images.length }) }}
              </span>
            </span>
          </span>
          <Check v-if="modelValue === null" class="size-4 shrink-0 text-primary" aria-hidden="true" />
        </button>

        <Separator />

        <div
          v-if="paginatedItems.length"
          class="divide-y divide-border overflow-hidden rounded-lg border border-border bg-card"
        >
          <button
            v-for="img in paginatedItems"
            :key="img.id"
            type="button"
            role="option"
            :data-testid="`schedule-image-option-${img.id}`"
            :aria-label="`${img.reference} (${img.architecture})`"
            :aria-selected="modelValue === img.id"
            :class="cn(
              'flex w-full items-center justify-between gap-3 px-3 py-2.5 text-left transition-colors hover:bg-muted/50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
              modelValue === img.id && 'bg-accent/60',
            )"
            @click="choose(img.id)"
          >
            <span class="min-w-0 flex-1 truncate font-mono text-xs font-medium text-foreground">
              {{ img.reference }}
            </span>
            <span class="flex shrink-0 items-center gap-2" aria-hidden="true">
              <Badge variant="outline" class="font-mono text-[11px]">
                {{ img.architecture }}
              </Badge>
              <Badge variant="secondary" class="text-[11px]">
                {{ img.sourceType }}
              </Badge>
              <Check v-if="modelValue === img.id" class="size-4 text-primary" aria-hidden="true" />
            </span>
          </button>
        </div>

        <Empty v-else class="border border-dashed border-border bg-card py-10">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <Container aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>
              {{ images.length ? t('schedules.imagePickerEmpty') : t('images.noImagesForSelect') }}
            </EmptyTitle>
          </EmptyHeader>
        </Empty>
      </div>

      <TablePagination
        v-if="totalPages > 1"
        v-model:page="page"
        v-model:page-size="pageSize"
        :total-items="totalItems"
        :total-pages="totalPages"
      />
    </DialogContent>
  </Dialog>
</template>
