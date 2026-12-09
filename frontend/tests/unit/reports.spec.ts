// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest'
import { codeReportUrl, downloadScanReport, REPORT_TYPES, reportUrl } from '@/api/reports'

describe('reports api', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('builds the report URL with type and locale', () => {
    expect(reportUrl('scan 123', 'technical', 'es')).toBe(
      '/api/scans/scan%20123/report?type=technical&locale=es',
    )
  })

  it('builds the code analysis report URL', () => {
    expect(codeReportUrl('repo-1', 'job 2', 'executive', 'en')).toBe(
      '/api/code-repositories/repo-1/code-analysis/job%202/report?type=executive&locale=en',
    )
  })

  it('offers the three report types', () => {
    expect(REPORT_TYPES).toEqual(['executive', 'technical', 'combined'])
  })

  it('surfaces the backend error when the report cannot be downloaded', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ error: 'scan job not found' }), {
          status: 404,
          headers: { 'Content-Type': 'application/json' },
        }),
      ),
    )

    await expect(downloadScanReport('missing', 'executive', 'en')).rejects.toThrow(
      'scan job not found',
    )
  })
})
