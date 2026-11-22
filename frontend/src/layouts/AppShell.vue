<script setup lang="ts">
import { Menu, ScanSearch } from '@lucide/vue'
import { onMounted, shallowRef } from 'vue'
import { RouterView, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import SidebarContent from '@/components/layout/SidebarContent.vue'
import { Button } from '@/components/ui/button'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { useTidecheckI18n } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'

const auth = useAuthStore()
const settings = useSettingsStore()
const router = useRouter()
const { t } = useTidecheckI18n()

const mobileMenuOpen = shallowRef(false)

onMounted(() => {
  void settings.ensureLoaded()
})

async function handleSignOut(): Promise<void> {
  try {
    await auth.logout()
    mobileMenuOpen.value = false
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
        <div class="flex size-7 items-center justify-center rounded-md bg-primary/15 text-primary">
          <ScanSearch class="size-4" aria-hidden="true" />
        </div>
        <span class="font-semibold tracking-tight">{{ t('app.name') }}</span>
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

    <aside class="hidden w-64 shrink-0 border-r border-sidebar-border lg:block">
      <div class="sticky top-0 h-dvh">
        <SidebarContent
          :username="auth.username"
          @sign-out="handleSignOut"
        />
      </div>
    </aside>

    <main class="min-w-0 flex-1 overflow-y-auto">
      <RouterView />
    </main>
  </div>
</template>
