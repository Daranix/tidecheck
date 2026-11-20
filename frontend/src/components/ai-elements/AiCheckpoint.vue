<script setup lang="ts">
import { BookmarkCheck, RotateCcw } from '@lucide/vue'
import { Button } from '@/components/ui/button'
import { Marker, MarkerContent, MarkerIcon } from '@/components/ui/marker'
import { useTidecheckI18n } from '@/i18n'

const { checkpointId, label, canRestore = true } = defineProps<{
  checkpointId: string
  label?: string
  canRestore?: boolean
}>()

const emit = defineEmits<{
  restore: [checkpointId: string]
}>()

const { t } = useTidecheckI18n()
</script>

<template>
  <Marker data-slot="ai-checkpoint" variant="separator" class="my-1">
    <MarkerIcon>
      <BookmarkCheck />
    </MarkerIcon>
    <MarkerContent class="flex items-center gap-2 text-xs">
      <span>{{ label ?? t('aiChat.checkpointRestore') }}</span>
      <Button
        v-if="canRestore"
        type="button"
        variant="ghost"
        size="xs"
        class="h-6 px-2 text-xs"
        @click="emit('restore', checkpointId)"
      >
        <RotateCcw data-icon="inline-start" aria-hidden="true" />
        {{ t('aiChat.checkpointRestore') }}
      </Button>
    </MarkerContent>
  </Marker>
</template>
