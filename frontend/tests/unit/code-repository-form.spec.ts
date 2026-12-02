// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import CodeRepositoryFormSheet from '@/components/codeRepositories/CodeRepositoryFormSheet.vue'
import { createTestI18n } from '../support/i18n'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

const mockedApiFetch = vi.mocked(apiFetch)

/**
 * Drains the async chain opened by the probe: the vee-validate field validation resolves on its
 * own microtask queue before the request is issued, so a single flush is not enough.
 */
async function settle(): Promise<void> {
  for (let round = 0; round < 5; round += 1) {
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 0))
  }
}

function query<T extends Element>(selector: string): T {
  const element = document.body.querySelector<T>(selector)
  if (!element) throw new Error(`Missing element: ${selector}`)
  return element
}

function buttonByText(text: string): HTMLButtonElement {
  const match = [...document.body.querySelectorAll('button')].find((button) =>
    button.textContent?.includes(text),
  )
  if (!match) throw new Error(`Missing button: ${text}`)
  return match
}

async function typeUrl(value: string): Promise<void> {
  const input = query<HTMLInputElement>('#code-repo-git-url')
  input.value = value
  input.dispatchEvent(new Event('input'))
  await settle()
}

async function checkConnection(): Promise<void> {
  buttonByText('Check connection').click()
  await settle()
}

describe('CodeRepositoryFormSheet', () => {
  beforeEach(() => {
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
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    document.body.innerHTML = ''
  })

  it('suggests a repository name from the Git URL without overwriting a hand-edited one', async () => {
    const wrapper = mount(CodeRepositoryFormSheet, {
      props: { open: true, repository: null },
      global: { plugins: [createTestI18n('en')] },
    })
    await settle()

    await typeUrl('https://github.com/acme/checkout-service.git')
    expect(query<HTMLInputElement>('#code-repo-name').value).toBe('checkout-service')

    const name = query<HTMLInputElement>('#code-repo-name')
    name.value = 'payments'
    name.dispatchEvent(new Event('input'))
    await settle()

    await typeUrl('https://github.com/acme/billing-service.git')
    expect(query<HTMLInputElement>('#code-repo-name').value).toBe('payments')

    wrapper.unmount()
  })

  it('checks connectivity, selects the default branch, and lists the remote branches', async () => {
    mockedApiFetch.mockResolvedValue({
      gitUrl: 'https://github.com/acme/service.git',
      reachable: true,
      defaultBranch: 'develop',
      branches: ['develop', 'release/1.0'],
      message: null,
    })

    const wrapper = mount(CodeRepositoryFormSheet, {
      props: { open: true, repository: null },
      global: { plugins: [createTestI18n('en')] },
    })
    await settle()

    await typeUrl('https://github.com/acme/service.git')
    expect(query<HTMLInputElement>('#code-repo-branch').value).toBe('main')

    await checkConnection()

    expect(mockedApiFetch).toHaveBeenCalledWith('/code-repositories/connectivity', {
      method: 'POST',
      body: JSON.stringify({
        gitUrl: 'https://github.com/acme/service.git',
        credential: '',
        codeRepositoryId: undefined,
      }),
    })
    expect(document.body.textContent).toContain('Reachable')
    expect(document.body.textContent).toContain('Default branch: develop')
    expect(document.body.textContent).toContain('Branches loaded: 2')

    const branch = query('#code-repo-branch')
    expect(branch.tagName).toBe('BUTTON')
    expect(branch.textContent).toContain('develop')

    wrapper.unmount()
  })

  it('reports the git message when the remote is unreachable and keeps the branch editable', async () => {
    mockedApiFetch.mockResolvedValue({
      gitUrl: 'https://github.com/acme/missing.git',
      reachable: false,
      defaultBranch: null,
      branches: [],
      message:
        "git ls-remote exited with code 128: fatal: repository 'https://github.com/acme/missing.git/' not found",
    })

    const wrapper = mount(CodeRepositoryFormSheet, {
      props: { open: true, repository: null },
      global: { plugins: [createTestI18n('en')] },
    })
    await settle()

    await typeUrl('https://github.com/acme/missing.git')
    await checkConnection()

    expect(document.body.textContent).toContain('Unreachable')
    expect(document.body.textContent).toContain('fatal: repository')
    expect(query('#code-repo-branch').tagName).toBe('INPUT')

    wrapper.unmount()
  })

  it('forgets a previous probe when the URL changes', async () => {
    mockedApiFetch.mockResolvedValue({
      gitUrl: 'https://github.com/acme/service.git',
      reachable: true,
      defaultBranch: 'main',
      branches: ['develop', 'main'],
      message: null,
    })

    const wrapper = mount(CodeRepositoryFormSheet, {
      props: { open: true, repository: null },
      global: { plugins: [createTestI18n('en')] },
    })
    await settle()

    await typeUrl('https://github.com/acme/service.git')
    await checkConnection()
    expect(query('#code-repo-branch').tagName).toBe('BUTTON')

    await typeUrl('https://github.com/acme/other.git')

    expect(document.body.textContent).not.toContain('Reachable')
    expect(query('#code-repo-branch').tagName).toBe('INPUT')

    wrapper.unmount()
  })
})
