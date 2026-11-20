import type { ImageView, ScheduleView } from '@/api/types'
import { SUPPORTED_SCANNERS, type ScannerName } from '@/schemas/constants'

export interface ParsedCronResult {
  cron: string
  description: string
}

export type ParsedIntent =
  | {
      kind: 'scan'
      scanAll: boolean
      targetImages: ImageView[]
      unregisteredRefs: string[]
      scanners: ScannerName[]
    }
  | {
      kind: 'schedule_create'
      name: string
      scanAll: boolean
      targetImages: ImageView[]
      unregisteredRefs: string[]
      cron: string
      cronDescription: string
      scanners: ScannerName[]
      enabled: boolean
    }
  | {
      kind: 'schedule_toggle'
      schedule: ScheduleView | null
      enabled: boolean
    }
  | {
      kind: 'schedule_delete'
      schedule: ScheduleView | null
    }
  | {
      kind: 'logs'
      jobId: number | null
      targetImage: ImageView | null
    }
  | {
      kind: 'status'
    }
  | {
      kind: 'help'
    }

const WEEKDAY_MAP: Record<string, number> = {
  sunday: 0,
  sun: 0,
  domingo: 0,
  dom: 0,
  monday: 1,
  mon: 1,
  lunes: 1,
  lun: 1,
  tuesday: 2,
  tue: 2,
  martes: 2,
  mar: 2,
  wednesday: 3,
  wed: 3,
  miercoles: 3,
  miércoles: 3,
  mie: 3,
  thursday: 4,
  thu: 4,
  jueves: 4,
  jue: 4,
  friday: 5,
  fri: 5,
  viernes: 5,
  vie: 5,
  saturday: 6,
  sat: 6,
  sabado: 6,
  sábado: 6,
  sab: 6,
}

const VALID_UNIX_CRON =
  /^([*\d/,LW?-]+)\s+([*\d/,LW?-]+)\s+([*\d/,LW?-]+)\s+([*\w/,?-]+)\s+([*\w/,?-]+)$/i

export function parseScannersFromText(text: string): ScannerName[] {
  const lower = text.toLowerCase()
  if (/\b(all\s+scanners?|every\s+scanner|todos\s+los\s+esc[aá]neres|full\s+suite)\b/i.test(lower)) {
    return [...SUPPORTED_SCANNERS]
  }
  const matched = SUPPORTED_SCANNERS.filter((scanner) =>
    new RegExp(`\\b${scanner}\\b`, 'i').test(lower),
  )
  return matched.length > 0 ? matched : ['trivy', 'grype']
}

function parseTimeOfDay(text: string): { hour: number; minute: number } | null {
  const match24 = text.match(/\b(?:at|a\s+las)?\s*([01]?\d|2[0-3]):([0-5]\d)\b/i)
  if (match24) {
    return {
      hour: Number.parseInt(match24[1] ?? '0', 10),
      minute: Number.parseInt(match24[2] ?? '0', 10),
    }
  }
  const matchAmPm = text.match(/\b(?:at|a\s+las)?\s*(1[0-2]|0?[1-9])(?::([0-5]\d))?\s*(am|pm)\b/i)
  if (matchAmPm) {
    let hour = Number.parseInt(matchAmPm[1] ?? '0', 10)
    const minute = Number.parseInt(matchAmPm[2] ?? '0', 10)
    const meridiem = (matchAmPm[3] ?? '').toLowerCase()
    if (meridiem === 'pm' && hour !== 12) hour += 12
    if (meridiem === 'am' && hour === 12) hour = 0
    return { hour, minute }
  }
  return null
}

