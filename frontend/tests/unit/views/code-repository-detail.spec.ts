// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { makeRouter, mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import CodeRepositoryDetailView from '@/views/CodeRepositoryDetailView.vue'
import CodeFindingsView from '@/views/CodeFindingsView.vue'

describe('CodeRepositoryDetailView', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('runs code analysis for a code repository and opens findings as route links', async () => {
    const i18n = createTestI18n('en')
    const repository = {
      id: '1',
      name: 'checkout-service',
      gitUrl: 'https://github.com/acme/service.git',
      branch: 'main',
      credentialFingerprint: null,
      createdAt: '2026-11-18T10:00:00Z',
      latestAnalysis: {
        jobId: '44',
        status: 'COMPLETED',
        finishedAt: '2026-11-18T10:05:00Z',
        totalFindings: 1,
        severityCounts: { HIGH: 1 },
      },
    }
    const queuedJob = {
      id: '44',
      status: 'QUEUED',
      branch: 'main',
      commit: null,
      startedAt: null,
      finishedAt: null,
      errorMessage: null,
      findingCounts: {},
    }
    const completedJob = {
      ...queuedJob,
      status: 'COMPLETED',
      findingCounts: { HIGH: 1 },
    }
    mockedApiFetch.mockImplementation(async (path: string, init?: RequestInit) => {
      if (path === '/code-repositories' || path.startsWith('/code-repositories?')) return [repository]
      if (path === '/code-repositories/1/code-analysis' && init?.method === 'POST') return queuedJob
      if (path === '/code-repositories/1/code-analysis/summary') {
        return {
          latestJob: completedJob,
          job: completedJob,
          inventory: {
            fileCount: 1,
            lineCount: 120,
            truncated: false,
            languages: [{ language: 'TypeScript', files: 1, lines: 120 }],
            files: [
              {
                path: 'src/server.ts',
                language: 'TypeScript',
                lines: 120,
                findingCounts: { HIGH: 1 },
              },
            ],
          },
        }
      }
      if (path.startsWith('/code-repositories/1/code-analysis?')) {
        return {
          items: [completedJob],
          totalItems: 1,
          totalPages: 1,
          page: 1,
          size: 100,
        }
      }
      if (path === '/code-repositories/1/code-analysis/44') {
        return {
          job: completedJob,
          findings: [{
            id: '77',
            ruleId: 'javascript.lang.security.audit.eval-detected',
            severity: 'HIGH',
            filePath: 'src/server.ts',
            startLine: 12,
            endLine: 12,
            message: 'Avoid evaluating user input.',
            codeSnippet: 'eval(input)',
          }],
        }
      }
      return []
    })

    const router = makeRouter()
    await router.push('/code-repositories/1')
    await router.isReady()
    const wrapper = mount(CodeRepositoryDetailView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('checkout-service')
    expect(wrapper.text()).toContain('https://github.com/acme/service.git')

    await wrapper.get('button[aria-label="Analyze code"]').trigger('click')
    await flushPromises()
    expect(mockedApiFetch).toHaveBeenCalledWith('/code-repositories/1/code-analysis', {
      method: 'POST',
    })

    await wrapper.get('[data-testid="file-tree-toggle-src"]').trigger('click')
    expect(wrapper.get('[data-testid="file-tree-file-src/server.ts"]').text()).toContain('server.ts')

    await wrapper.get('[data-testid="detail-tab-analyses"]').trigger('mousedown')
    await flushPromises()

    const findingsLink = wrapper.get('[data-testid="analysis-findings-44"]')
    expect(findingsLink.attributes('href')).toBe('/code-repositories/1/scan/44/findings')
    await findingsLink.trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('code-findings')
    expect(router.currentRoute.value.params.scanId).toBe('44')

    const findingsWrapper = mount(CodeFindingsView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(findingsWrapper.get('[data-testid="code-findings-page"]')).toBeTruthy()
    expect(findingsWrapper.get('[data-testid="findings-count"]').text()).toContain('1')
    expect(findingsWrapper.get('[data-testid="finding-card-77"]').text()).toContain(
      'javascript.lang.security.audit.eval-detected',
    )
    expect(findingsWrapper.get('[data-testid="finding-snippet-77"]').text()).toContain('eval(input)')

    await findingsWrapper.get('[data-testid="findings-filter-high"]').trigger('click')
    expect(findingsWrapper.findAll('[data-testid^="finding-card-"]')).toHaveLength(1)

    await findingsWrapper.get('[data-testid="findings-search"]').setValue('no-such-rule')
    expect(findingsWrapper.get('[data-testid="findings-filter-empty"]')).toBeTruthy()

    findingsWrapper.unmount()
    wrapper.unmount()
  })

})
