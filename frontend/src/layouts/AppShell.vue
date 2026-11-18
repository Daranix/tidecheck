<script setup lang="ts">
import {
  CalendarClock,
  Container,
  LayoutDashboard,
  LogOut,
  ScanSearch,
  ServerCog,
  ShieldAlert,
} from '@lucide/vue'
import { RouterLink, RouterView, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()

const navigation = [
  { name: 'Dashboard', to: '/', icon: LayoutDashboard },
  { name: 'Images', to: '/images', icon: Container },
  { name: 'Vulnerabilities', to: '/vulnerabilities', icon: ShieldAlert },
  { name: 'Repositories', to: '/repositories', icon: ServerCog },
  { name: 'Scheduled Scans', to: '/scheduled-scans', icon: CalendarClock },
]

async function logout(): Promise<void> {
  try {
    await auth.logout()
    await router.push({ name: 'login' })
  } catch {
    toast.error('Unable to sign out')
  }
}
</script>

<template>
  <div class="flex h-full">
    <aside class="flex w-64 flex-col bg-slate-900 px-3 py-5 text-slate-200">
      <div class="mb-8 flex items-center gap-2 px-3 text-lg font-semibold text-white">
        <ScanSearch class="h-5 w-5 text-teal-400" />
        Tidecheck
      </div>
      <nav class="flex flex-1 flex-col gap-1" aria-label="Main navigation">
        <RouterLink
          v-for="item in navigation"
          :key="item.name"
          :to="item.to"
          class="flex items-center gap-3 rounded-md px-3 py-2 text-sm font-medium text-slate-300 transition-colors hover:bg-slate-800 hover:text-white"
          active-class="bg-slate-800 text-white"
        >
          <component :is="item.icon" class="h-4 w-4" />
          {{ item.name }}
        </RouterLink>
      </nav>
      <div class="mt-auto border-t border-slate-800 px-3 pt-4">
        <div class="mb-2 text-xs text-slate-400">{{ auth.username }}</div>
        <button
          class="flex items-center gap-2 rounded-md px-2 py-1 text-sm text-slate-300 hover:bg-slate-800 hover:text-white"
          @click="logout"
        >
          <LogOut class="h-4 w-4" />
          Sign out
        </button>
      </div>
    </aside>

    <main class="flex-1 overflow-y-auto">
      <RouterView />
    </main>
  </div>
</template>
