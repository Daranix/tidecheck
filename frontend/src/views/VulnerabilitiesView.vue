<script setup lang="ts">
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
</script>

<template>
  <div class="p-8">
    <PageHeader
      title="Vulnerabilities"
      description="Normalized findings from Trivy, Grype, Syft and Dockle."
    />
    <Card class="p-6">
      <p class="text-sm text-slate-500">No findings yet. Scan results appear after the first scan.</p>
    </Card>
  </div>
</template>
