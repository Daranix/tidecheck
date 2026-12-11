import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import type { DashboardView, FindingView, ImageScanOverviewView, JobView } from '@/api/types'
import { useDashboardStore } from '@/stores/dashboard'
import { useFindingsStore } from '@/stores/findings'
import { useImagesStore } from '@/stores/images'
import { useRegistriesStore } from '@/stores/registries'
import { useScansStore } from '@/stores/scans'
import { useSchedulesStore } from '@/stores/schedules'

vi.mock('@/api/client', () => ({ apiFetch: vi.fn() }))

const mockedApiFetch = vi.mocked(apiFetch)

const emptyDashboard: DashboardView = {
  activeImages: 0,
  openFindings: 0,
  currentFindings: 0,
  criticalOpenFindings: 0,
  scansLast24Hours: 0,
  findingsBySeverity: {},
  recentJobs: [],
  charts: {
    severity: { total: 0, slices: [] },
    scanStatus: { total: 0, successRate: 0, slices: [] },
    scannerActivity: [],
  },
}

describe('Pinia stores', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('loads an empty dashboard and clears state reactively', async () => {
    mockedApiFetch.mockResolvedValue(emptyDashboard)

    const dashboard = useDashboardStore()
    expect(dashboard.status).toBe('idle')

    await dashboard.load()

    expect(dashboard.error).toBeNull()
    expect(dashboard.loading).toBe(false)
    expect(dashboard.ready).toBe(true)
    expect(dashboard.status).toBe('success')
    expect(dashboard.summary).toEqual(emptyDashboard)

    dashboard.clear()
    expect(dashboard.status).toBe('idle')
    expect(dashboard.summary).toBeNull()
  })

  it('loads a populated dashboard', async () => {
    const summary: DashboardView = {
      ...emptyDashboard,
      activeImages: 3,
      openFindings: 12,
      criticalOpenFindings: 2,
      scansLast24Hours: 7,
      findingsBySeverity: { CRITICAL: 2, HIGH: 10 },
    }
    mockedApiFetch.mockResolvedValue(summary)

    const dashboard = useDashboardStore()
    await dashboard.load()

    expect(dashboard.summary?.criticalOpenFindings).toBe(2)
    expect(dashboard.summary?.findingsBySeverity.HIGH).toBe(10)
  })

  it('captures API errors instead of throwing from load', async () => {
    mockedApiFetch.mockRejectedValue(new Error('unauthorized'))

    const dashboard = useDashboardStore()
    await dashboard.load()

    expect(dashboard.error).toBe('unauthorized')
    expect(dashboard.loading).toBe(false)
  })

  it('registers, imports archives, scans, and removes images', async () => {
    const file = new File(['archive-bytes'], 'offline.tar', { type: 'application/x-tar' })
    mockedApiFetch
      .mockResolvedValueOnce({ id: '1' })
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce({ id: '2', reference: 'app/offline:1.0' })
      .mockResolvedValueOnce([{ id: '2' }])
      .mockResolvedValueOnce({ id: '12', status: 'QUEUED' })
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce([])

    const images = useImagesStore()
    await images.register('registry/app:1', 'arm64')
    expect(mockedApiFetch).toHaveBeenCalledWith('/images', {
      method: 'POST',
      body: JSON.stringify({ reference: 'registry/app:1', architecture: 'arm64' }),
    })

    const imported = await images.importArchive(file, 'app/offline:1.0', 'amd64')
    expect(imported.id).toBe('2')
    expect(mockedApiFetch).toHaveBeenCalledWith(
      '/images/import?architecture=amd64&reference=app%2Foffline%3A1.0',
      expect.objectContaining({
        method: 'POST',
        headers: { 'Content-Type': 'application/octet-stream' },
        body: file,
      }),
    )

    const job = await images.triggerScan('2', ['trivy', 'grype'])
    expect(job.id).toBe('12')
    expect(mockedApiFetch).toHaveBeenCalledWith('/scans', {
      method: 'POST',
      body: JSON.stringify({ imageId: '2', scanners: ['trivy', 'grype'] }),
    })

    await images.remove('1')
    expect(mockedApiFetch).toHaveBeenCalledWith('/images/1', { method: 'DELETE' })
  })

  it('filters findings across API params and local searchQuery', async () => {
    const sampleFindings: FindingView[] = [
      {
        id: '5',
        scanJobId: '1',
        scanner: 'trivy',
        vulnId: 'CVE-2026-0001',
        severity: 'CRITICAL',
        component: 'openssl',
        version: '3.0.1',
        detail: 'Buffer overflow',
        sources: [],
        ignored: false,
        note: null,
        createdAt: '2026-11-18T10:00:00Z',
      },
      {
        id: '6',
        scanJobId: '1',
        scanner: 'grype',
        vulnId: 'CVE-2026-0002',
        severity: 'CRITICAL',
        component: 'curl',
        version: '8.4.0',
        detail: 'HTTP header injection',
        sources: [],
        ignored: false,
        note: null,
        createdAt: '2026-11-18T10:00:00Z',
      },
    ]
    const filteredFindings = sampleFindings.filter((finding) => finding.component === 'openssl')
    mockedApiFetch
      .mockResolvedValueOnce(filteredFindings)
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce(filteredFindings)

    const findings = useFindingsStore()
    findings.severity = 'CRITICAL'
    findings.ignored = 'true'
    findings.imageId = '9'
    findings.searchQuery = 'openssl'
    await findings.load()

    expect(mockedApiFetch).toHaveBeenCalledWith(
      '/findings?severity=CRITICAL&ignored=true&imageId=9&q=openssl',
      { signal: expect.any(AbortSignal) },
    )
    expect(findings.loadStatus).toBe('success')
    expect(findings.filteredItems).toHaveLength(1)
    expect(findings.filteredItems[0].vulnId).toBe('CVE-2026-0001')

    await findings.updateTriage('5', { ignored: true, note: 'accepted risk' })
    expect(mockedApiFetch).toHaveBeenCalledWith('/findings/5/triage', {
      method: 'PATCH',
      body: JSON.stringify({ ignored: true, note: 'accepted risk' }),
    })

    findings.clearFilters()
    expect(findings.severity).toBe('')
    expect(findings.ignored).toBe('')
    expect(findings.imageId).toBeNull()
    expect(findings.searchQuery).toBe('')
  })

  it('loads registry types, saves validation results, and clears on update/remove', async () => {
    mockedApiFetch
      .mockResolvedValueOnce(['DOCKER_HUB', 'GHCR', 'GENERIC', 'GAR'])
      .mockResolvedValueOnce({
        valid: true,
        message: 'ok',
        credentialFingerprint: 'fp-1',
      })
      .mockResolvedValueOnce({ id: '3' })
      .mockResolvedValueOnce([])

    const registries = useRegistriesStore()
    await registries.loadTypes()
    expect(registries.types).toEqual(['DOCKER_HUB', 'GHCR', 'GENERIC', 'GAR'])
    expect(mockedApiFetch).toHaveBeenCalledWith('/registries/types', {
      signal: expect.any(AbortSignal),
    })

    const result = await registries.validate('3')
    expect(result.credentialFingerprint).toBe('fp-1')
    expect(registries.validationResults[3]).toEqual(result)

    await registries.update('3', {
      name: 'prod',
      url: 'https://ghcr.io',
      registryType: 'GHCR',
      credential: '',
      clearCredential: true,
    })
    expect(registries.validationResults[3]).toBeUndefined()
  })

  it('loads schedule runs, updates schedules, and enqueues a scan', async () => {
    mockedApiFetch
      .mockResolvedValueOnce([{ id: '8' }])
      .mockResolvedValueOnce({ id: '2', enabled: false })
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce({ id: '9', status: 'QUEUED' })
      .mockResolvedValueOnce([])

    const schedules = useSchedulesStore()
    await schedules.loadRuns('2')
    expect(schedules.selectedScheduleId).toBe('2')
    expect(schedules.runs).toEqual([{ id: '8' }])

    await schedules.update('2', {
      name: 'nightly',
      imageId: '7',
      cron: '0 3 * * *',
      scanners: ['trivy'],
      enabled: false,
    })
    expect(mockedApiFetch).toHaveBeenCalledWith('/schedules/2', {
      method: 'PUT',
      body: JSON.stringify({
        name: 'nightly',
        imageId: '7',
        cron: '0 3 * * *',
        scanners: ['trivy'],
        enabled: false,
      }),
    })

    await schedules.enqueueScan('7', ['trivy'])
    expect(mockedApiFetch).toHaveBeenCalledWith('/scans', {
      method: 'POST',
      body: JSON.stringify({ imageId: '7', scanners: ['trivy'] }),
    })

    mockedApiFetch
      .mockResolvedValueOnce({ id: '10', status: 'QUEUED' })
      .mockResolvedValueOnce({ id: '11', status: 'QUEUED' })
      .mockResolvedValueOnce([])
    await schedules.enqueueScan(null, ['trivy'], ['1', '2'])
    expect(mockedApiFetch).toHaveBeenCalledWith('/scans', {
      method: 'POST',
      body: JSON.stringify({ imageId: '1', scanners: ['trivy'] }),
    })
    expect(mockedApiFetch).toHaveBeenCalledWith('/scans', {
      method: 'POST',
      body: JSON.stringify({ imageId: '2', scanners: ['trivy'] }),
    })
  })

  it('loads the scan overview and per-image history', async () => {
    const job: JobView = {
      id: '42',
      imageId: '1',
      imageReference: 'alpine:3.20',
      scheduleId: null,
      status: 'RUNNING',
      scanners: ['trivy'],
      triggeredBy: 'user',
      errorMessage: null,
      createdAt: '2026-11-18T10:00:00Z',
      startedAt: '2026-11-18T10:00:01Z',
      finishedAt: null,
    }
    const overview: ImageScanOverviewView[] = [
      {
        imageId: '1',
        reference: 'alpine:3.20',
        architecture: 'amd64',
        sourceType: 'REGISTRY',
        scanCount: 2,
        lastJob: job,
      },
    ]
    const history: JobView[] = [{ ...job, status: 'COMPLETED', finishedAt: '2026-11-18T10:00:05Z' }]
    mockedApiFetch.mockResolvedValueOnce(overview).mockResolvedValueOnce(history)

    const scans = useScansStore()
    expect(scans.hasActiveJob).toBe(false)

    await scans.load()

    expect(mockedApiFetch).toHaveBeenCalledWith('/scans/overview', {
      signal: expect.any(AbortSignal),
    })
    expect(scans.overview).toEqual(overview)
    expect(scans.hasActiveJob).toBe(true)

    await scans.loadHistory('1')

    expect(mockedApiFetch).toHaveBeenCalledWith('/scans?imageId=1', {
      signal: expect.any(AbortSignal),
    })
    expect(scans.history).toEqual(history)

    mockedApiFetch.mockResolvedValueOnce(history)
    await scans.loadHistory('1', { sortBy: 'id', sortDir: 'desc', page: 2, size: 50 })

    expect(mockedApiFetch).toHaveBeenLastCalledWith(
      '/scans?imageId=1&sortBy=id&sortDir=desc&page=2&size=50',
      { signal: expect.any(AbortSignal) },
    )

    scans.clear()
    expect(scans.overview).toEqual([])
    expect(scans.history).toEqual([])
    expect(scans.overviewStatus).toBe('idle')
  })

  it('streams, caches, forces, aborts, and handles errors for finding explanations', async () => {
    const encoder = new TextEncoder()
    const fetchMock = vi.fn().mockImplementation(async (_url: string, init?: RequestInit) => {
      const stream = new ReadableStream<Uint8Array>({
        start(controller) {
          controller.enqueue(encoder.encode('OpenSSL buffer overflow. '))
          controller.enqueue(encoder.encode('Upgrade to 3.0.12.'))
          controller.close()
        },
      })
      expect(init?.method).toBe('POST')
      expect(init?.credentials).toBe('include')
      return new Response(stream, { status: 200 })
    })
    vi.stubGlobal('fetch', fetchMock)

    const findings = useFindingsStore()

    await findings.explain('42')
    expect(findings.explanations[42]).toEqual({
      text: 'OpenSSL buffer overflow. Upgrade to 3.0.12.',
      status: 'done',
      error: null,
    })
    expect(fetchMock).toHaveBeenCalledTimes(1)

    // Subsequent call uses session cache unless force is true
    await findings.explain('42')
    expect(fetchMock).toHaveBeenCalledTimes(1)

    await findings.explain('42', { force: true })
    expect(fetchMock).toHaveBeenCalledTimes(2)

    // HTTP error surfaces readable error
    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ error: 'ai provider is not configured' }), {
        status: 409,
        headers: { 'Content-Type': 'application/json' },
      }),
    )
    await findings.explain('77')
    expect(findings.explanations[77]).toEqual({
      text: '',
      status: 'error',
      error: 'ai provider is not configured',
    })

    // Abort retains partial text cleanly
    let emitChunk!: (value: string) => void
    let abortCalled = false
    fetchMock.mockImplementationOnce(async (_url: string, init?: RequestInit) => {
      const signal = init?.signal
      signal?.addEventListener('abort', () => {
        abortCalled = true
      })
      const stream = new ReadableStream<Uint8Array>({
        start(controller) {
          emitChunk = (val: string) => controller.enqueue(encoder.encode(val))
        },
      })
      return new Response(stream, { status: 200 })
    })

    const pending = findings.explain('99')
    await vi.waitFor(() => expect(emitChunk).toBeTypeOf('function'))
    emitChunk('Partial explanation ')
    await vi.waitFor(() =>
      expect(findings.explanations[99]?.text).toBe('Partial explanation '),
    )
    findings.stopExplanation('99')
    await pending
    expect(abortCalled).toBe(true)
    expect(findings.explanations[99]?.text).toBe('Partial explanation ')
    expect(findings.explanations[99]?.status).toBe('idle')

    findings.resetExplanations()
    expect(findings.explanations).toEqual({})
  })
})
