import type { NavigationGuardReturn, RouteLocationNormalized } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'

export async function authGuard(to: RouteLocationNormalized): Promise<NavigationGuardReturn> {
  const auth = useAuthStore()
  await auth.initialize()

  if (!to.meta.public && !auth.isAuthenticated) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (to.name === 'login' && auth.isAuthenticated) {
    return { name: 'dashboard' }
  }

  if (auth.isAuthenticated) {
    const settings = useSettingsStore()
    await settings.ensureLoaded()
    if (to.meta.adminOnly && !auth.isAdmin) {
      return { name: 'dashboard' }
    }
    if (to.meta.requiresAi && !settings.aiChatAvailable) {
      return { name: 'dashboard' }
    }
  }

  return true
}
