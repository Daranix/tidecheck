import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true },
    },
    {
      path: '/',
      component: () => import('@/layouts/AppShell.vue'),
      children: [
        { path: '', name: 'dashboard', component: () => import('@/views/DashboardView.vue') },
        { path: 'images', name: 'images', component: () => import('@/views/ImagesView.vue') },
        {
          path: 'vulnerabilities',
          name: 'vulnerabilities',
          component: () => import('@/views/VulnerabilitiesView.vue'),
        },
        {
          path: 'repositories',
          name: 'repositories',
          component: () => import('@/views/RepositoriesView.vue'),
        },
        {
          path: 'scheduled-scans',
          name: 'scheduled-scans',
          component: () => import('@/views/ScheduledScansView.vue'),
        },
      ],
    },
  ],
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  await auth.initialize()
  if (!to.meta.public && !auth.isAuthenticated) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (to.name === 'login' && auth.isAuthenticated) {
    return { name: 'dashboard' }
  }
  return true
})

export default router
