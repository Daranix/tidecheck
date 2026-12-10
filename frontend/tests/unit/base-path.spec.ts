// @vitest-environment jsdom
import { afterEach, describe, expect, it } from 'vitest'
import { appBasePath, appUrl } from '@/lib/basePath'

describe('base path', () => {
  afterEach(() => {
    document.querySelectorAll('base').forEach((element) => element.remove())
    window.history.replaceState({}, '', '/')
  })

  it('is the root when the app is served at the origin root', () => {
    expect(appBasePath()).toBe('/')
    expect(appUrl('/api/findings')).toBe('/api/findings')
  })

  it('derives the subpath from a deep link', () => {
    window.history.replaceState({}, '', '/tidecheck/vulnerabilities')

    expect(appBasePath()).toBe('/tidecheck/')
    expect(appUrl('/api/findings')).toBe('/tidecheck/api/findings')
    expect(appUrl('api/mcp')).toBe('/tidecheck/api/mcp')
  })

  it('honours an injected base element regardless of the route depth', () => {
    const base = document.createElement('base')
    base.href = '/tidecheck/'
    document.head.appendChild(base)
    window.history.replaceState({}, '', '/tidecheck/code-repositories/1/scan/44/findings')

    expect(appBasePath()).toBe('/tidecheck/')
    expect(appUrl('/assets/index.js')).toBe('/tidecheck/assets/index.js')
  })
})
