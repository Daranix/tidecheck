// @vitest-environment jsdom
import { createPinia, setActivePinia } from 'pinia'
import { vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { apiFetch } from '@/api/client'

export const mockedApiFetch = vi.mocked(apiFetch)

/** Router with every named route the views link to. */
export function makeRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', name: 'dashboard', component: { template: '<div />' } },
      { path: '/login', name: 'login', component: { template: '<div />' } },
      { path: '/images', name: 'images', component: { template: '<div />' } },
      { path: '/images/:id', name: 'image-detail', component: { template: '<div />' } },
      { path: '/vulnerabilities', name: 'vulnerabilities', component: { template: '<div />' } },
      { path: '/registries', name: 'registries', component: { template: '<div />' } },
      { path: '/registries/:id', name: 'registry-detail', component: { template: '<div />' } },
      { path: '/code-repositories', name: 'code-repositories', component: { template: '<div />' } },
      {
        path: '/code-repositories/:id',
        name: 'code-repository-detail',
        component: { template: '<div />' },
      },
      {
        path: '/code-repositories/:id/scan/:scanId/findings',
        name: 'code-findings',
        component: { template: '<div />' },
      },
      {
        path: '/code-repositories/:id/scan/:scanId/file/:pathMatch(.*)*',
        name: 'code-file',
        component: { template: '<div />' },
      },
      { path: '/scheduled-scans', name: 'scheduled-scans', component: { template: '<div />' } },
      { path: '/ai-chat', name: 'ai-chat', component: { template: '<div />' } },
      { path: '/settings', name: 'settings', component: { template: '<div />' } },
      { path: '/api-docs', name: 'api-docs', component: { template: '<div />' } },
      { path: '/account', name: 'account', component: { template: '<div />' } },
      { path: '/users', name: 'users', component: { template: '<div />' } },
    ],
  })
}

/** Fresh Pinia, cleared mocks and a matchMedia stub for every view test. */
export function useViewTestMocks(): void {
  setActivePinia(createPinia())
  vi.clearAllMocks()
  vi.stubGlobal(
    'matchMedia',
    vi.fn().mockImplementation(() => ({
      matches: false,
      media: '(prefers-color-scheme: dark)',
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })),
  )
}
