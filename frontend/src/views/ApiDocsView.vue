<script setup lang="ts">
import { ExternalLink, FileCode2 } from '@lucide/vue'
import PageHeader from '@/components/PageHeader.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { useTidecheckI18n } from '@/i18n'
import { appUrl } from '@/lib/basePath'

const { t } = useTidecheckI18n()
</script>

<template>
  <div class="flex h-[calc(100dvh-3.5rem)] w-full flex-col gap-4 p-6 lg:h-dvh lg:p-8">
    <PageHeader :title="t('apiDocs.title')" :description="t('apiDocs.description')">
      <template #actions>
        <Badge variant="outline" class="font-mono text-xs">
          {{ t('apiDocs.mcpEndpointLabel') }}
        </Badge>
        <Button as-child variant="outline" size="sm">
          <a :href="appUrl('/q/openapi?format=json')" target="_blank" rel="noopener noreferrer">
            <FileCode2 data-icon="inline-start" aria-hidden="true" />
            {{ t('apiDocs.openapiJson') }}
          </a>
        </Button>
        <Button as-child variant="outline" size="sm">
          <a :href="appUrl('/q/openapi?format=yaml')" target="_blank" rel="noopener noreferrer">
            <FileCode2 data-icon="inline-start" aria-hidden="true" />
            {{ t('apiDocs.openapiYaml') }}
          </a>
        </Button>
        <Button as-child size="sm">
          <a :href="appUrl('/q/swagger-ui/')" target="_blank" rel="noopener noreferrer">
            <ExternalLink data-icon="inline-start" aria-hidden="true" />
            {{ t('apiDocs.openNewTab') }}
          </a>
        </Button>
      </template>
    </PageHeader>

    <iframe
      :src="appUrl('/q/swagger-ui/')"
      :title="t('apiDocs.iframeTitle')"
      class="min-h-[540px] w-full flex-1 rounded-lg border border-border bg-background"
    />
  </div>
</template>
