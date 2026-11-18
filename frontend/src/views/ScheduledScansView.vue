<script setup lang="ts">
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
</script>

<template>
  <div class="p-8">
    <PageHeader
      title="Scheduled Scans"
      description="Recurring scans defined by cron expressions."
    />
    <Card class="p-6">
      <p class="text-sm text-slate-500">No schedules configured yet.</p>
    </Card>
  </div>
</template>
