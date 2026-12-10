<script setup lang="ts">
import {
  AlertCircle,
  Check,
  Copy,
  KeyRound,
  Plus,
  ShieldCheck,
  Trash2,
} from '@lucide/vue'
import type { AcceptableValue } from 'reka-ui'
import { computed, onMounted, ref, shallowRef } from 'vue'
import { useTimeoutFn } from '@vueuse/core'
import { toast } from 'vue-sonner'
import type { ApiKeyView, CreatedApiKeyView } from '@/api/types'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Field, FieldLabel } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Spinner } from '@/components/ui/spinner'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n, type MessageKey } from '@/i18n'
import { appUrl } from '@/lib/basePath'
import { useApiKeysStore } from '@/stores/apiKeys'

const apiKeys = useApiKeysStore()
const { t } = useTidecheckI18n()

const keyName = shallowRef('')
const expiryOption = shallowRef<'never' | '30' | '90' | '365'>('never')
const SCOPE_CATALOG = [
  'rest:read',
  'rest:write',
  'rest:admin',
  'mcp:read',
  'mcp:scan',
  'mcp:triage',
  'mcp:schedule',
] as const
const MCP_SCOPES: ReadonlyArray<{ id: string; descriptionKey: MessageKey }> = [
  { id: 'mcp:read', descriptionKey: 'settings.apiKeys.mcpScopeRead' },
  { id: 'mcp:scan', descriptionKey: 'settings.apiKeys.mcpScopeScan' },
  { id: 'mcp:triage', descriptionKey: 'settings.apiKeys.mcpScopeTriage' },
  { id: 'mcp:schedule', descriptionKey: 'settings.apiKeys.mcpScopeSchedule' },
]
const selectedScopes = ref<string[]>(['rest:read'])
const creating = shallowRef(false)
const formError = shallowRef<string | null>(null)
const newlyCreated = shallowRef<CreatedApiKeyView | null>(null)
const copiedSecret = shallowRef(false)
const copiedConfig = shallowRef(false)
const { start: startCopiedSecretReset } = useTimeoutFn(() => {
  copiedSecret.value = false
}, 2000, { immediate: false })
const { start: startCopiedConfigReset } = useTimeoutFn(() => {
  copiedConfig.value = false
}, 2000, { immediate: false })

const revokeOpen = shallowRef(false)
const revokeTarget = shallowRef<ApiKeyView | null>(null)
const revoking = shallowRef(false)

onMounted(() => {
  void apiKeys.load().catch(() => undefined)
})

const mcpOrigin = computed(() => {
  if (typeof window !== 'undefined' && window.location?.origin && window.location.origin !== 'null') {
    return window.location.origin
  }
  return 'http://localhost:8080'
})

const mcpConfigSnippet = computed(() => {
  const token = newlyCreated.value?.secretKey ?? '<YOUR_ADMIN_API_KEY>'
  return JSON.stringify(
    {
      mcpServers: {
        tidecheck: {
          type: 'http',
          url: `${mcpOrigin.value}${appUrl('/api/mcp')}`,
          headers: {
            Authorization: `Bearer ${token}`,
          },
        },
      },
    },
    null,
    2,
  )
})

function onExpiryChange(val: AcceptableValue): void {
  if (val === 'never' || val === '30' || val === '90' || val === '365') {
    expiryOption.value = val
  }
}

async function handleCreate(): Promise<void> {
  if (creating.value) return
  const trimmed = keyName.value.trim()
  if (trimmed.length < 2) {
    formError.value = t('settings.apiKeys.namePlaceholder')
    return
  }
  if (selectedScopes.value.length === 0) {
    formError.value = t('settings.apiKeys.scopesRequired')
    return
  }
  creating.value = true
  formError.value = null
  try {
    const expiresInDays = expiryOption.value === 'never' ? null : Number(expiryOption.value)
    const created = await apiKeys.create({
      name: trimmed,
      expiresInDays,
      scopes: selectedScopes.value,
    })
    newlyCreated.value = created
    keyName.value = ''
    toast.success(t('settings.apiKeys.createdToast'))
  } catch (cause) {
    formError.value = cause instanceof Error ? cause.message : t('settings.saveFailed')
  } finally {
    creating.value = false
  }
}

async function copyText(text: string, kind: 'secret' | 'config'): Promise<void> {
  try {
    if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    }
    if (kind === 'secret') {
      copiedSecret.value = true
      startCopiedSecretReset()
    } else {
      copiedConfig.value = true
      startCopiedConfigReset()
    }
    toast.success(t('common.copied'))
  } catch {
    toast.error(t('common.errorPrefix'))
  }
}

function askRevoke(key: ApiKeyView): void {
  revokeTarget.value = key
  revokeOpen.value = true
}

