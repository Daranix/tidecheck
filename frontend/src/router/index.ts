import { createRouter, createWebHistory } from 'vue-router'
import { i18n, type MessageKey } from '@/i18n'
import { appBasePath } from '@/lib/basePath'
import { authGuard } from './guard'

declare module 'vue-router' {
  interface RouteMeta {
    public?: boolean
    titleKey?: MessageKey
    requiresAi?: boolean
    adminOnly?: boolean
  }
}

const router = createRouter({
  history: createWebHistory(appBasePath()),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true, titleKey: 'auth.signIn' },
    },
    {
      path: '/',
      component: () => import('@/layouts/AppShell.vue'),
      children: [
        {
          path: '',
          name: 'dashboard',
          component: () => import('@/views/DashboardView.vue'),
          meta: { titleKey: 'nav.dashboard' },
        },
        {
          path: 'images',
          name: 'images',
          component: () => import('@/views/ImagesView.vue'),
          meta: { titleKey: 'nav.images' },
        },
        {
          path: 'images/:id',
          name: 'image-detail',
          component: () => import('@/views/ImageDetailView.vue'),
          meta: { titleKey: 'images.detailTitle' },
        },
        {
          path: 'vulnerabilities',
          name: 'vulnerabilities',
          component: () => import('@/views/VulnerabilitiesView.vue'),
          meta: { titleKey: 'nav.vulnerabilities' },
        },
        {
          path: 'registries',
          name: 'registries',
          component: () => import('@/views/RegistriesView.vue'),
          meta: { titleKey: 'nav.registries' },
        },
        {
          path: 'registries/:id',
          name: 'registry-detail',
          component: () => import('@/views/RegistryDetailView.vue'),
          meta: { titleKey: 'registries.detailTitle' },
        },
        {
          path: 'code-repositories',
          name: 'code-repositories',
          component: () => import('@/views/CodeRepositoriesView.vue'),
          meta: { titleKey: 'nav.codeRepositories' },
        },
        {
          path: 'code-repositories/:id',
          name: 'code-repository-detail',
          component: () => import('@/views/CodeRepositoryDetailView.vue'),
          meta: { titleKey: 'codeRepositories.detailTitle' },
        },
        {
          path: 'code-repositories/:id/scan/:scanId/findings',
          name: 'code-findings',
          component: () => import('@/views/CodeFindingsView.vue'),
          meta: { titleKey: 'codeRepositories.viewFindings' },
        },
        {
          path: 'code-repositories/:id/scan/:scanId/file/:pathMatch(.*)*',
          name: 'code-file',
          component: () => import('@/views/CodeFileView.vue'),
          meta: { titleKey: 'codeRepositories.fileBrowserTitle' },
        },
        {
          path: 'scheduled-scans',
          name: 'scheduled-scans',
          component: () => import('@/views/ScheduledScansView.vue'),
          meta: { titleKey: 'nav.scheduledScans' },
        },
        {
          path: 'ai-chat',
          name: 'ai-chat',
          component: () => import('@/views/AiChatView.vue'),
          meta: { titleKey: 'nav.aiChat', requiresAi: true },
        },
        {
          path: 'settings/:tab(general|ai|api-keys|reports|appearance|about)?',
          name: 'settings',
          component: () => import('@/views/SettingsView.vue'),
          meta: { titleKey: 'nav.settings' },
        },
        {
          path: 'api-docs',
          name: 'api-docs',
          component: () => import('@/views/ApiDocsView.vue'),
          meta: { titleKey: 'nav.apiDocs' },
        },
        {
          path: 'account',
          name: 'account',
          component: () => import('@/views/AccountView.vue'),
          meta: { titleKey: 'nav.account' },
        },
        {
          path: 'users',
          name: 'users',
          component: () => import('@/views/UsersView.vue'),
          meta: { titleKey: 'nav.users', adminOnly: true },
        },
        {
          path: ':pathMatch(.*)*',
          name: 'not-found',
          component: () => import('@/views/NotFoundView.vue'),
          meta: { titleKey: 'notFound.title' },
        },
      ],
    },
  ],
})

router.beforeEach(authGuard)

router.afterEach((to) => {
  if (typeof document === 'undefined') return
  const titleKey = to.meta.titleKey
  const appName = i18n.global.t('app.name')
  document.title = titleKey ? `${i18n.global.t(titleKey)} — ${appName}` : appName
})

export default router
