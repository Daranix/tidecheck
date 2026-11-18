<script setup lang="ts">
import { onMounted, shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import Button from '@/components/ui/Button.vue'
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
import { useTidecheckI18n } from '@/i18n'
import { useRepositoriesStore } from '@/stores/repositories'
import type { RepositoryType } from '@/api/types'

const repositories = useRepositoriesStore()
const { t } = useTidecheckI18n()
const name = shallowRef('')
const url = shallowRef('')
const repositoryType = shallowRef<RepositoryType>('GENERIC')
const credential = shallowRef('')

onMounted(() => {
  void repositories.load()
  void repositories.loadTypes()
})

function typeLabel(type: RepositoryType): string {
  const translated = t(`repositories.types.${type}`)
  return translated.startsWith('repositories.types.') ? type : translated
}

async function create(): Promise<void> {
  if (!name.value.trim() || !url.value.trim()) return
  try {
    await repositories.create({
      name: name.value.trim(),
      url: url.value.trim(),
      repositoryType: repositoryType.value,
      credential: credential.value,
    })
    name.value = ''
    url.value = ''
    credential.value = ''
    toast.success(t('repositories.saved'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}

async function validate(id: number): Promise<void> {
  try {
    const result = await repositories.validate(id)
    toast[result.valid ? 'success' : 'error'](result.message)
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}

async function remove(id: number): Promise<void> {
  try {
    await repositories.remove(id)
    toast.success(t('repositories.removed'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}
</script>

<template>
  <div class="p-8">
    <PageHeader
      :title="t('repositories.title')"
      :description="t('repositories.description')"
    />
    <p v-if="repositories.error" role="alert" class="mb-4 text-sm text-red-600">
      {{ repositories.error }}
    </p>

    <Card class="p-5">
      <form class="grid gap-3 md:grid-cols-2" @submit.prevent="create">
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('repositories.name') }}</span>
          <input v-model="name" required class="rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('repositories.registryUrl') }}</span>
          <input v-model="url" required placeholder="https://registry.example.com" class="rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('repositories.type') }}</span>
          <select v-model="repositoryType" class="rounded-md border border-slate-300 px-3 py-2 text-sm">
            <option v-for="type in repositories.types" :key="type" :value="type">
              {{ t(`repositories.types.${type}`) }}
            </option>
          </select>
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('repositories.credential') }}</span>
          <input v-model="credential" type="password" autocomplete="off" class="rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <div>
          <Button type="submit" :disabled="repositories.loading">{{ t('repositories.add') }}</Button>
        </div>
      </form>
    </Card>

    <Card class="mt-6 p-5">
      <p v-if="!repositories.items.length" class="text-sm text-slate-500">
        {{ t('repositories.empty') }}
      </p>
      <table v-else class="w-full text-left text-sm">
        <thead class="text-xs uppercase text-slate-400">
          <tr>
            <th class="pb-2">{{ t('repositories.name') }}</th>
            <th class="pb-2">{{ t('repositories.url') }}</th>
            <th class="pb-2">{{ t('repositories.type') }}</th>
            <th class="pb-2">{{ t('repositories.credentialColumn') }}</th>
            <th class="pb-2"></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="repository in repositories.items" :key="repository.id" class="border-t border-slate-100">
            <td class="py-2 text-slate-800">{{ repository.name }}</td>
            <td class="py-2 text-slate-600">{{ repository.url }}</td>
            <td class="py-2 text-slate-600">{{ typeLabel(repository.repositoryType) }}</td>
            <td class="py-2 font-mono text-xs text-slate-500">
              {{ repository.credentialFingerprint ?? t('repositories.anonymous') }}
            </td>
            <td class="py-2 text-right">
              <div class="flex justify-end gap-2">
                <Button variant="outline" size="sm" @click="validate(repository.id)">
                  {{ t('repositories.validate') }}
                </Button>
                <Button variant="outline" size="sm" @click="remove(repository.id)">
                  {{ t('repositories.remove') }}
                </Button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </Card>
  </div>
</template>
