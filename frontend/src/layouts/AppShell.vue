<script setup lang="ts">
import { Menu } from '@lucide/vue'
import { onMounted, shallowRef } from 'vue'
import { RouterView, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import SidebarContent from '@/components/layout/SidebarContent.vue'
import TidecheckLogo from '@/components/shared/TidecheckLogo.vue'
import { Button } from '@/components/ui/button'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { useTidecheckI18n } from '@/i18n'
import { appUrl } from '@/lib/basePath'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'

const auth = useAuthStore()
const settings = useSettingsStore()
const router = useRouter()
const { t } = useTidecheckI18n()

const mobileMenuOpen = shallowRef(false)
const SIDEBAR_COLLAPSED_STORAGE_KEY = 'tidecheck.sidebar.collapsed'
const sidebarCollapsed = shallowRef(readStoredSidebarCollapsed())

function readStoredSidebarCollapsed(): boolean {
  if (typeof localStorage === 'undefined') return false
  return localStorage.getItem(SIDEBAR_COLLAPSED_STORAGE_KEY) === 'true'
}

function toggleSidebar(): void {
  sidebarCollapsed.value = !sidebarCollapsed.value
  if (typeof localStorage !== 'undefined') {
    localStorage.setItem(SIDEBAR_COLLAPSED_STORAGE_KEY, String(sidebarCollapsed.value))
  }
}

onMounted(() => {
  void settings.ensureLoaded()
})

async function handleSignOut(): Promise<void> {
  const usedSso = auth.authSource === 'OIDC'
  try {
    await auth.logout()
    mobileMenuOpen.value = false
    if (usedSso && typeof window !== 'undefined') {
      // RP-initiated logout: closes the IdP session too, then the IdP returns to /login.
      window.location.assign(appUrl('/api/auth/oidc/logout'))
      return
    }
    await router.push({ name: 'login' })
  } catch {
    toast.error(t('shell.signOutFailed'))
  }
}
</script>

<template>
  <div class="flex min-h-full flex-col lg:flex-row">
    <header class="flex items-center justify-between border-b border-border bg-sidebar px-4 py-3 text-sidebar-foreground lg:hidden">
      <div class="flex items-center gap-2">
        <TidecheckLogo size="sm" />
        <span class="font-mono text-sm font-bold tracking-[0.14em] uppercase">
          {{ t('app.name') }}
        </span>
      </div>
      <Button
        type="button"
        variant="ghost"
        size="icon"
        :aria-label="t('shell.openMenu')"
        @click="mobileMenuOpen = true"
      >
        <Menu aria-hidden="true" />
      </Button>
    </header>

    <Sheet v-model:open="mobileMenuOpen">
      <SheetContent side="left" class="w-64 p-0">
        <SheetHeader class="sr-only">
          <SheetTitle>{{ t('shell.navigation') }}</SheetTitle>
          <SheetDescription>{{ t('app.name') }}</SheetDescription>
        </SheetHeader>
        <SidebarContent
          :username="auth.username"
          @navigate="mobileMenuOpen = false"
          @sign-out="handleSignOut"
        />
      </SheetContent>
    </Sheet>

    <aside
      class="hidden shrink-0 border-r border-sidebar-border transition-[width] duration-200 motion-reduce:transition-none lg:block"
      :class="sidebarCollapsed ? 'w-16' : 'w-64'"
    >
      <div class="sticky top-0 h-dvh overflow-hidden">
        <SidebarContent
          :username="auth.username"
          :collapsed="sidebarCollapsed"
          collapsible
          @sign-out="handleSignOut"
          @toggle-collapse="toggleSidebar"
        />
      </div>
    </aside>

    <main class="min-w-0 flex-1 overflow-y-auto">
      <RouterView />
    </main>
  </div>
</template>
