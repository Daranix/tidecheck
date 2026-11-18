<script setup lang="ts">
import { Compass } from '@lucide/vue'
import { RouterLink } from 'vue-router'
import { Button } from '@/components/ui/button'
import {
  Empty,
  EmptyContent,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { useTidecheckI18n } from '@/i18n'

const { t } = useTidecheckI18n()
</script>

<template>
  <div class="flex min-h-[70vh] items-center justify-center p-6">
    <Empty class="max-w-md border border-border bg-card">
      <EmptyHeader>
        <EmptyMedia variant="icon">
          <Compass aria-hidden="true" />
        </EmptyMedia>
        <EmptyTitle>{{ t('notFound.title') }}</EmptyTitle>
        <EmptyDescription>{{ t('notFound.description') }}</EmptyDescription>
      </EmptyHeader>
      <EmptyContent>
        <Button as-child>
          <RouterLink to="/">{{ t('notFound.backHome') }}</RouterLink>
        </Button>
      </EmptyContent>
    </Empty>
  </div>
</template>
