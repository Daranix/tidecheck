<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import { ApiError } from '@/api/client'
import Button from '@/components/ui/Button.vue'
import Card from '@/components/ui/Card.vue'
import { useTidecheckI18n } from '@/i18n'
import { useAuthStore } from '@/stores/auth'

const username = ref('')
const password = ref('')
const submitting = ref(false)

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const { t } = useTidecheckI18n()

async function submit(): Promise<void> {
  submitting.value = true
  try {
    await auth.login(username.value, password.value)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    await router.push(redirect)
  } catch (error) {
    toast.error(t(error instanceof ApiError ? 'auth.invalidCredentials' : 'auth.signInFailed'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="flex min-h-full items-center justify-center px-4">
    <Card class="w-full max-w-sm p-6">
      <h1 class="text-xl font-semibold">{{ t('auth.title') }}</h1>
      <p class="mt-1 text-sm text-slate-500">{{ t('auth.subtitle') }}</p>

      <form class="mt-6 space-y-4" @submit.prevent="submit">
        <label class="block text-sm font-medium" for="username">{{ t('auth.username') }}</label>
        <input
          id="username"
          v-model="username"
          autocomplete="username"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-teal-600 focus:outline-none focus:ring-2 focus:ring-teal-600/30"
          required
        />

        <label class="block text-sm font-medium" for="password">{{ t('auth.password') }}</label>
        <input
          id="password"
          v-model="password"
          type="password"
          autocomplete="current-password"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-teal-600 focus:outline-none focus:ring-2 focus:ring-teal-600/30"
          required
        />

        <Button type="submit" class="w-full" :disabled="submitting">
          {{ submitting ? t('auth.signingIn') : t('auth.signIn') }}
        </Button>
      </form>
    </Card>
  </div>
</template>
