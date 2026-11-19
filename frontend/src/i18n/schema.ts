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
    openMenu: string
    closeMenu: string
    language: string
    theme: string
    operator: string
    signOut: string
    signOutFailed: string
  }
  theme: {
    system: string
    light: string
    dark: string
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
    cancel: string
    save: string
    close: string
    edit: string
    remove: string
    confirm: string
    clear: string
    refresh: string
    actions: string
    copy: string
    copied: string
    showPassword: string
    hidePassword: string
    durationLessThanSecond: string
    errorPrefix: string
  }
  validation: {
    usernameRequired: string
    passwordRequired: string
    imageReferenceRequired: string
    imageReferenceInvalid: string
    architectureInvalid: string
    archiveFileRequired: string
    archiveFileInvalid: string
    repositoryNameRequired: string
    repositoryNameTooShort: string
    repositoryUrlRequired: string
    repositoryUrlInvalid: string
    scheduleNameRequired: string
    scheduleNameTooShort: string
    scheduleImageRequired: string
    cronRequired: string
    cronInvalid: string
    scannersMinOne: string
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
    sessionExpired: string
    secureConsoleHint: string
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
    scanners: string
    status: string
    started: string
    duration: string
    triggeredBy: string
    viewAll: string
    filterBySeverity: string
  }
  images: {
    title: string
    description: string
    registerTitle: string
    registerSubtitle: string
    reference: string
    architecture: string
    register: string
    registered: string
    removed: string
    tracked: string
    empty: string
    referenceColumn: string
    source: string
    sourceRegistry: string
    sourceArchive: string
    digest: string
    arch: string
    size: string
    created: string
    remove: string
    importArchive: string
    importTitle: string
    importDescription: string
    archiveFile: string
    optionalReference: string
    importSubmit: string
    importing: string
    imported: string
    scanNow: string
    scanTitle: string
    scanDescription: string
    scanScanners: string
    scanSubmit: string
    scanQueued: string
    deleteTitle: string
    deleteDescription: string
    noImagesForSelect: string
    lastScan: string
    detailTitle: string
    detailDescription: string
    statsTotalScans: string
    statsCompletedScans: string
    statsOpenVulns: string
    statsCriticalHigh: string
    tabScans: string
    tabVulnerabilities: string
    vulnerabilitiesEmpty: string
    openInVulnerabilities: string
    clearHistory: string
    historyCleared: string
    viewLogs: string
    logsTitle: string
    logsEmpty: string
    logsUnavailable: string
    logsLive: string
  }
  findings: {
    title: string
    description: string
    searchPlaceholder: string
    severity: string
    status: string
    imageFilter: string
    allImages: string
    clearFilters: string
    all: string
    vulnerability: string
    component: string
    scanner: string
    detail: string
    created: string
    scanJob: string
    empty: string
    statusUpdated: string
    updateStatusFailed: string
    noDetail: string
    triageTitle: string
    triageDescription: string
    openDetails: string
  }
  scans: {
    tabFindings: string
    tabImages: string
    imagesTitle: string
    imagesDescription: string
    reference: string
    architecture: string
    source: string
    sourceRegistry: string
    sourceArchive: string
    lastScan: string
    neverScanned: string
    started: string
    duration: string
    scanCount: string
    history: string
    historyTitle: string
    historyDescription: string
    historyEmpty: string
    failureReason: string
    warnings: string
    refresh: string
    scanNow: string
    summaryAll: string
    summarySuccess: string
    summaryFailing: string
    summaryNeverScanned: string
    filterEmpty: string
    openHistory: string
    startScan: string
    scanFailedTitle: string
  }
  repositories: {
    title: string
    description: string
    name: string
    registryUrl: string
    type: string
    credential: string
    credentialHint: string
    credentialEditPlaceholder: string
    clearStoredCredential: string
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
    providerHints: {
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
    addTitle: string
    addDescription: string
    edit: string
    editTitle: string
    editDescription: string
    saved: string
    removed: string
    empty: string
    url: string
    credentialColumn: string
    anonymous: string
    discover: string
    discoverTitle: string
    discoverDescription: string
    discoverSelectAll: string
    discoverRegister: string
    discoverRegistered: string
    discoverEmpty: string
    imagesColumn: string
    sync: string
    syncDone: string
    created: string
    validationStatus: string
    validationValid: string
    validationInvalid: string
    notValidated: string
    validate: string
    remove: string
    deleteTitle: string
    deleteDescription: string
  }
  schedules: {
    title: string
    description: string
    newSchedule: string
    addTitle: string
    addDescription: string
    edit: string
    editTitle: string
    editDescription: string
    name: string
    image: string
    selectImage: string
    cron: string
    cronLabel: string
    cronPresets: {
      daily: string
      everySixHours: string
      weekly: string
      custom: string
    }
    scanners: string
    enabled: string
    create: string
    created: string
    updated: string
    queued: string
    removed: string
    empty: string
    nextRun: string
    lastRun: string
    runNow: string
    runs: string
    runsTitle: string
    runsDescription: string
    noRuns: string
    runStatus: string
    runStarted: string
    runDuration: string
    runTrigger: string
    runError: string
    selectedRuns: string
    runSummary: string
    deleteTitle: string
    deleteDescription: string
    toggleSuccess: string
  }
  notFound: {
    title: string
    description: string
    backHome: string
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
export type NumberFormatKey = keyof NumberSchema
