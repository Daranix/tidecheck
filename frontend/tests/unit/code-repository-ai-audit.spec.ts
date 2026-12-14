// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import type { AppSettingsView } from '@/api/types'
import CodeRepositoryAiAuditPanel from '@/components/codeRepositories/CodeRepositoryAiAuditPanel.vue'
import { useSettingsStore } from '@/stores/settings'
import CodeRepositoryDetailView from '@/views/CodeRepositoryDetailView.vue'
import { createTestI18n } from '../support/i18n'
import { makeRouter, useViewTestMocks } from '../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

const mockedApiFetch = vi.mocked(apiFetch)

const disabledSettings: AppSettingsView = {
  general: { defaultScanners: ['trivy', 'grype'] },
  branding: { companyName: '', logo: '', footerNote: '', accentColor: '#0f766e' },
  ai: {
    mode: 'none',
    endpoint: '',
    endpointHost: null,
    modelId: '',
    apiKeyConfigured: false,
    reasoningEffort: 'medium',
    requireConfirmation: false,
  },
  capabilities: { aiChat: false, findingExplanation: false },
  updatedBy: null,
  updatedAt: null,
}

const configuredSettings: AppSettingsView = {
  ...disabledSettings,
  ai: {
    mode: 'openai-compatible',
    endpoint: 'https://api.subq.ai/v1',
    endpointHost: 'api.subq.ai',
    modelId: 'subq-savant-latest',
    apiKeyConfigured: true,
    reasoningEffort: 'high',
    requireConfirmation: false,
  },
  capabilities: { aiChat: true, findingExplanation: true },
}

function makeSseStream(chunks: string[]): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder()
  return new ReadableStream<Uint8Array>({
    start(controller) {
      for (const chunk of chunks) {
        controller.enqueue(encoder.encode(chunk))
      }
      controller.close()
    },
  })
}

function stubDetailApi(settingsPayload: AppSettingsView): void {
  mockedApiFetch.mockImplementation(async (path: string) => {
    if (path === '/settings') return settingsPayload
    if (path === '/images' || path.startsWith('/images?')) {
      return [
        {
          id: 'img-1',
          reference: 'ghcr.io/acme/app:1.0',
          digest: 'sha256:abc',
          sourceType: 'REGISTRY',
          architecture: 'amd64',
          sizeBytes: 1234,
          status: 'ACTIVE',
          createdAt: '2026-12-01T10:00:00Z',
        },
      ]
    }
    if (path === '/code-repositories' || path.startsWith('/code-repositories?')) {
      return [
        {
          id: '1',
          name: 'tidecheck',
          gitUrl: 'https://github.com/daranix/tidecheck.git',
          branch: 'main',
          credentialFingerprint: null,
          createdAt: '2026-12-01T10:00:00Z',
          latestAnalysis: null,
        },
      ]
    }
    if (path === '/code-repositories/1/code-analysis/summary') {
      return { latestJob: null, job: null, inventory: null }
    }
    if (path.startsWith('/code-repositories/1/code-analysis?')) {
      return { items: [], totalItems: 0, totalPages: 1, page: 1, size: 100 }
    }
    return []
  })
}