export function parseCronFromNaturalLanguage(text: string): ParsedCronResult | null {
  const trimmed = text.trim()
  // Check explicit 5-field cron inside backticks or text
  const explicitMatch = trimmed.match(
    /(?:^|\s|`)((\*\/\d+|\d+(?:-\d+)?(?:,\d+)*|\*)\s+(\*\/\d+|\d+(?:-\d+)?(?:,\d+)*|\*)\s+(\*\/\d+|\d+(?:-\d+)?(?:,\d+)*|\*)\s+(\*\/\d+|\d+(?:-\d+)?(?:,\d+)*|\*)\s+(\*\/\d+|\d+(?:-\d+)?(?:,\d+)*|\*))(?=$|\s|`)/,
  )
  if (explicitMatch && explicitMatch[1] && VALID_UNIX_CRON.test(explicitMatch[1].trim())) {
    const cron = explicitMatch[1].trim()
    return { cron, description: `Custom UTC cron (${cron})` }
  }

  const lower = trimmed.toLowerCase()

  const minutesMatch = lower.match(/\b(?:every|cada)\s+(\d{1,2})\s*(?:min(?:ute)?s?|minutos?)\b/i)
  if (minutesMatch) {
    const step = Math.min(59, Math.max(1, Number.parseInt(minutesMatch[1] ?? '15', 10)))
    return { cron: `*/${step} * * * *`, description: `Every ${step} minutes (UTC)` }
  }

  const hoursMatch = lower.match(/\b(?:every|cada)\s+(\d{1,2})\s*(?:hours?|horas?|h)\b/i)
  if (hoursMatch) {
    const step = Math.min(23, Math.max(1, Number.parseInt(hoursMatch[1] ?? '6', 10)))
    return { cron: `0 */${step} * * *`, description: `Every ${step} hours (UTC)` }
  }

  if (/\b(hourly|every\s+hour|cada\s+hora)\b/i.test(lower)) {
    return { cron: '0 * * * *', description: 'Every hour on the hour (UTC)' }
  }

  const time = parseTimeOfDay(lower)

  // Check weekday
  for (const [dayName, dayNumber] of Object.entries(WEEKDAY_MAP)) {
    if (new RegExp(`\\b${dayName}\\b`, 'i').test(lower)) {
      const hour = time?.hour ?? 2
      const minute = time?.minute ?? 0
      const hh = String(hour).padStart(2, '0')
      const mm = String(minute).padStart(2, '0')
      return {
        cron: `${minute} ${hour} * * ${dayNumber}`,
        description: `Weekly on ${dayName} at ${hh}:${mm} UTC`,
      }
    }
  }

  if (/\b(weekly|cada\s+semana|semanal(?:mente)?)\b/i.test(lower)) {
    const hour = time?.hour ?? 2
    const minute = time?.minute ?? 0
    const hh = String(hour).padStart(2, '0')
    const mm = String(minute).padStart(2, '0')
    return {
      cron: `${minute} ${hour} * * 1`,
      description: `Weekly on Mondays at ${hh}:${mm} UTC`,
    }
  }

  if (/\b(monthly|every\s+month|cada\s+mes|mensual(?:mente)?)\b/i.test(lower)) {
    const hour = time?.hour ?? 2
    const minute = time?.minute ?? 0
    const hh = String(hour).padStart(2, '0')
    const mm = String(minute).padStart(2, '0')
    return {
      cron: `${minute} ${hour} 1 * *`,
      description: `Monthly on the 1st at ${hh}:${mm} UTC`,
    }
  }

  if (/\b(daily|every\s+day|cada\s+d[ií]a|todos\s+los\s+d[ií]as|diario|diariamente|nightly|every\s+night)\b/i.test(lower)) {
    const hour = time?.hour ?? (/\b(midnight|medianoche)\b/i.test(lower) ? 0 : 3)
    const minute = time?.minute ?? 0
    const hh = String(hour).padStart(2, '0')
    const mm = String(minute).padStart(2, '0')
    return {
      cron: `${minute} ${hour} * * *`,
      description: `Daily at ${hh}:${mm} UTC`,
    }
  }

  if (time && /\b(schedule|programar|cron|recurring|recurrente)\b/i.test(lower)) {
    const hh = String(time.hour).padStart(2, '0')
    const mm = String(time.minute).padStart(2, '0')
    return {
      cron: `${time.minute} ${time.hour} * * *`,
      description: `Daily at ${hh}:${mm} UTC`,
    }
  }

  return null
}

