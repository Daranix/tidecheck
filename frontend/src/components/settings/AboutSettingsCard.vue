<script setup lang="ts">
import { Info } from '@lucide/vue'
import { computed } from 'vue'
import type { AiProviderMode } from '@/api/types'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Badge } from '@/components/ui/badge'
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { useTidecheckI18n } from '@/i18n'
import { useSettingsStore } from '@/stores/settings'

const MODE_LABEL_KEYS: Record<AiProviderMode, 'none' | 'openaiCompatible'> = {
  none: 'none',
  'openai-compatible': 'openaiCompatible',
}

const settings = useSettingsStore()
const { t } = useTidecheckI18n()

const providerModeLabel = computed(() =>
  t(`settings.ai.modes.${MODE_LABEL_KEYS[settings.data.ai.mode]}`),
)

const activeModelLabel = computed(() => {
  if (settings.data.ai.mode === 'openai-compatible') {
    return settings.data.ai.modelId || t('common.noValue')
  }
  return t('common.noValue')
})
</script>

<template>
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
</template>
