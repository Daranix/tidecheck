<script setup lang="ts">
import { AlertCircle, Info, RefreshCw } from '@lucide/vue'
import { computed, onMounted } from 'vue'
import type { AiProviderMode } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import AiProviderSettingsCard from '@/components/settings/AiProviderSettingsCard.vue'
import AppearanceSettingsCard from '@/components/settings/AppearanceSettingsCard.vue'
import GeneralSettingsCard from '@/components/settings/GeneralSettingsCard.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { useTidecheckI18n } from '@/i18n'
import { BUILTIN_LOCAL_MODEL_ID } from '@/lib/ai/types'
import { useSettingsStore } from '@/stores/settings'

const MODE_LABEL_KEYS: Record<AiProviderMode, 'none' | 'builtin' | 'openaiCompatible'> = {
  none: 'none',
  builtin: 'builtin',
  'openai-compatible': 'openaiCompatible',
}

const settings = useSettingsStore()
const { t } = useTidecheckI18n()

onMounted(() => {
  void settings.ensureLoaded()
})

const providerModeLabel = computed(() =>
  t(`settings.ai.modes.${MODE_LABEL_KEYS[settings.data.ai.mode]}`),
)

const activeModelLabel = computed(() => {
  if (settings.data.ai.mode === 'openai-compatible') {
    return settings.data.ai.modelId || t('common.noValue')
  }
  if (settings.data.ai.mode === 'builtin') {
    return BUILTIN_LOCAL_MODEL_ID
  }
  return t('common.noValue')
})
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader :title="t('settings.title')" :description="t('settings.description')" />

    <Alert v-if="settings.error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription class="flex flex-wrap items-center justify-between gap-2">
        <span>{{ settings.error }}</span>
        <Button type="button" variant="outline" size="sm" @click="settings.refresh()">
          <RefreshCw data-icon="inline-start" aria-hidden="true" />
          {{ t('settings.retry') }}
        </Button>
      </AlertDescription>
    </Alert>

    <Alert v-if="!settings.isAdmin">
      <Info aria-hidden="true" />
      <AlertDescription>{{ t('settings.adminOnlyHint') }}</AlertDescription>
    </Alert>

    <div v-if="settings.loading && !settings.loaded" class="grid gap-6">
      <Card v-for="idx in 3" :key="idx">
        <CardHeader>
          <Skeleton class="h-5 w-40" />
          <Skeleton class="h-4 w-72" />
        </CardHeader>
        <CardContent class="flex flex-col gap-3">
          <Skeleton class="h-9 w-full" />
          <Skeleton class="h-9 w-2/3" />
        </CardContent>
      </Card>
    </div>

    <div v-else class="grid gap-6">
      <GeneralSettingsCard />
      <AiProviderSettingsCard />
      <AppearanceSettingsCard />

      <Card>
        <CardHeader>
          <CardTitle class="flex items-center gap-2">
            <Info class="size-4 text-muted-foreground" aria-hidden="true" />
            {{ t('settings.about.title') }}
          </CardTitle>
          <CardDescription>{{ t('settings.about.description') }}</CardDescription>
        </CardHeader>
        <CardContent>
          <dl class="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">
                {{ t('settings.about.application') }}
              </dt>
              <dd class="text-sm font-medium text-foreground">{{ t('app.name') }}</dd>
            </div>
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">
                {{ t('settings.about.providerMode') }}
              </dt>
              <dd>
                <Badge variant="outline">{{ providerModeLabel }}</Badge>
              </dd>
            </div>
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">
                {{ t('settings.about.activeModel') }}
              </dt>
              <dd class="font-mono text-xs text-foreground">{{ activeModelLabel }}</dd>
            </div>
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">
                {{ t('settings.about.lastUpdated') }}
              </dt>
              <dd class="text-xs text-muted-foreground">
                <template v-if="settings.data.updatedAt">
                  <TimestampCell :value="settings.data.updatedAt" mode="datetime" />
                  <span v-if="settings.data.updatedBy">
                    · {{ settings.data.updatedBy }}
                  </span>
                </template>
                <span v-else>{{ t('settings.about.neverUpdated') }}</span>
              </dd>
            </div>
          </dl>
        </CardContent>
      </Card>
    </div>
  </div>
</template>
