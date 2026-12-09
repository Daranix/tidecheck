import { defineStore } from 'pinia'
import { computed, readonly, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type {
  AiProviderMode,
  AiProviderTestResultView,
  AiProviderUpdateInput,
  AppSettingsView,
  BrandingSettingsUpdateInput,
  BrandingSettingsView,
  ReasoningEffort,
} from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import { useAuthStore } from './auth'

const DEFAULT_SCANNERS = ['trivy', 'grype']
const DEFAULT_ACCENT = '#0f766e'

export function createDefaultAppSettings(): AppSettingsView {
  return {
    general: { defaultScanners: [...DEFAULT_SCANNERS] },
    branding: {
      companyName: '',
      logo: '',
      footerNote: '',
      accentColor: DEFAULT_ACCENT,
    },
    ai: {
      mode: 'none',
      endpoint: '',
      endpointHost: null,
      modelId: '',
      apiKeyConfigured: false,
      reasoningEffort: 'medium',
      requireConfirmation: false,
    },
    capabilities: {
      aiChat: false,
      findingExplanation: false,
    },
    updatedBy: null,
    updatedAt: null,
  }
}

function isAiProviderMode(value: unknown): value is AiProviderMode {
  return value === 'none' || value === 'openai-compatible'
}

function isReasoningEffort(value: unknown): value is ReasoningEffort {
  return value === 'low' || value === 'medium' || value === 'high'
}

export function normalizeAppSettings(raw: unknown): AppSettingsView {
  const fallback = createDefaultAppSettings()
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    return fallback
  }
  const source = raw as Partial<AppSettingsView>
  const scanners = Array.isArray(source.general?.defaultScanners)
    ? source.general.defaultScanners.filter((s): s is string => typeof s === 'string')
    : fallback.general.defaultScanners

  const rawBranding = source.branding as Partial<BrandingSettingsView> | undefined
  const accentColor =
    typeof rawBranding?.accentColor === 'string'
    && /^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/.test(rawBranding.accentColor)
      ? rawBranding.accentColor
      : fallback.branding.accentColor
  const branding: BrandingSettingsView = {
    companyName:
      typeof rawBranding?.companyName === 'string'
        ? rawBranding.companyName
        : fallback.branding.companyName,
    logo: typeof rawBranding?.logo === 'string' ? rawBranding.logo : fallback.branding.logo,
    footerNote:
      typeof rawBranding?.footerNote === 'string'
        ? rawBranding.footerNote
        : fallback.branding.footerNote,
    accentColor,
  }

  const rawAi = source.ai as Partial<AppSettingsView['ai']> | undefined
  const mode: AiProviderMode = isAiProviderMode(rawAi?.mode) ? rawAi.mode : fallback.ai.mode
  const ai = {
    mode,
    endpoint: typeof rawAi?.endpoint === 'string' ? rawAi.endpoint : fallback.ai.endpoint,
    endpointHost: typeof rawAi?.endpointHost === 'string' ? rawAi.endpointHost : null,
    modelId: typeof rawAi?.modelId === 'string' ? rawAi.modelId : fallback.ai.modelId,
    apiKeyConfigured: Boolean(rawAi?.apiKeyConfigured),
    reasoningEffort: isReasoningEffort(rawAi?.reasoningEffort)
      ? rawAi.reasoningEffort
      : fallback.ai.reasoningEffort,
    requireConfirmation: Boolean(rawAi?.requireConfirmation),
  }

  const rawCaps = source.capabilities as Partial<AppSettingsView['capabilities']> | undefined
  const derivedAvailable =
    mode === 'openai-compatible' && Boolean(ai.endpoint) && Boolean(ai.modelId)
  const capabilities = {
    aiChat: typeof rawCaps?.aiChat === 'boolean' ? rawCaps.aiChat : derivedAvailable,
    findingExplanation:
      typeof rawCaps?.findingExplanation === 'boolean'
        ? rawCaps.findingExplanation
        : derivedAvailable,
  }

  return {
    general: { defaultScanners: scanners.length > 0 ? scanners : [...DEFAULT_SCANNERS] },
    branding,
    ai,
    capabilities,
    updatedBy: typeof source.updatedBy === 'string' ? source.updatedBy : null,
    updatedAt: typeof source.updatedAt === 'string' ? source.updatedAt : null,
  }
}

