<script setup lang="ts">
import { Info, ShieldCheck } from '@lucide/vue'
import { computed } from 'vue'
import PageHeader from '@/components/PageHeader.vue'
import AccountProfileForm from '@/components/settings/AccountProfileForm.vue'
import ChangePasswordForm from '@/components/settings/ChangePasswordForm.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { useTidecheckI18n } from '@/i18n'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const { t } = useTidecheckI18n()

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
