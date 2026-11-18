<script setup lang="ts">
import { onMounted, shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
import Button from '@/components/ui/Button.vue'
import { useTidecheckI18n } from '@/i18n'
import { useImagesStore } from '@/stores/images'

const images = useImagesStore()
const { t } = useTidecheckI18n()
const reference = shallowRef('')
const architecture = shallowRef('amd64')

onMounted(() => void images.load())

async function register(): Promise<void> {
  if (!reference.value.trim()) return
  try {
    await images.register(reference.value.trim(), architecture.value)
    reference.value = ''
    toast.success(t('images.registered'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}

async function remove(id: number): Promise<void> {
  try {
    await images.remove(id)
    toast.success(t('images.removed'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}
</script>

<template>
  <div class="p-8">
    <PageHeader
      :title="t('images.title')"
      :description="t('images.description')"
    />
    <p v-if="images.error" role="alert" class="mb-4 text-sm text-red-600">{{ images.error }}</p>

    <Card class="p-5">
      <form class="flex flex-wrap items-end gap-3" @submit.prevent="register">
        <label class="flex flex-1 flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('images.reference') }}</span>
          <input
            v-model="reference"
            required
            placeholder="registry.example.com/app:1.0"
            class="rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('images.architecture') }}</span>
          <select v-model="architecture" class="rounded-md border border-slate-300 px-3 py-2 text-sm">
            <option value="amd64">amd64</option>
            <option value="arm64">arm64</option>
          </select>
        </label>
        <Button type="submit" :disabled="images.loading">{{ t('images.register') }}</Button>
      </form>
    </Card>

    <Card class="mt-6 p-5">
      <h2 class="text-sm font-semibold text-slate-900">{{ t('images.tracked') }}</h2>
      <p v-if="!images.items.length" class="mt-4 text-sm text-slate-500">
        {{ t('images.empty') }}
      </p>
      <table v-else class="mt-4 w-full text-left text-sm">
        <thead class="text-xs uppercase text-slate-400">
          <tr>
            <th class="pb-2">{{ t('images.referenceColumn') }}</th>
            <th class="pb-2">{{ t('images.digest') }}</th>
            <th class="pb-2">{{ t('images.arch') }}</th>
            <th class="pb-2"></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="image in images.items" :key="image.id" class="border-t border-slate-100">
            <td class="py-2 text-slate-800">{{ image.reference }}</td>
            <td class="py-2 font-mono text-xs text-slate-500">
              {{ image.digest ?? t('common.noValue') }}
            </td>
            <td class="py-2 text-slate-600">{{ image.architecture }}</td>
            <td class="py-2 text-right">
              <Button variant="outline" size="sm" @click="remove(image.id)">
                {{ t('images.remove') }}
              </Button>
            </td>
          </tr>
        </tbody>
      </table>
    </Card>
  </div>
</template>