export function extractImageReferencesFromText(text: string): string[] {
  // Match container references such as nginx:latest, ghcr.io/org/app:1.2.3, alpine:3.20, localhost:5000/app:tag
  const cleaned = text.replace(/https?:\/\/\S+/gi, ' ')
  const candidates = cleaned.match(
    /\b(?:[a-z0-9.-]+(?::\d{2,5})?\/)?[a-z0-9]+(?:[._/-][a-z0-9]+)*:[a-z0-9][a-z0-9._-]{0,63}\b/gi,
  ) ?? []

  const results: string[] = []
  for (const candidate of candidates) {
    // Ignore time patterns like 03:00 or 14:30
    if (/^\d{1,2}:\d{2}$/.test(candidate)) continue
    // Ignore protocol-like tokens
    if (/^(http|https|ftp|ssh):/i.test(candidate)) continue
    if (!results.includes(candidate)) {
      results.push(candidate)
    }
  }
  return results
}

function resolveTargetImages(
  text: string,
  knownImages: ImageView[],
  attachedImageIds: number[] = [],
): { scanAll: boolean; targetImages: ImageView[]; unregisteredRefs: string[] } {
  const lower = text.toLowerCase()
  const scanAll = /\b(all\s+(?:tracked\s+)?images|every\s+image|todas\s+las\s+im[aá]genes|todas)\b/i.test(lower)

  if (scanAll) {
    return {
      scanAll: true,
      targetImages: [...knownImages],
      unregisteredRefs: [],
    }
  }

  const matched = new Map<number, ImageView>()
  for (const id of attachedImageIds) {
    const img = knownImages.find((item) => item.id === id)
    if (img) matched.set(img.id, img)
  }

  // Match by explicit "image #ID" or "image ID"
  const idMatches = lower.matchAll(/\b(?:image|imagen)\s*#?(\d+)\b/gi)
  for (const match of idMatches) {
    const id = Number.parseInt(match[1] ?? '', 10)
    const img = knownImages.find((item) => item.id === id)
    if (img) matched.set(img.id, img)
  }

  // Match by known image reference substring
  for (const img of knownImages) {
    const refLower = img.reference.toLowerCase()
    const shortName = refLower.split('/').pop()?.split(':')[0] ?? ''
    if (
      lower.includes(refLower)
      || (shortName.length >= 3 && new RegExp(`\\b${escapeRegExp(shortName)}\\b`, 'i').test(lower))
    ) {
      matched.set(img.id, img)
    }
  }

  const extractedRefs = extractImageReferencesFromText(text)
  const unregisteredRefs: string[] = []
  for (const ref of extractedRefs) {
    const existing = knownImages.find((img) => img.reference.toLowerCase() === ref.toLowerCase())
    if (existing) {
      matched.set(existing.id, existing)
    } else {
      unregisteredRefs.push(ref)
    }
  }

  // Ordinal cues ("first image" / "primera imagen")
  if (matched.size === 0 && unregisteredRefs.length === 0 && knownImages.length > 0) {
    if (/\b(first|latest|last|primera?|[uú]ltima?)\b/i.test(lower)) {
      const first = knownImages[0]
      if (first) matched.set(first.id, first)
    }
  }

  return {
    scanAll: false,
    targetImages: Array.from(matched.values()),
    unregisteredRefs,
  }
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

function buildScheduleName(text: string, targetRef: string, cron: string): string {
  const quoted = text.match(/(?:named|called|nombre|llamada)\s+["']?([a-z0-9._-]{2,64})["']?/i)
  if (quoted && quoted[1]) return quoted[1]
  const cleanRef = targetRef.replace(/[^a-z0-9]+/gi, '-').replace(/^-|-$/g, '').toLowerCase()
  const cadence = cron.includes('*/')
    ? 'periodic'
    : cron.endsWith('* * *')
      ? 'daily'
      : cron.endsWith('* *')
        ? 'monthly'
        : 'weekly'
  return `${cleanRef || 'image'}-${cadence}`.slice(0, 80)
}

export function parseNaturalLanguageIntent(
  text: string,
  knownImages: ImageView[],
  knownSchedules: ScheduleView[],
  attachedImageIds: number[] = [],
): ParsedIntent {
  const trimmed = text.trim()
  const lower = trimmed.toLowerCase()
  const scanners = parseScannersFromText(trimmed)
  const { scanAll, targetImages, unregisteredRefs } = resolveTargetImages(
    trimmed,
    knownImages,
    attachedImageIds,
  )

  // 1. Delete schedule
  if (
    /\b(delete|remove|drop|eliminar|borrar)\b/i.test(lower)
    && /\b(schedule|cron|programaci[oó]n)\b/i.test(lower)
  ) {
    const matchedSchedule =
      knownSchedules.find((s) => lower.includes(s.name.toLowerCase())) ?? knownSchedules[0] ?? null
    return { kind: 'schedule_delete', schedule: matchedSchedule }
  }

  // 2. Toggle schedule
  if (
    /\b(enable|disable|pause|resume|activate|deactivate|habilitar|deshabilitar|pausar|activar|desactivar)\b/i.test(lower)
    && /\b(schedule|cron|programaci[oó]n)\b/i.test(lower)
  ) {
    const enabled = !/\b(disable|pause|deactivate|deshabilitar|pausar|desactivar)\b/i.test(lower)
    const matchedSchedule =
      knownSchedules.find((s) => lower.includes(s.name.toLowerCase())) ?? knownSchedules[0] ?? null
    return { kind: 'schedule_toggle', schedule: matchedSchedule, enabled }
  }

  // 3. Create schedule (natural language cron or explicit schedule request)
  const parsedCron = parseCronFromNaturalLanguage(trimmed)
  const hasScheduleVerb = /\b(schedule|cron|recurring|programar|programaci[oó]n|recurrente)\b/i.test(lower)
  if (hasScheduleVerb || parsedCron !== null) {
    const effectiveCron = parsedCron ?? { cron: '0 3 * * *', description: 'Daily at 03:00 UTC' }
    const resolvedTargets =
      targetImages.length === 0 && unregisteredRefs.length === 0 && knownImages.length > 0
        ? [knownImages[0]!]
        : targetImages
    const primaryRef = resolvedTargets[0]?.reference ?? unregisteredRefs[0] ?? 'scan'
    return {
      kind: 'schedule_create',
      name: buildScheduleName(trimmed, primaryRef, effectiveCron.cron),
      scanAll,
      targetImages: resolvedTargets,
      unregisteredRefs,
      cron: effectiveCron.cron,
      cronDescription: effectiveCron.description,
      scanners,
      enabled: true,
    }
  }

  // 4. Logs / test results inspection
  if (/\b(logs?|terminal|output|salida|test\s+results?|resultados)\b/i.test(lower)) {
    const jobMatch = lower.match(/\b(?:job|scan)\s*#?(\d+)\b/i)
    return {
      kind: 'logs',
      jobId: jobMatch ? Number.parseInt(jobMatch[1] ?? '', 10) : null,
      targetImage: targetImages[0] ?? null,
    }
  }

  // 5. Immediate image scan
  if (
    /\b(scan|escanear|escanea|analyze|analizar|analiza|check|inspect|auditar|audit)\b/i.test(lower)
    || targetImages.length > 0
    || unregisteredRefs.length > 0
  ) {
    const resolvedTargets =
      targetImages.length === 0 && unregisteredRefs.length === 0 && knownImages.length > 0
        ? scanAll
          ? [...knownImages]
          : [knownImages[0]!]
        : targetImages
    return {
      kind: 'scan',
      scanAll,
      targetImages: resolvedTargets,
      unregisteredRefs,
      scanners,
    }
  }

  // 6. Status / list
  if (/\b(list|show|status|overview|images|schedules|mostrar|listar|estado|im[aá]genes|programaciones)\b/i.test(lower)) {
    return { kind: 'status' }
  }

  return { kind: 'help' }
}
