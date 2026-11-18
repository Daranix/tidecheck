import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import type { DashboardView } from '@/api/types'
import { useDashboardStore } from '@/stores/dashboard'
import { useFindingsStore } from '@/stores/findings'
import { useImagesStore } from '@/stores/images'
import { useRepositoriesStore } from '@/stores/repositories'
import { useSchedulesStore } from '@/stores/schedules'

vi.mock('@/api/client', () => ({ apiFetch: vi.fn() }))

const mockedApiFetch = vi.mocked(apiFetch)

const emptyDashboard: DashboardView = {
  activeImages: 0,
  openFindings: 0,
  criticalOpenFindings: 0,
  scansLast24Hours: 0,
  findingsBySeverity: {},
  recentJobs: [],
}

describe('Pinia stores', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('loads an empty dashboard without error', async () => {
    mockedApiFetch.mockResolvedValue(emptyDashboard)

    const dashboard = useDashboardStore()
    await dashboard.load()

    expect(dashboard.error).toBeNull()
    expect(dashboard.loading).toBe(false)
    expect(dashboard.summary).toEqual(emptyDashboard)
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

  it('registers and removes images', async () => {
    mockedApiFetch
      .mockResolvedValueOnce({ id: 1 })
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce([])

    const images = useImagesStore()
    await images.register('registry/app:1', 'arm64')
    expect(mockedApiFetch).toHaveBeenCalledWith('/images', {
      method: 'POST',
      body: JSON.stringify({ reference: 'registry/app:1', architecture: 'arm64' }),
    })

    await images.remove(1)
    expect(mockedApiFetch).toHaveBeenCalledWith('/images/1', { method: 'DELETE' })
  })

  it('filters findings and updates status', async () => {
    mockedApiFetch
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce([])

    const findings = useFindingsStore()
    findings.severity = 'CRITICAL'
    findings.status = 'OPEN'
    await findings.load()

    expect(mockedApiFetch).toHaveBeenCalledWith('/findings?severity=CRITICAL&status=OPEN')
    await findings.setStatus(5, 'IGNORED')
    expect(mockedApiFetch).toHaveBeenCalledWith('/findings/5/status', {
      method: 'PATCH',
      body: JSON.stringify({ status: 'IGNORED' }),
    })
  })

  it('loads the registry provider types from the API', async () => {
    mockedApiFetch.mockResolvedValue(['DOCKER_HUB', 'GHCR', 'GENERIC', 'GAR'])

    const repositories = useRepositoriesStore()
    await repositories.loadTypes()

    expect(repositories.types).toEqual(['DOCKER_HUB', 'GHCR', 'GENERIC', 'GAR'])
    expect(mockedApiFetch).toHaveBeenCalledWith('/repositories/types')
  })

  it('validates repository credentials without exposing them', async () => {
    mockedApiFetch.mockResolvedValue({
      valid: true,
      message: 'ok',
      credentialFingerprint: 'fp-1',
    })

    const repositories = useRepositoriesStore()
    const result = await repositories.validate(3)

    expect(result.credentialFingerprint).toBe('fp-1')
    expect(mockedApiFetch).toHaveBeenCalledWith('/repositories/3/validate', { method: 'POST' })
  })

  it('loads schedule runs and enqueues a scan', async () => {
    mockedApiFetch
      .mockResolvedValueOnce([{ id: 8 }])
      .mockResolvedValueOnce({ id: 9, status: 'QUEUED' })
      .mockResolvedValueOnce([])

    const schedules = useSchedulesStore()
    await schedules.loadRuns(2)
    expect(schedules.runs).toEqual([{ id: 8 }])

    await schedules.enqueueScan(7, ['trivy'])
    expect(mockedApiFetch).toHaveBeenCalledWith('/scans', {
      method: 'POST',
      body: JSON.stringify({ imageId: 7, scanners: ['trivy'] }),
    })
  })
})
