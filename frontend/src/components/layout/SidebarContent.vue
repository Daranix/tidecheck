<script setup lang="ts">
import {
  BookOpen,
  BotMessageSquare,
  CalendarClock,
  Container,
  LayoutDashboard,
  LogOut,
  ServerCog,
  Settings2,
  ShieldAlert,
  UserCog,
  Users,
} from '@lucide/vue'
import { computed, type Component } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import LocaleSelector from '@/components/shared/LocaleSelector.vue'
import ThemeToggle from '@/components/shared/ThemeToggle.vue'
import TidecheckLogo from '@/components/shared/TidecheckLogo.vue'
import { Button } from '@/components/ui/button'
import { Separator } from '@/components/ui/separator'
import { useTidecheckI18n } from '@/i18n'
import { cn } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'

interface NavItem {
  key:
    | 'dashboard'
    | 'images'
    | 'vulnerabilities'
    | 'repositories'
    | 'scheduledScans'
    | 'aiChat'
    | 'settings'
    | 'apiDocs'
    | 'account'
    | 'users'
  to: string
  icon: Component
}

const { username = null } = defineProps<{
  username?: string | null
}>()

const emit = defineEmits<{
  navigate: []
  signOut: []
}>()

const auth = useAuthStore()
const settings = useSettingsStore()
const route = useRoute()
const { t } = useTidecheckI18n()

const displayUsername = computed(() => username ?? auth.username)

const navigation = computed<NavItem[]>(() => {
  const items: NavItem[] = [
    { key: 'dashboard', to: '/', icon: LayoutDashboard },
    { key: 'images', to: '/images', icon: Container },
    { key: 'vulnerabilities', to: '/vulnerabilities', icon: ShieldAlert },
    { key: 'repositories', to: '/repositories', icon: ServerCog },
    { key: 'scheduledScans', to: '/scheduled-scans', icon: CalendarClock },
  ]
  if (settings.aiChatAvailable) {
    items.push({ key: 'aiChat', to: '/ai-chat', icon: BotMessageSquare })
  }
  items.push({ key: 'settings', to: '/settings', icon: Settings2 })
  items.push({ key: 'apiDocs', to: '/api-docs', icon: BookOpen })
  return items
})

const secondaryNavigation = computed<NavItem[]>(() => {
  const items: NavItem[] = [{ key: 'account', to: '/account', icon: UserCog }]
  if (auth.isAdmin) {
    items.push({ key: 'users', to: '/users', icon: Users })
  }
  return items
})

function isItemActive(to: string): boolean {
  if (to === '/') {
    return route.path === '/'
  }
  return route.path === to || route.path.startsWith(`${to}/`)
}
</script>

<template>
  <div class="flex h-full flex-col gap-4 bg-sidebar px-3 py-5 text-sidebar-foreground">
    <div class="flex items-center gap-2.5 px-3">
      <TidecheckLogo size="md" />
      <span class="font-mono text-sm font-bold tracking-[0.14em] uppercase text-sidebar-foreground">
        {{ t('app.name') }}
      </span>
    </div>

    <nav class="flex flex-1 flex-col gap-1" :aria-label="t('shell.navigation')">
      <RouterLink
        v-for="item in navigation"
        :key="item.key"
        :to="item.to"
        :aria-current="isItemActive(item.to) ? 'page' : undefined"
        :class="cn(
          'flex items-center gap-3 rounded-md px-3 py-2 text-sm font-medium transition-colors',
          isItemActive(item.to)
            ? 'bg-sidebar-accent text-sidebar-accent-foreground font-semibold'
            : 'text-sidebar-foreground/75 hover:bg-sidebar-accent/60 hover:text-sidebar-accent-foreground',
        )"
        @click="emit('navigate')"
      >
        <component :is="item.icon" class="size-4 shrink-0" aria-hidden="true" />
        <span class="truncate">{{ t(`nav.${item.key}`) }}</span>
      </RouterLink>

      <Separator class="my-2" />

      <RouterLink
        v-for="item in secondaryNavigation"
        :key="item.key"
        :to="item.to"
        :aria-current="isItemActive(item.to) ? 'page' : undefined"
        :class="cn(
          'flex items-center gap-3 rounded-md px-3 py-2 text-sm font-medium transition-colors',
          isItemActive(item.to)
            ? 'bg-sidebar-accent text-sidebar-accent-foreground font-semibold'
            : 'text-sidebar-foreground/75 hover:bg-sidebar-accent/60 hover:text-sidebar-accent-foreground',
        )"
        @click="emit('navigate')"
      >
        <component :is="item.icon" class="size-4 shrink-0" aria-hidden="true" />
        <span class="truncate">{{ t(`nav.${item.key}`) }}</span>
      </RouterLink>
    </nav>

    <div class="mt-auto flex flex-col gap-3 px-1">
      <Separator />

      <div class="flex items-center justify-between px-2">
        <span class="text-xs text-muted-foreground">{{ t('shell.operator') }}</span>
        <span class="truncate font-mono text-xs font-medium text-sidebar-foreground">
          {{ displayUsername ?? '—' }}
        </span>
      </div>

      <ThemeToggle />
      <LocaleSelector />

      <Button
        type="button"
        variant="ghost"
        size="sm"
        class="justify-start text-sidebar-foreground/80 hover:text-sidebar-accent-foreground"
        @click="emit('signOut')"
      >
        <LogOut data-icon="inline-start" aria-hidden="true" />
        {{ t('shell.signOut') }}
      </Button>
    </div>
  </div>
</template>
