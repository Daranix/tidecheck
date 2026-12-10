import { appUrl } from '@/lib/basePath'

export type ReportType = 'executive' | 'technical' | 'combined'

export const REPORT_TYPES: readonly ReportType[] = ['executive', 'technical', 'combined']

function reportQuery(type: ReportType, locale: string): string {
  return new URLSearchParams({ type, locale }).toString()
}

/** URL of the on-demand PDF report of one scan job. */
export function reportUrl(scanId: string, type: ReportType, locale: string): string {
  return appUrl(`/api/scans/${encodeURIComponent(scanId)}/report?${reportQuery(type, locale)}`)
}

/** URL of the on-demand PDF report of one code analysis job. */
export function codeReportUrl(
  codeRepositoryId: string,
  codeAnalysisJobId: string,
  type: ReportType,
  locale: string,
): string {
  return appUrl(
    `/api/code-repositories/${encodeURIComponent(codeRepositoryId)}/code-analysis/${encodeURIComponent(codeAnalysisJobId)}/report?${reportQuery(type, locale)}`,
  )
}

export async function downloadScanReport(
  scanId: string,
  type: ReportType,
  locale: string,
): Promise<void> {
  await downloadPdf(reportUrl(scanId, type, locale), `tidecheck-${type}-report-${scanId}.pdf`)
}

export async function downloadCodeAnalysisReport(
  codeRepositoryId: string,
  codeAnalysisJobId: string,
  type: ReportType,
  locale: string,
): Promise<void> {
  await downloadPdf(
    codeReportUrl(codeRepositoryId, codeAnalysisJobId, type, locale),
    `tidecheck-code-${type}-report-${codeAnalysisJobId}.pdf`,
  )
}

/**
 * Downloads a PDF. Uses a bare fetch (the JSON client cannot read a binary body),
 * rotating the refresh cookie once on a 401 like the rest of the app.
 */
async function downloadPdf(url: string, filename: string): Promise<void> {
  let response = await fetch(url, { credentials: 'include' })
  if (response.status === 401) {
    const refreshed = await fetch(appUrl('/api/auth/refresh'), {
      method: 'POST',
      credentials: 'include',
    })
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
  triggerDownload(await response.blob(), filename)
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
