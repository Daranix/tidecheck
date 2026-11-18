export type AppLocale = 'en' | 'es'

/** Master resource schema. Every locale and every typed translation call uses this shape. */
export interface MessageSchema {
  app: {
    name: string
  }
  nav: {
    dashboard: string
    images: string
    vulnerabilities: string
    repositories: string
    scheduledScans: string
  }
  shell: {
    navigation: string
    language: string
    signOut: string
    signOutFailed: string
  }
  languages: {
    en: string
    es: string
  }
  common: {
    all: string
    yes: string
    no: string
    loading: string
    noValue: string
    remove: string
  }
  auth: {
    title: string
    subtitle: string
    username: string
    password: string
    signIn: string
    signingIn: string
    invalidCredentials: string
    signInFailed: string
  }
  dashboard: {
    title: string
    description: string
    imagesTracked: string
    activeImagesHint: string
    openFindings: string
    openFindingsHint: string
    criticalFindings: string
    criticalFindingsHint: string
    scans24h: string
    scans24hHint: string
    findingsBySeverity: string
    recentScans: string
    noFindings: string
    noScans: string
    image: string
    status: string
    started: string
  }
  images: {
    title: string
    description: string
    reference: string
    architecture: string
    register: string
    registered: string
    removed: string
    tracked: string
    empty: string
    referenceColumn: string
    digest: string
    arch: string
    remove: string
  }
  findings: {
    title: string
    description: string
    severity: string
    status: string
    all: string
    vulnerability: string
    component: string
    scanner: string
    empty: string
    statusUpdated: string
  }
  repositories: {
    title: string
    description: string
    name: string
    registryUrl: string
    type: string
    credential: string
    types: {
      DOCKER_HUB: string
      GHCR: string
      GITLAB: string
      GITEA: string
      GENERIC: string
      NEXUS3: string
      AZURE: string
      GAR: string
    }
    add: string
    saved: string
    removed: string
    empty: string
    url: string
    credentialColumn: string
    anonymous: string
    validate: string
    remove: string
  }
  schedules: {
    title: string
    description: string
    name: string
    imageId: string
    cron: string
    scanners: string
    enabled: string
    create: string
    created: string
    queued: string
    removed: string
    empty: string
    nextRun: string
    runNow: string
    runs: string
    selectedRuns: string
    runSummary: string
  }
  severity: {
    CRITICAL: string
    HIGH: string
    MEDIUM: string
    LOW: string
    INFO: string
    UNKNOWN: string
  }
  findingStatus: {
    OPEN: string
    TRIAGED: string
    RESOLVED: string
    IGNORED: string
  }
  jobStatus: {
    QUEUED: string
    RUNNING: string
    COMPLETED: string
    FAILED: string
  }
}

/** Strict datetime format registry used by the global i18n schema. */
export interface DateTimeSchema {
  short: {
    year: 'numeric'
    month: 'short'
    day: 'numeric'
  }
}

/** Strict number format registry used by the global i18n schema. */
export interface NumberSchema {
  integer: {
    useGrouping: boolean
    maximumFractionDigits: number
  }
}

type StringLeaves<T> = {
  [K in keyof T]: T[K] extends string
    ? K & string
    : `${K & string}.${StringLeaves<T[K]>}`
}[keyof T]

export type MessageKey = StringLeaves<MessageSchema>
export type DateTimeFormatKey = keyof DateTimeSchema
export type NumberFormatKey = keyof NumberSchema
