import { describe, expect, it } from 'vitest'
import { repositoryNameFromGitUrl } from '@/lib/gitUrl'

describe('repositoryNameFromGitUrl', () => {
  it('derives the name from an HTTPS clone URL', () => {
    expect(repositoryNameFromGitUrl('https://github.com/acme/checkout-service.git')).toBe(
      'checkout-service',
    )
  })

  it('derives the name from an scp-like SSH remote', () => {
    expect(repositoryNameFromGitUrl('git@github.com:acme/checkout-service.git')).toBe(
      'checkout-service',
    )
    expect(repositoryNameFromGitUrl('git@github.com:checkout-service.git')).toBe('checkout-service')
  })

  it('derives the name from an ssh:// URL and ignores a trailing slash', () => {
    expect(repositoryNameFromGitUrl('ssh://git@github.com/acme/checkout-service/')).toBe(
      'checkout-service',
    )
  })

  it('keeps a name that has no .git suffix', () => {
    expect(repositoryNameFromGitUrl('https://gitlab.com/acme/checkout-service')).toBe(
      'checkout-service',
    )
  })

  it('returns an empty suggestion when the URL has no path', () => {
    expect(repositoryNameFromGitUrl('')).toBe('')
    expect(repositoryNameFromGitUrl('   ')).toBe('')
    expect(repositoryNameFromGitUrl('https://')).toBe('')
  })
})
