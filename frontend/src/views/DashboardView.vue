<script setup lang="ts">
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'

const metrics = [
  { label: 'Images tracked', value: '—', hint: 'Connect a repository to begin' },
  { label: 'Open findings', value: '—', hint: 'Run a scan to populate' },
  { label: 'Critical findings', value: '—', hint: 'Requires immediate attention' },
  { label: 'Scheduled scans', value: '—', hint: 'Automated recurring scans' },
]
</script>

<template>
  <div class="p-8">
    <PageHeader title="Dashboard" description="Overview of your container security posture." />
    <div class="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <Card v-for="metric in metrics" :key="metric.label" class="p-5">
        <p class="text-sm text-slate-500">{{ metric.label }}</p>
        <p class="mt-2 text-3xl font-semibold text-slate-900">{{ metric.value }}</p>
        <p class="mt-1 text-xs text-slate-400">{{ metric.hint }}</p>
      </Card>
    </div>
  </div>
</template>
