<script setup lang="ts">
import { shallowRef, watch } from 'vue'
import type { CodeSourceUpdateInput, CodeSourceView } from '@/api/types'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Checkbox } from '@/components/ui/checkbox'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useTidecheckI18n } from '@/i18n'

const props = defineProps<{
  source: CodeSourceView
  saving: boolean
}>()

const emit = defineEmits<{
  save: [input: CodeSourceUpdateInput]
}>()

const { t } = useTidecheckI18n()
const codeSourceUrl = shallowRef(props.source.codeSourceUrl ?? '')
const codeSourceBranch = shallowRef(props.source.codeSourceBranch || 'main')
const codeCredential = shallowRef('')
const clearCodeCredential = shallowRef(false)

watch(
  () => [props.source.codeSourceUrl, props.source.codeSourceBranch] as const,
  ([url, branch]) => {
    codeSourceUrl.value = url ?? ''
    codeSourceBranch.value = branch || 'main'
  },
)

function save(): void {
  const input: CodeSourceUpdateInput = {
    codeSourceUrl: codeSourceUrl.value.trim() || null,
    codeSourceBranch: codeSourceBranch.value.trim() || 'main',
  }
  if (clearCodeCredential.value) input.clearCodeCredential = true
  else if (codeCredential.value) input.codeCredential = codeCredential.value
  emit('save', input)
  codeCredential.value = ''
  clearCodeCredential.value = false
}
</script>

<template>
  <Card>
    <CardHeader>
      <CardTitle>{{ t('repositories.codeSourceTitle') }}</CardTitle>
      <CardDescription>{{ t('repositories.codeSourceDescription') }}</CardDescription>
    </CardHeader>
    <CardContent>
      <form class="grid gap-4 md:grid-cols-2" @submit.prevent="save">
        <div class="grid gap-2">
          <Label for="code-source-url">{{ t('repositories.codeSourceUrl') }}</Label>
          <Input
            id="code-source-url"
            v-model="codeSourceUrl"
            :aria-label="t('repositories.codeSourceUrl')"
            autocomplete="url"
          />
        </div>
        <div class="grid gap-2">
          <Label for="code-source-branch">{{ t('repositories.codeSourceBranch') }}</Label>
          <Input
            id="code-source-branch"
            v-model="codeSourceBranch"
            :aria-label="t('repositories.codeSourceBranch')"
            autocomplete="off"
          />
        </div>
        <div class="grid gap-2">
          <Label for="code-source-credential">{{ t('repositories.codeCredential') }}</Label>
          <Input
            id="code-source-credential"
            v-model="codeCredential"
            type="password"
            :aria-label="t('repositories.codeCredential')"
            autocomplete="new-password"
          />
          <p class="text-xs text-muted-foreground">{{ t('repositories.codeCredentialHint') }}</p>
        </div>
        <label class="flex items-center gap-2 self-start text-sm text-muted-foreground">
          <Checkbox
            :model-value="clearCodeCredential"
            @update:model-value="(value) => clearCodeCredential = value === true"
          />
          {{ t('repositories.clearCodeCredential') }}
        </label>
        <div class="md:col-span-2">
          <Button
            type="submit"
            :disabled="saving"
            :aria-label="t('repositories.saveCodeSource')"
          >
            {{ saving ? t('repositories.savingCodeSource') : t('repositories.saveCodeSource') }}
          </Button>
        </div>
      </form>
    </CardContent>
  </Card>
</template>
