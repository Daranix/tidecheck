<script setup lang="ts">
import { ArrowLeft, Code2, History, Pencil, Trash2 } from '@lucide/vue'
import { computed, onMounted, shallowRef, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import type { CodeRepositoryView } from '@/api/types'
import CodeAnalysisHistorySheet from '@/components/codeRepositories/CodeAnalysisHistorySheet.vue'
import CodeRepositoryFormSheet from '@/components/codeRepositories/CodeRepositoryFormSheet.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import { useCodeRepositoriesStore } from '@/stores/codeRepositories'

const route = useRoute()
const router = useRouter()
const codeRepositories = useCodeRepositoriesStore()
const { t } = useTidecheckI18n()

const codeRepositoryId = computed(() => Number(route.params.id))
const repository = computed<CodeRepositoryView | null>(
  () => codeRepositories.items.find((item) => item.id === codeRepositoryId.value) ?? null,
)
const analysisFindingId = computed(() => {
  const value = route.query.analysisFindingId
  return typeof value === 'string' ? value : null
})

const analysisHistoryOpen = shallowRef(Boolean(analysisFindingId.value))
const analysisStarting = shallowRef(false)
const formOpen = shallowRef(false)
const deleteDialogOpen = shallowRef(false)
const deleting = shallowRef(false)

onMounted(() => {
  if (!repository.value) void codeRepositories.load()
})

watch(analysisFindingId, (findingId, previousId) => {
  if (findingId) analysisHistoryOpen.value = true
  else if (previousId) analysisHistoryOpen.value = false
})

watch(analysisHistoryOpen, (isOpen, wasOpen) => {
  if (!isOpen && wasOpen && analysisFindingId.value) {
    const query = { ...route.query }
    delete query.analysisFindingId
    void router.replace({ query })
  }
})

async function startCodeAnalysis(): Promise<void> {
  if (!repository.value || analysisStarting.value) return
  analysisStarting.value = true
  try {
    await codeRepositories.runCodeAnalysis(repository.value.id)
    analysisHistoryOpen.value = true
    toast.success(t('codeRepositories.codeAnalysisStarted'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('codeRepositories.analyzeCode'))
  } finally {
    analysisStarting.value = false
  }
}

function openEdit(): void {
  formOpen.value = true
}

async function confirmDelete(): Promise<void> {
  if (!repository.value) return
  deleting.value = true
  try {
    await codeRepositories.remove(repository.value.id)
    deleteDialogOpen.value = false
    toast.success(t('codeRepositories.removed'))
    await router.push({ name: 'code-repositories' })
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('codeRepositories.deleteTitle'))
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <div class="flex flex-wrap items-center justify-between gap-4">
      <div class="flex flex-col gap-2">
        <RouterLink
          to="/code-repositories"
          class="inline-flex w-fit items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft class="size-3.5" aria-hidden="true" />
          {{ t('nav.codeRepositories') }}
        </RouterLink>
        <div class="flex flex-wrap items-center gap-2.5">
          <Code2 class="size-5 text-muted-foreground" aria-hidden="true" />
          <h1 class="text-xl font-semibold tracking-tight text-foreground">
            {{ repository?.name ?? `#${codeRepositoryId}` }}
          </h1>
          <Badge v-if="repository" variant="outline" class="font-mono">
            {{ repository.branch }}
          </Badge>
        </div>
        <p class="text-sm text-muted-foreground">{{ t('codeRepositories.detailDescription') }}</p>
      </div>

      <div v-if="repository" class="flex flex-wrap items-center gap-2">
        <Button
          type="button"
          :disabled="analysisStarting"
          :aria-label="t('codeRepositories.analyzeCode')"
          @click="startCodeAnalysis"
        >
          <Spinner v-if="analysisStarting" data-icon="inline-start" />
          <Code2 v-else data-icon="inline-start" aria-hidden="true" />
          {{
            analysisStarting ? t('codeRepositories.analyzingCode') : t('codeRepositories.analyzeCode')
          }}
        </Button>
        <Button
          type="button"
          variant="outline"
          :aria-label="t('codeRepositories.codeAnalysisHistoryTitle')"
          @click="analysisHistoryOpen = true"
        >
          <History data-icon="inline-start" aria-hidden="true" />
          {{ t('codeRepositories.codeAnalysisHistoryTitle') }}
        </Button>
        <Button type="button" variant="outline" @click="openEdit">
          <Pencil data-icon="inline-start" aria-hidden="true" />
          {{ t('codeRepositories.edit') }}
        </Button>
        <Button
          type="button"
          variant="ghost"
          class="text-destructive hover:text-destructive"
          @click="deleteDialogOpen = true"
        >
          <Trash2 data-icon="inline-start" aria-hidden="true" />
          {{ t('common.remove') }}
        </Button>
      </div>
    </div>

    <div class="grid grid-cols-2 gap-4 lg:grid-cols-4">
      <Card class="col-span-2">
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('codeRepositories.gitUrl') }}</p>
          <Skeleton v-if="codeRepositories.loading && !repository" class="mt-1 h-5 w-48" />
          <p v-else class="mt-1 truncate font-mono text-xs text-foreground" :title="repository?.gitUrl">
            {{ repository?.gitUrl ?? t('common.noValue') }}
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('codeRepositories.branch') }}</p>
          <Skeleton v-if="codeRepositories.loading && !repository" class="mt-1 h-5 w-20" />
          <p v-else class="mt-1 font-mono text-sm font-medium text-foreground">
            {{ repository?.branch ?? t('common.noValue') }}
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('codeRepositories.credential') }}</p>
          <Skeleton v-if="codeRepositories.loading && !repository" class="mt-1 h-5 w-20" />
          <p v-else class="mt-1 font-mono text-xs text-foreground">
            {{
              repository?.credentialFingerprint
                ? repository.credentialFingerprint.slice(0, 12)
                : t('registries.anonymous')
            }}
          </p>
        </CardContent>
      </Card>
    </div>

    <CodeRepositoryFormSheet v-if="repository" v-model:open="formOpen" :repository="repository" />
    <CodeAnalysisHistorySheet
      v-if="repository"
      v-model:open="analysisHistoryOpen"
      :code-repository-id="repository.id"
      :finding-id="analysisFindingId"
    />
    <ConfirmDeleteDialog
      v-model:open="deleteDialogOpen"
      :title="t('codeRepositories.deleteTitle')"
      :description="t('codeRepositories.deleteDescription', { name: repository?.name ?? '' })"
      :pending="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>
