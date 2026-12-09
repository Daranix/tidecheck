// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest'
import { downloadScanReport, REPORT_TYPES, reportUrl } from '@/api/reports'

describe('reports api', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('builds the report URL with type and locale', () => {
    expect(reportUrl('scan 123', 'technical', 'es')).toBe(
      '/api/scans/scan%20123/report?type=technical&locale=es',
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
