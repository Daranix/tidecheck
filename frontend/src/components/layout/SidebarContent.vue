<script setup lang="ts">
import {
  BookOpen,
  BotMessageSquare,
  CalendarClock,
  Code2,
  Container,
  LayoutDashboard,
  LogOut,
  PanelLeftClose,
  PanelLeftOpen,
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
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { useTidecheckI18n } from '@/i18n'
import { cn } from '@/lib/utils'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'

interface NavItem {
  key:
    | 'dashboard'
    | 'images'
    | 'vulnerabilities'
    | 'registries'
    | 'codeRepositories'
    | 'scheduledScans'
    | 'aiChat'
    | 'settings'
    | 'apiDocs'
    | 'account'
    | 'users'
  to: string
  icon: Component
}

const {
  username = null,
  collapsed = false,
  collapsible = false,
} = defineProps<{
  username?: string | null
  collapsed?: boolean
  collapsible?: boolean
}>()

const emit = defineEmits<{
  navigate: []
  signOut: []
  toggleCollapse: []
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
    { key: 'registries', to: '/registries', icon: ServerCog },
    { key: 'codeRepositories', to: '/code-repositories', icon: Code2 },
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
  <div
    class="flex h-full flex-col gap-4 bg-sidebar py-5 text-sidebar-foreground"
    :class="collapsed ? 'items-center px-2' : 'px-3'"
  >
    <div
      class="flex w-full items-center"
      :class="collapsed ? 'justify-center' : 'justify-between px-3'"
    >
      <div class="flex min-w-0 items-center gap-2.5">
        <TidecheckLogo size="md" />
        <span
          v-if="!collapsed"
          class="truncate font-mono text-sm font-bold tracking-[0.14em] uppercase text-sidebar-foreground"
        >
          {{ t('app.name') }}
        </span>
      </div>
      <Button
        v-if="collapsible && !collapsed"
        type="button"
        variant="ghost"
        size="icon"
        :aria-label="t('shell.collapseSidebar')"
        @click="emit('toggleCollapse')"
      >
        <PanelLeftClose aria-hidden="true" />
      </Button>
    </div>

    <Button
      v-if="collapsible && collapsed"
      type="button"
      variant="ghost"
      size="icon"
      :aria-label="t('shell.expandSidebar')"
      @click="emit('toggleCollapse')"
    >
      <PanelLeftOpen aria-hidden="true" />
    </Button>

    <nav class="flex w-full flex-1 flex-col gap-1" :aria-label="t('shell.navigation')">
      <Tooltip v-for="item in navigation" :key="item.key" :disabled="!collapsed">
        <TooltipTrigger as-child>
          <RouterLink
            :to="item.to"
            :aria-current="isItemActive(item.to) ? 'page' : undefined"
            :aria-label="collapsed ? t(`nav.${item.key}`) : undefined"
            :class="cn(
              'flex items-center rounded-md py-2 text-sm font-medium transition-colors',
              collapsed ? 'justify-center px-2' : 'gap-3 px-3',
              isItemActive(item.to)
                ? 'bg-sidebar-accent text-sidebar-accent-foreground font-semibold'
                : 'text-sidebar-foreground/75 hover:bg-sidebar-accent/60 hover:text-sidebar-accent-foreground',
            )"
            @click="emit('navigate')"
          >
            <component :is="item.icon" class="size-4 shrink-0" aria-hidden="true" />
            <span v-if="!collapsed" class="truncate">{{ t(`nav.${item.key}`) }}</span>
          </RouterLink>
        </TooltipTrigger>
        <TooltipContent v-if="collapsed" side="right">{{ t(`nav.${item.key}`) }}</TooltipContent>
      </Tooltip>

      <Separator class="my-2" />

      <Tooltip v-for="item in secondaryNavigation" :key="item.key" :disabled="!collapsed">
        <TooltipTrigger as-child>
          <RouterLink
            :to="item.to"
            :aria-current="isItemActive(item.to) ? 'page' : undefined"
            :aria-label="collapsed ? t(`nav.${item.key}`) : undefined"
            :class="cn(
              'flex items-center rounded-md py-2 text-sm font-medium transition-colors',
              collapsed ? 'justify-center px-2' : 'gap-3 px-3',
              isItemActive(item.to)
                ? 'bg-sidebar-accent text-sidebar-accent-foreground font-semibold'
                : 'text-sidebar-foreground/75 hover:bg-sidebar-accent/60 hover:text-sidebar-accent-foreground',
            )"
            @click="emit('navigate')"
          >
            <component :is="item.icon" class="size-4 shrink-0" aria-hidden="true" />
            <span v-if="!collapsed" class="truncate">{{ t(`nav.${item.key}`) }}</span>
          </RouterLink>
        </TooltipTrigger>
        <TooltipContent v-if="collapsed" side="right">{{ t(`nav.${item.key}`) }}</TooltipContent>
      </Tooltip>
    </nav>

    <div class="mt-auto flex w-full flex-col gap-3" :class="collapsed ? 'items-center' : 'px-1'">
      <Separator />

      <div v-if="!collapsed" class="flex items-center justify-between px-2">
        <span class="text-xs text-muted-foreground">{{ t('shell.operator') }}</span>
        <span class="truncate font-mono text-xs font-medium text-sidebar-foreground">
          {{ displayUsername ?? '—' }}
        </span>
      </div>

      <template v-if="!collapsed">
        <ThemeToggle />
        <LocaleSelector />
      </template>

      <Button
        type="button"
        variant="ghost"
        :size="collapsed ? 'icon' : 'sm'"
        :aria-label="collapsed ? t('shell.signOut') : undefined"
        :class="collapsed
          ? 'justify-center text-sidebar-foreground/80 hover:text-sidebar-accent-foreground'
          : 'justify-start text-sidebar-foreground/80 hover:text-sidebar-accent-foreground'"
        @click="emit('signOut')"
      >
        <LogOut :data-icon="collapsed ? undefined : 'inline-start'" aria-hidden="true" />
        <span v-if="!collapsed">{{ t('shell.signOut') }}</span>
      </Button>
    </div>
  </div>
</template>
