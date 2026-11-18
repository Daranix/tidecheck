import { createRouter, createWebHistory } from 'vue-router'
import { authGuard } from './guard'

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

router.beforeEach(authGuard)

export default router
