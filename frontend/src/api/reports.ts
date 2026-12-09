export type ReportType = 'executive' | 'technical' | 'combined'

export const REPORT_TYPES: readonly ReportType[] = ['executive', 'technical', 'combined']

/** URL of the on-demand PDF report of one scan job. */
export function reportUrl(scanId: string, type: ReportType, locale: string): string {
  const params = new URLSearchParams({ type, locale })
  return `/api/scans/${encodeURIComponent(scanId)}/report?${params.toString()}`
}

/**
 * Downloads the PDF report. Uses a bare fetch (the JSON client cannot read a binary
 * body), rotating the refresh cookie once on a 401 like the rest of the app.
 */
export async function downloadScanReport(
  scanId: string,
  type: ReportType,
  locale: string,
): Promise<void> {
  const url = reportUrl(scanId, type, locale)
  let response = await fetch(url, { credentials: 'include' })
  if (response.status === 401) {
    const refreshed = await fetch('/api/auth/refresh', { method: 'POST', credentials: 'include' })
      .then((refreshResponse) => refreshResponse.ok)
      .catch(() => false)
    if (refreshed) {
      response = await fetch(url, { credentials: 'include' })
    }
  }
  if (!response.ok) {
    let message = `Request failed: ${response.status}`
    try {
      const payload = (await response.json()) as { error?: string }
      if (payload.error) message = payload.error
    } catch {
      // Error responses are not guaranteed to carry a JSON body.
    }
    throw new Error(message)
  }
  triggerDownload(await response.blob(), `tidecheck-${type}-report-${scanId}.pdf`)
}

function triggerDownload(blob: Blob, filename: string): void {
  const objectUrl = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = objectUrl
  anchor.download = filename
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  URL.revokeObjectURL(objectUrl)
}