async function confirmRevoke(): Promise<void> {
  if (!revokeTarget.value || revoking.value) return
  revoking.value = true
  try {
    await apiKeys.revoke(revokeTarget.value.id)
    if (newlyCreated.value?.id === revokeTarget.value.id) {
      newlyCreated.value = null
    }
    revokeOpen.value = false
    revokeTarget.value = null
    toast.success(t('settings.apiKeys.revokedToast'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('settings.saveFailed'))
  } finally {
    revoking.value = false
  }
}
</script>

<template>
  <Card>
    <CardHeader>
      <CardTitle class="flex items-center gap-2">
        <KeyRound class="size-4 text-muted-foreground" aria-hidden="true" />
        {{ t('settings.apiKeys.title') }}
      </CardTitle>
      <CardDescription>{{ t('settings.apiKeys.description') }}</CardDescription>
    </CardHeader>

    <CardContent class="flex flex-col gap-5">
      <template>
        <Alert v-if="formError || apiKeys.error" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ formError || apiKeys.error }}</AlertDescription>
        </Alert>

        <Alert v-if="newlyCreated" class="border-emerald-500/40 bg-emerald-500/5">
          <ShieldCheck class="text-emerald-600 dark:text-emerald-400" aria-hidden="true" />
          <AlertTitle>{{ t('settings.apiKeys.createdTitle') }}</AlertTitle>
          <AlertDescription class="flex flex-col gap-3">
            <p class="text-xs text-muted-foreground">
              {{ t('settings.apiKeys.createdWarning') }}
            </p>
            <div class="flex flex-wrap items-center gap-2">
              <code
                data-testid="new-api-key-secret"
                class="flex-1 rounded border border-border bg-muted px-2.5 py-1.5 font-mono text-xs break-all text-foreground"
              >
                {{ newlyCreated.secretKey }}
              </code>
              <Button
                type="button"
                size="sm"
                variant="outline"
                @click="copyText(newlyCreated.secretKey, 'secret')"
              >
                <Check v-if="copiedSecret" data-icon="inline-start" aria-hidden="true" />
                <Copy v-else data-icon="inline-start" aria-hidden="true" />
                {{ copiedSecret ? t('common.copied') : t('settings.apiKeys.copyKey') }}
              </Button>
              <Button type="button" size="sm" variant="ghost" @click="newlyCreated = null">
                {{ t('settings.apiKeys.dismissKey') }}
              </Button>
            </div>
          </AlertDescription>
        </Alert>

        <form class="flex flex-col gap-3" @submit.prevent="handleCreate">
          <div class="flex flex-col gap-3 sm:flex-row sm:items-end">
            <Field class="flex-1">
              <FieldLabel for="api-key-name">{{ t('settings.apiKeys.nameLabel') }}</FieldLabel>
              <Input
                id="api-key-name"
                v-model="keyName"
                :placeholder="t('settings.apiKeys.namePlaceholder')"
                maxlength="120"
                :disabled="creating"
              />
            </Field>

            <Field class="sm:w-48">
              <FieldLabel for="api-key-expiry">{{ t('settings.apiKeys.expiryLabel') }}</FieldLabel>
              <Select :model-value="expiryOption" :disabled="creating" @update:model-value="onExpiryChange">
                <SelectTrigger id="api-key-expiry" class="w-full">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem value="never">{{ t('settings.apiKeys.expiryNever') }}</SelectItem>
                    <SelectItem value="30">{{ t('settings.apiKeys.expiry30Days') }}</SelectItem>
                    <SelectItem value="90">{{ t('settings.apiKeys.expiry90Days') }}</SelectItem>
                    <SelectItem value="365">{{ t('settings.apiKeys.expiry365Days') }}</SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
            </Field>

            <Button type="submit" :disabled="creating || keyName.trim().length < 2 || selectedScopes.length === 0">
              <Spinner v-if="creating" data-icon="inline-start" />
              <Plus v-else data-icon="inline-start" aria-hidden="true" />
              {{ creating ? t('settings.apiKeys.creatingButton') : t('settings.apiKeys.createButton') }}
            </Button>
          </div>

          <Field>
            <FieldLabel>{{ t('settings.apiKeys.scopesLabel') }}</FieldLabel>
            <div class="flex flex-wrap gap-x-4 gap-y-2">
              <label
                v-for="scope in SCOPE_CATALOG"
                :key="scope"
                class="flex items-center gap-2 text-sm text-muted-foreground"
              >
                <input
                  v-model="selectedScopes"
                  type="checkbox"
                  :value="scope"
                  :disabled="creating"
                  class="size-4 rounded border-border accent-primary"
                />
                <span class="font-mono text-xs">{{ scope }}</span>
              </label>
            </div>
          </Field>
        </form>

        <div class="overflow-x-auto rounded-md border border-border">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>{{ t('settings.apiKeys.nameColumn') }}</TableHead>
                <TableHead>{{ t('settings.apiKeys.prefixColumn') }}</TableHead>
                <TableHead>{{ t('settings.apiKeys.statusColumn') }}</TableHead>
                <TableHead>{{ t('settings.apiKeys.createdByColumn') }}</TableHead>
                <TableHead>{{ t('settings.apiKeys.createdAtColumn') }}</TableHead>
                <TableHead>{{ t('settings.apiKeys.expiresAtColumn') }}</TableHead>
                <TableHead>{{ t('settings.apiKeys.lastUsedColumn') }}</TableHead>
                <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-if="apiKeys.items.length === 0">
                <TableCell colspan="8" class="py-6 text-center text-sm text-muted-foreground">
                  {{ t('settings.apiKeys.empty') }}
                </TableCell>
              </TableRow>
              <TableRow v-for="item in apiKeys.items" :key="item.id">
                <TableCell class="font-medium">{{ item.name }}</TableCell>
                <TableCell class="font-mono text-xs text-muted-foreground">
                  {{ item.keyPrefix }}…
                </TableCell>
                <TableCell>
                  <Badge :variant="item.active ? 'default' : 'secondary'">
                    {{
                      item.active
                        ? t('settings.apiKeys.statusActive')
                        : t('settings.apiKeys.statusRevoked')
                    }}
                  </Badge>
                </TableCell>
                <TableCell class="font-mono text-xs">{{ item.createdBy }}</TableCell>
                <TableCell class="text-xs">
                  <TimestampCell :value="item.createdAt" mode="short" />
                </TableCell>
                <TableCell class="text-xs">
                  <TimestampCell v-if="item.expiresAt" :value="item.expiresAt" mode="short" />
                  <span v-else class="text-muted-foreground">{{ t('settings.apiKeys.neverExpires') }}</span>
                </TableCell>
                <TableCell class="text-xs">
                  <TimestampCell v-if="item.lastUsedAt" :value="item.lastUsedAt" mode="relative" />
                  <span v-else class="text-muted-foreground">{{ t('settings.apiKeys.neverUsed') }}</span>
                </TableCell>
                <TableCell class="text-right">
                  <Button
                    v-if="item.active"
                    type="button"
                    variant="ghost"
                    size="sm"
                    :aria-label="`${t('settings.apiKeys.revokeButton')} ${item.name}`"
                    @click="askRevoke(item)"
                  >
                    <Trash2 class="size-3.5 text-destructive" aria-hidden="true" />
                    <span class="sr-only sm:not-sr-only">{{ t('settings.apiKeys.revokeButton') }}</span>
                  </Button>
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>

        <div class="flex flex-col gap-2 rounded-md border border-border bg-muted/30 p-3.5">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div>
              <p class="text-sm font-medium text-foreground">
                {{ t('settings.apiKeys.mcpConfigTitle') }}
              </p>
              <p class="text-xs text-muted-foreground">
                {{ t('settings.apiKeys.mcpConfigDescription') }}
              </p>
            </div>
            <Button
              type="button"
              size="sm"
              variant="outline"
              @click="copyText(mcpConfigSnippet, 'config')"
            >
              <Check v-if="copiedConfig" data-icon="inline-start" aria-hidden="true" />
              <Copy v-else data-icon="inline-start" aria-hidden="true" />
              {{ copiedConfig ? t('common.copied') : t('settings.apiKeys.copyConfig') }}
            </Button>
          </div>
          <ol class="list-decimal space-y-1.5 pl-5 text-xs text-muted-foreground">
            <li>{{ t('settings.apiKeys.mcpTutorialStep1') }}</li>
            <li>{{ t('settings.apiKeys.mcpTutorialStep2') }}</li>
            <li>{{ t('settings.apiKeys.mcpTutorialStep3') }}</li>
            <li>{{ t('settings.apiKeys.mcpTutorialStep4') }}</li>
          </ol>
          <dl class="grid gap-1 text-xs sm:grid-cols-2">
            <div v-for="scope in MCP_SCOPES" :key="scope.id" class="flex items-center gap-2">
              <code class="rounded bg-background px-1 py-0.5 font-mono text-foreground">{{ scope.id }}</code>
              <span class="text-muted-foreground">{{ t(scope.descriptionKey) }}</span>
            </div>
          </dl>
          <pre class="overflow-x-auto rounded bg-background p-3 font-mono text-xs text-foreground">{{ mcpConfigSnippet }}</pre>
        </div>
      </template>
    </CardContent>
  </Card>

  <ConfirmDeleteDialog
    v-model:open="revokeOpen"
    :title="t('settings.apiKeys.revokeConfirmTitle')"
    :description="
      revokeTarget
        ? t('settings.apiKeys.revokeConfirmDescription', {
            name: revokeTarget.name,
            prefix: revokeTarget.keyPrefix,
          })
        : ''
    "
    :confirm-label="t('settings.apiKeys.revokeButton')"
    :pending="revoking"
    @confirm="confirmRevoke"
  />
</template>