describe('CodeRepositoryAiAuditPanel & CodeRepositoryDetailView tab gating', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('hides the AI Deep Audit tab when AI is disabled', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/code-repositories/1')
    await router.isReady()

    stubDetailApi(disabledSettings)
    const wrapper = mount(CodeRepositoryDetailView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()
    expect(wrapper.find('[data-testid="detail-tab-ai-audit"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows the AI Deep Audit tab when AI is configured', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/code-repositories/1')
    await router.isReady()

    stubDetailApi(configuredSettings)
    const wrapper = mount(CodeRepositoryDetailView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()
    expect(wrapper.find('[data-testid="detail-tab-ai-audit"]').exists()).toBe(true)

    const settings = useSettingsStore()
    expect(settings.findingExplanationAvailable).toBe(true)
    wrapper.unmount()
  })

  it('streams whole-repo context telemetry, markdown deltas, and handles errors and stop', async () => {
    const i18n = createTestI18n('en')
    stubDetailApi(configuredSettings)

    const fetchMock = vi.fn().mockResolvedValueOnce(
      new Response(
        makeSseStream([
          'event: status\ndata: {"phase":"checkout"}\n\n',
          'event: context\ndata: {"repositoryName":"tidecheck","branch":"main","commit":"abcdef123456","totalFiles":120,"includedFiles":120,"skippedFiles":0,"totalLines":15000,"totalChars":640000,"estimatedTokens":160000,"truncated":false,"semgrepFindingCount":4,"linkedImageReference":null,"linkedImageFindingCount":0,"linkedImagePackageCount":0,"modelId":"subq-savant-latest","focus":"SECURITY_AUDIT","chunks":0,"ragUsed":false}\n\n',
          'event: status\ndata: {"phase":"streaming"}\n\n',
          'event: delta\ndata: {"text":"## Cross-file Findings\\n\\n"}\n\n',
          'event: delta\ndata: {"text":"Checked `AuthFilter.java:42`."}\n\n',
          'event: done\ndata: {"usage":{"prompt_tokens":161250,"completion_tokens":45,"total_tokens":161295}}\n\n',
        ]),
        { status: 200, headers: { 'Content-Type': 'text/event-stream' } },
      ),
    )
    vi.stubGlobal('fetch', fetchMock)

    const wrapper = mount(CodeRepositoryAiAuditPanel, {
      props: { codeRepositoryId: '1' },
      global: { plugins: [i18n] },
    })
    await flushPromises()

    await wrapper.get('[data-testid="repo-audit-instructions"]').setValue('Check auth boundaries')
    await wrapper.get('[data-testid="run-repo-ai-audit"]').trigger('click')
    await flushPromises()

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/code-repositories/1/ai-audit',
      expect.objectContaining({
        method: 'POST',
        credentials: 'include',
        body: JSON.stringify({
          focus: 'SECURITY_AUDIT',
          imageId: null,
          customInstructions: 'Check auth boundaries',
        }),
      }),
    )

    const contextStrip = wrapper.get('[data-testid="repo-audit-context"]')
    expect(contextStrip.text()).toContain('1 request · 0 chunks · 0 RAG')
    expect(contextStrip.text()).toContain('subq-savant-latest')
    expect(contextStrip.text()).toContain('120 / 120 files')
    expect(contextStrip.text()).toContain(`${(161250).toLocaleString()} prompt tokens`)
    expect(contextStrip.text()).toContain('4 Semgrep findings')

    const output = wrapper.get('[data-testid="repo-audit-output"]')
    expect(output.text()).toContain('Cross-file Findings')
    expect(output.text()).toContain('AuthFilter.java:42')
    expect(wrapper.find('[data-testid="copy-repo-ai-audit"]').exists()).toBe(true)

    // Verify error response handling
    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ error: 'ai provider is not configured' }), {
        status: 409,
        headers: { 'Content-Type': 'application/json' },
      }),
    )
    await wrapper.get('[data-testid="run-repo-ai-audit"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="repo-audit-error"]').text()).toContain(
      'ai provider is not configured',
    )

    // Verify stop aborts an active pending stream cleanly
    fetchMock.mockImplementationOnce(
      (_url: string, init?: RequestInit) =>
        new Promise((_resolve, reject) => {
          init?.signal?.addEventListener('abort', () => {
            reject(new DOMException('Aborted', 'AbortError'))
          })
        }),
    )
    await wrapper.get('[data-testid="run-repo-ai-audit"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="stop-repo-ai-audit"]').exists()).toBe(true)

    await wrapper.get('[data-testid="stop-repo-ai-audit"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="stop-repo-ai-audit"]').exists()).toBe(false)

    wrapper.unmount()
  })
})
