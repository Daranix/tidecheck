<script setup lang="ts">
import { Check, ShieldAlert, X } from '@lucide/vue'
import { computed } from 'vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { useTidecheckI18n } from '@/i18n'

export type ConfirmationState = 'approval-requested' | 'approval-responded' | 'output-denied'

const {
  approvalId,
  toolName,
  input,
  state,
  approved,
  disabled = false,
} = defineProps<{
  approvalId: string
  toolName: string
  input: unknown
  state: ConfirmationState
  approved?: boolean
  disabled?: boolean
}>()

const emit = defineEmits<{
  approve: [approvalId: string]
  deny: [approvalId: string]
}>()

const { t } = useTidecheckI18n()

const formattedInput = computed(() => {
  try {
    return JSON.stringify(input ?? {}, null, 2)
  } catch {
    return String(input ?? '')
  }
})

const statusLabel = computed(() => {
  if (state === 'approval-requested') return t('aiChat.confirmationPending')
  if (state === 'output-denied' || approved === false) return t('aiChat.confirmationDenied')
  return t('aiChat.confirmationApproved')
})

const badgeVariant = computed<'outline' | 'secondary' | 'destructive'>(() => {
  if (state === 'output-denied' || approved === false) return 'destructive'
  if (state === 'approval-responded') return 'secondary'
  return 'outline'
})
</script>

<template>
  <Card data-slot="ai-confirmation" class="gap-3 py-4">
    <CardHeader class="px-4 py-0">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex items-center gap-2">
          <ShieldAlert class="size-4 text-primary" aria-hidden="true" />
          <CardTitle class="text-sm">{{ t('aiChat.confirmationTitle') }}</CardTitle>
        </div>
        <Badge :variant="badgeVariant">{{ statusLabel }}</Badge>
      </div>
      <CardDescription class="font-mono text-xs">
        {{ toolName }}
      </CardDescription>
    </CardHeader>

    <CardContent class="px-4 py-0">
      <pre class="overflow-x-auto border border-border bg-muted/50 p-3 font-mono text-xs text-foreground">{{ formattedInput }}</pre>
    </CardContent>

    <CardFooter v-if="state === 'approval-requested'" class="justify-end gap-2 px-4 py-0">
      <Button
        type="button"
        variant="outline"
        size="sm"
        :disabled="disabled"
        @click="emit('deny', approvalId)"
      >
        <X data-icon="inline-start" aria-hidden="true" />
        {{ t('aiChat.confirmationDeny') }}
      </Button>
      <Button
        type="button"
        size="sm"
        :disabled="disabled"
        @click="emit('approve', approvalId)"
      >
        <Check data-icon="inline-start" aria-hidden="true" />
        {{ t('aiChat.confirmationApprove') }}
      </Button>
    </CardFooter>
  </Card>
</template>
