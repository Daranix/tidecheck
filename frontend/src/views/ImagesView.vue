<script setup lang="ts">
import { onMounted, shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
import Button from '@/components/ui/Button.vue'
import { useImagesStore } from '@/stores/images'

const images = useImagesStore()
const reference = shallowRef('')
const architecture = shallowRef('amd64')

onMounted(() => void images.load())

async function register(): Promise<void> {
  if (!reference.value.trim()) return
  try {
    await images.register(reference.value.trim(), architecture.value)
    reference.value = ''
    toast.success('Image registered')
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}

async function remove(id: number): Promise<void> {
  try {
    await images.remove(id)
    toast.success('Image removed')
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}
</script>

<template>
  <div class="p-8">
    <PageHeader
      title="Images"
      description="Container images ingested from registries or docker-archive files."
    />
    <p v-if="images.error" role="alert" class="mb-4 text-sm text-red-600">{{ images.error }}</p>

    <Card class="p-5">
      <form class="flex flex-wrap items-end gap-3" @submit.prevent="register">
        <label class="flex flex-1 flex-col gap-1 text-sm">
          <span class="text-slate-600">Image reference</span>
          <input
            v-model="reference"
            required
            placeholder="registry.example.com/app:1.0"
            class="rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">Architecture</span>
          <select v-model="architecture" class="rounded-md border border-slate-300 px-3 py-2 text-sm">
            <option value="amd64">amd64</option>
            <option value="arm64">arm64</option>
          </select>
        </label>
        <Button type="submit" :disabled="images.loading">Register image</Button>
      </form>
    </Card>

    <Card class="mt-6 p-5">
      <h2 class="text-sm font-semibold text-slate-900">Tracked images</h2>
      <p v-if="!images.items.length" class="mt-4 text-sm text-slate-500">
        No images yet. Register a reference to begin.
      </p>
      <table v-else class="mt-4 w-full text-left text-sm">
        <thead class="text-xs uppercase text-slate-400">
          <tr>
            <th class="pb-2">Reference</th><th class="pb-2">Digest</th>
            <th class="pb-2">Arch</th><th class="pb-2"></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="image in images.items" :key="image.id" class="border-t border-slate-100">
            <td class="py-2 text-slate-800">{{ image.reference }}</td>
            <td class="py-2 font-mono text-xs text-slate-500">{{ image.digest ?? '—' }}</td>
            <td class="py-2 text-slate-600">{{ image.architecture }}</td>
            <td class="py-2 text-right">
              <Button variant="outline" size="sm" @click="remove(image.id)">Remove</Button>
            </td>
          </tr>
        </tbody>
      </table>
    </Card>
  </div>
</template>
