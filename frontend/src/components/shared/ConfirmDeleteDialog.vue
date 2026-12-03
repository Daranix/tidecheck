<script setup lang="ts">
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { buttonVariants } from '@/components/ui/button'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'

const open = defineModel<boolean>('open', { default: false })

const { title, description, confirmLabel, pending = false } = defineProps<{
  title: string
  description: string
  confirmLabel?: string
  pending?: boolean
}>()

const emit = defineEmits<{
  confirm: []
}>()

const { t } = useTidecheckI18n()
</script>

<template>
  <AlertDialog v-model:open="open">
    <AlertDialogContent data-testid="confirm-delete-dialog">
      <AlertDialogHeader>
        <AlertDialogTitle>{{ title }}</AlertDialogTitle>
        <AlertDialogDescription>{{ description }}</AlertDialogDescription>
      </AlertDialogHeader>
      <AlertDialogFooter>
        <AlertDialogCancel data-testid="confirm-delete-cancel" :disabled="pending">
          {{ t('common.cancel') }}
        </AlertDialogCancel>
        <AlertDialogAction
          data-testid="confirm-delete-action"
          :class="buttonVariants({ variant: 'destructive' })"
          :disabled="pending"
          @click="emit('confirm')"
        >
          <Spinner v-if="pending" data-icon="inline-start" />
          {{ confirmLabel ?? t('common.remove') }}
        </AlertDialogAction>
      </AlertDialogFooter>
    </AlertDialogContent>
  </AlertDialog>
</template>
