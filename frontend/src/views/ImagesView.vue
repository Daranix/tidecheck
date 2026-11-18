<script setup lang="ts">
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
</script>

<template>
  <div class="p-8">
    <PageHeader
      title="Images"
      description="Container images ingested from registries or docker-archive files."
    />
    <Card class="p-6">
      <p class="text-sm text-slate-500">No images yet. Image ingestion arrives in the next work unit.</p>
    </Card>
  </div>
</template>
