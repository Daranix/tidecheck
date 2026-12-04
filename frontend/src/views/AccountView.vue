<script setup lang="ts">
import { Info, MonitorSmartphone, ShieldCheck } from '@lucide/vue'
import { computed, onMounted, shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import { apiFetch } from '@/api/client'
import PageHeader from '@/components/PageHeader.vue'
import AccountProfileForm from '@/components/settings/AccountProfileForm.vue'
import ChangePasswordForm from '@/components/settings/ChangePasswordForm.vue'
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
import { useTidecheckI18n } from '@/i18n'
import { useAuthStore } from '@/stores/auth'

interface SessionEntry {
  jtid: string
  createdAt: string
  lastSeenAt: string
  expiresAt: string
  current: boolean
}

const auth = useAuthStore()
const { t } = useTidecheckI18n()
const sessions = shallowRef<SessionEntry[]>([])
const sessionsBusy = shallowRef(false)

async function loadSessions(): Promise<void> {
  try {
    const loaded = await apiFetch<SessionEntry[]>('/auth/sessions')
    sessions.value = Array.isArray(loaded) ? loaded : []
  } catch {
    sessions.value = []
  }
}

async function revokeSession(jtid: string): Promise<void> {
  sessionsBusy.value = true
  try {
    await apiFetch(`/auth/sessions/${jtid}`, { method: 'DELETE' })
    toast.success(t('account.sessionRevoked'))
    await loadSessions()
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('settings.saveFailed'))
  } finally {
    sessionsBusy.value = false
  }
}

async function revokeOtherSessions(): Promise<void> {
  sessionsBusy.value = true
  try {
    await apiFetch('/auth/sessions', { method: 'DELETE' })
    toast.success(t('account.sessionRevoked'))
    await loadSessions()
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('settings.saveFailed'))
  } finally {
    sessionsBusy.value = false
  }
}

function formatMoment(value: string): string {
  return new Date(value).toLocaleString()
}

onMounted(() => {
  void loadSessions()
})

const roleLabel = computed(() =>
  auth.role ? t(`users.roles.${auth.role}`) : t('common.noValue'),
)

const authSourceLabel = computed(() =>
  auth.authSource ? t(`users.authSourceLabels.${auth.authSource}`) : t('common.noValue'),
)
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader :title="t('account.title')" :description="t('account.description')" />

    <Card>
      <CardHeader>
        <CardTitle class="flex items-center gap-2">
          <ShieldCheck class="size-4 text-muted-foreground" aria-hidden="true" />
          {{ t('account.profileTitle') }}
        </CardTitle>
        <CardDescription>{{ t('account.profileDescription') }}</CardDescription>
      </CardHeader>
      <CardContent>
        <dl class="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5">
          <div class="flex flex-col gap-1">
            <dt class="text-xs font-medium text-muted-foreground">{{ t('account.username') }}</dt>
            <dd class="font-mono text-sm font-medium text-foreground">
              {{ auth.username ?? t('common.noValue') }}
            </dd>
          </div>
          <div class="flex flex-col gap-1">
            <dt class="text-xs font-medium text-muted-foreground">{{ t('account.displayName') }}</dt>
            <dd class="text-sm font-medium text-foreground">
              {{ auth.displayName || t('common.noValue') }}
            </dd>
          </div>
          <div class="flex flex-col gap-1">
            <dt class="text-xs font-medium text-muted-foreground">{{ t('account.email') }}</dt>
            <dd class="font-mono text-sm text-foreground">
              {{ auth.email || t('common.noValue') }}
            </dd>
          </div>
          <div class="flex flex-col gap-1">
            <dt class="text-xs font-medium text-muted-foreground">{{ t('account.role') }}</dt>
            <dd>
              <Badge :variant="auth.isAdmin ? 'default' : 'secondary'">
                {{ roleLabel }}
              </Badge>
            </dd>
          </div>
          <div class="flex flex-col gap-1">
            <dt class="text-xs font-medium text-muted-foreground">{{ t('account.authSource') }}</dt>
            <dd>
              <Badge variant="outline">{{ authSourceLabel }}</Badge>
            </dd>
          </div>
        </dl>
      </CardContent>
    </Card>

    <Card>
      <CardHeader>
        <CardTitle class="flex items-center gap-2">
          <MonitorSmartphone class="size-4 text-muted-foreground" aria-hidden="true" />
          {{ t('account.sessionsTitle') }}
        </CardTitle>
        <CardDescription>{{ t('account.sessionsDescription') }}</CardDescription>
      </CardHeader>
      <CardContent class="flex flex-col gap-3">
        <p v-if="sessions.length === 0" class="text-sm text-muted-foreground">
          {{ t('account.sessionsEmpty') }}
        </p>
        <div
          v-for="session in sessions"
          :key="session.jtid"
          class="flex flex-wrap items-center justify-between gap-3 rounded-md border border-border p-3"
        >
          <div class="flex flex-col gap-1 text-sm">
            <span class="flex items-center gap-2 font-medium">
              {{ session.jtid.slice(0, 8) }}
              <Badge v-if="session.current" variant="default">
                {{ t('account.sessionCurrent') }}
              </Badge>
            </span>
            <span class="text-xs text-muted-foreground">
              {{ t('account.sessionLastSeen') }}: {{ formatMoment(session.lastSeenAt) }}
            </span>
            <span class="text-xs text-muted-foreground">
              {{ t('account.sessionExpires') }}: {{ formatMoment(session.expiresAt) }}
            </span>
          </div>
          <Button
            variant="outline"
            size="sm"
            :disabled="sessionsBusy"
            @click="revokeSession(session.jtid)"
          >
            {{ t('account.revokeSession') }}
          </Button>
        </div>
        <Button
          v-if="sessions.length > 1"
          variant="destructive"
          size="sm"
          class="self-start"
          :disabled="sessionsBusy"
          @click="revokeOtherSessions"
        >
          {{ t('account.revokeOthers') }}
        </Button>
      </CardContent>
    </Card>

    <div class="grid gap-6 lg:grid-cols-2">
      <AccountProfileForm />

      <ChangePasswordForm v-if="auth.hasPassword" />

      <Alert v-else class="self-start">
        <Info aria-hidden="true" />
        <AlertTitle>{{ t('account.changePassword') }}</AlertTitle>
        <AlertDescription>{{ t('account.managedByProvider') }}</AlertDescription>
      </Alert>
    </div>
  </div>
</template>
