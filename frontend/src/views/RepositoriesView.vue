<script setup lang="ts">
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
</script>

<template>
  <div class="p-8">
    <PageHeader
      title="Repositories"
      description="Registry connections used to pull and inspect images."
    />
    <Card class="p-6">
      <p class="text-sm text-slate-500">No repositories configured yet.</p>
    </Card>
  </div>
</template>
