<script setup lang="ts">
import { AlertCircle, Info, RefreshCw } from '@lucide/vue'
import { computed, onMounted, watch } from 'vue'
import type { AcceptableValue } from 'reka-ui'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '@/components/PageHeader.vue'
import AboutSettingsCard from '@/components/settings/AboutSettingsCard.vue'
import AiProviderSettingsCard from '@/components/settings/AiProviderSettingsCard.vue'
import ApiKeysSettingsCard from '@/components/settings/ApiKeysSettingsCard.vue'
import AppearanceSettingsCard from '@/components/settings/AppearanceSettingsCard.vue'
import BrandingSettingsCard from '@/components/settings/BrandingSettingsCard.vue'
import GeneralSettingsCard from '@/components/settings/GeneralSettingsCard.vue'
import ScanConcurrencyCard from '@/components/settings/ScanConcurrencyCard.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardHeader,
} from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { useTidecheckI18n } from '@/i18n'
import { useSettingsStore } from '@/stores/settings'

const settings = useSettingsStore()
const { t } = useTidecheckI18n()
const route = useRoute()
const router = useRouter()

type SettingsTab = 'general' | 'ai' | 'apiKeys' | 'reports'

const SETTINGS_TABS: readonly SettingsTab[] = [
  'general',
  'reports',
  'ai',
  'apiKeys',
]

const SETTINGS_TAB_PATHS: Record<SettingsTab, string> = {
  general: 'general',
  reports: 'reports',
  ai: 'ai',
  apiKeys: 'api-keys',
}

const SETTINGS_TABS_BY_PATH: Record<string, SettingsTab> = {
  general: 'general',
  reports: 'reports',
  ai: 'ai',
  'api-keys': 'apiKeys',
  appearance: 'general',
  about: 'general',
}

function isSettingsTab(value: string): value is SettingsTab {
  return SETTINGS_TABS.some((tab) => tab === value)
}

const activeTab = computed<SettingsTab>(() => {
  const tabPath = route.params.tab
  return typeof tabPath === 'string' ? SETTINGS_TABS_BY_PATH[tabPath] ?? 'general' : 'general'
})

watch(
  () => route.params.tab,
  (tab) => {
    if (tab === 'appearance' || tab === 'about') {
      void router.replace({
        name: 'settings',
        params: { tab: 'general' },
        query: route.query,
      })
    }
  },
  { immediate: true },
)

function onTabChange(value: AcceptableValue): void {
  if (typeof value !== 'string' || !isSettingsTab(value)) return
  if (value === activeTab.value) return

  void router.push({
    name: 'settings',
    params: { tab: SETTINGS_TAB_PATHS[value] },
    query: route.query,
  })
}

onMounted(() => {
  void settings.ensureLoaded()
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

    <Tabs
      v-else
      :model-value="activeTab"
      :unmount-on-hide="false"
      class="gap-4"
      @update:model-value="onTabChange"
    >
      <div class="-mx-1 overflow-x-auto px-1 pb-1">
        <TabsList class="w-max min-w-full" :aria-label="t('settings.title')">
          <TabsTrigger value="general">{{ t('settings.tabs.general') }}</TabsTrigger>
          <TabsTrigger value="reports">{{ t('settings.tabs.reports') }}</TabsTrigger>
          <TabsTrigger value="ai">{{ t('settings.tabs.ai') }}</TabsTrigger>
          <TabsTrigger value="apiKeys">{{ t('settings.tabs.apiKeys') }}</TabsTrigger>
        </TabsList>
      </div>

      <TabsContent value="general" class="mt-0">
        <div class="grid gap-6">
          <GeneralSettingsCard />
          <ScanConcurrencyCard />
          <AppearanceSettingsCard />
          <AboutSettingsCard />
        </div>
      </TabsContent>

      <TabsContent value="reports" class="mt-0">
        <BrandingSettingsCard />
      </TabsContent>

      <TabsContent value="ai" class="mt-0">
        <AiProviderSettingsCard />
      </TabsContent>

      <TabsContent value="apiKeys" class="mt-0">
        <ApiKeysSettingsCard />
      </TabsContent>

    </Tabs>
  </div>
</template>