export const useSettingsStore = defineStore('settings', () => {
  const auth = useAuthStore()
  const loadedFlag = shallowRef(false)
  let inFlightLoad: Promise<AppSettingsView | undefined> | null = null

  const resource = useAsyncData<AppSettingsView, AppSettingsView>(
    ({ signal }) => apiFetch<AppSettingsView>('/settings', { signal }),
    {
      default: createDefaultAppSettings,
      transform: normalizeAppSettings,
      immediate: false,
    },
  )

  const isAdmin = computed(() => auth.isAdmin)
  const aiChatAvailable = computed(() => resource.data.value.capabilities.aiChat)
  const findingExplanationAvailable = computed(
    () => resource.data.value.capabilities.findingExplanation,
  )
  const defaultScanners = computed(() =>
    resource.data.value.general.defaultScanners.length > 0
      ? resource.data.value.general.defaultScanners
      : [...DEFAULT_SCANNERS],
  )

  async function refresh(): Promise<AppSettingsView | undefined> {
    const result = await resource.refresh()
    if (resource.error.value === null && result !== undefined) {
      loadedFlag.value = true
    }
    return result
  }

  async function ensureLoaded(): Promise<AppSettingsView | undefined> {
    if (loadedFlag.value) {
      return resource.data.value
    }
    if (!inFlightLoad) {
      inFlightLoad = refresh().finally(() => {
        inFlightLoad = null
      })
    }
    return inFlightLoad
  }

  async function updateGeneral(scanners: string[]): Promise<AppSettingsView> {
    const updated = await apiFetch<AppSettingsView>('/settings/general', {
      method: 'PUT',
      body: JSON.stringify({ defaultScanners: scanners }),
    })
    const normalized = normalizeAppSettings(updated)
    resource.data.value = normalized
    loadedFlag.value = true
    return normalized
  }

  async function updateBranding(payload: BrandingSettingsUpdateInput): Promise<AppSettingsView> {
    const updated = await apiFetch<AppSettingsView>('/settings/branding', {
      method: 'PUT',
      body: JSON.stringify(payload),
    })
    const normalized = normalizeAppSettings(updated)
    resource.data.value = normalized
    loadedFlag.value = true
    return normalized
  }

  async function updateAi(payload: AiProviderUpdateInput): Promise<AppSettingsView> {
    const updated = await apiFetch<AppSettingsView>('/settings/ai', {
      method: 'PUT',
      body: JSON.stringify(payload),
    })
    const normalized = normalizeAppSettings(updated)
    resource.data.value = normalized
    loadedFlag.value = true
    return normalized
  }

  async function testProvider(
    payload?: Partial<AiProviderUpdateInput>,
  ): Promise<AiProviderTestResultView> {
    return await apiFetch<AiProviderTestResultView>('/settings/ai/test', {
      method: 'POST',
      body: JSON.stringify(payload ?? {}),
    })
  }

  function clear(): void {
    inFlightLoad = null
    loadedFlag.value = false
    resource.clear()
  }

  return {
    settings: resource.data,
    data: resource.data,
    loading: resource.pending,
    loaded: readonly(loadedFlag),
    ready: resource.ready,
    status: resource.status,
    error: resource.error,
    isAdmin,
    aiChatAvailable,
    findingExplanationAvailable,
    defaultScanners,
    ensureLoaded,
    refresh,
    updateGeneral,
    updateBranding,
    updateAi,
    testProvider,
    clear,
  }
})
