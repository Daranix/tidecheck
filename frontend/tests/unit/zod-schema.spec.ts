import { describe, expect, it } from 'vitest'
import type { Translate } from '@/i18n'
import { toZodTypedSchema } from '@/lib/zod-schema'
import { createLoginSchema } from '@/schemas/auth'
import { createImportArchiveSchema, createRegisterImageSchema } from '@/schemas/images'
import { createCodeRepositorySchema } from '@/schemas/codeRepositories'
import { createRegistrySchema } from '@/schemas/registries'
import { createTriggerScanSchema } from '@/schemas/scans'
import { createScheduleSchema, isValidUnixCron } from '@/schemas/schedules'
import { createTestI18n } from '../support/i18n'

function getTranslator(): Translate {
  const i18n = createTestI18n('en')
  return ((key: Parameters<Translate>[0], params?: Record<string, unknown>) =>
    params ? i18n.global.t(key, params) : i18n.global.t(key)) as Translate
}

describe('Zod validation schemas and vee-validate TypedSchema bridge', () => {
  const t = getTranslator()

  it('bridges Zod v4 success and multi-field error paths to vee-validate', async () => {
    const typed = toZodTypedSchema(createLoginSchema(t))

    const ok = await typed.parse({ username: ' admin ', password: 'secret' })
    expect(ok.errors).toEqual([])
    expect(ok.value).toEqual({ username: 'admin', password: 'secret' })

    const invalid = await typed.parse({ username: ' ', password: '' })
    expect(invalid.errors).toEqual([
      { path: 'username', errors: ['Enter your username.'] },
      { path: 'password', errors: ['Enter your password.'] },
    ])
  })

  it('validates image references and container archives', () => {
    const regSchema = createRegisterImageSchema(t)
    expect(regSchema.safeParse({ reference: 'ghcr.io/org/app:1.2.3', architecture: 'amd64' }).success).toBe(true)
    expect(regSchema.safeParse({ reference: 'invalid ref with spaces', architecture: 'amd64' }).success).toBe(false)

    const archiveSchema = createImportArchiveSchema(t)
    const tar = new File(['hello'], 'image.tar', { type: 'application/x-tar' })
    const bad = new File(['hello'], 'image.zip', { type: 'application/zip' })
    expect(archiveSchema.safeParse({ file: tar, reference: '', architecture: 'arm64' }).success).toBe(true)
    expect(archiveSchema.safeParse({ file: bad, reference: '', architecture: 'amd64' }).success).toBe(false)
  })

  it('validates registry connections across protocols and required fields', () => {
    const registrySchema = createRegistrySchema(t)
    expect(
      registrySchema.safeParse({
        name: 'ghcr-prod',
        url: 'https://ghcr.io',
        registryType: 'GHCR',
        credential: 'token',
        clearCredential: false,
      }).success,
    ).toBe(true)

    const ftpResult = registrySchema.safeParse({
      name: 'bad-proto',
      url: 'ftp://example.com',
      registryType: 'GENERIC',
      credential: '',
      clearCredential: false,
    })
    expect(ftpResult.success).toBe(false)
  })

  it('validates code repository git URLs and branches', () => {
    const codeRepoSchema = createCodeRepositorySchema(t)

    expect(
      codeRepoSchema.safeParse({
        name: 'checkout-service',
        gitUrl: 'https://github.com/acme/service.git',
        branch: 'main',
        credential: 'token',
        clearCredential: false,
      }).success,
    ).toBe(true)

    expect(
      codeRepoSchema.safeParse({
        name: 'scp-style',
        gitUrl: 'git@github.com:acme/service.git',
        branch: 'main',
        credential: '',
        clearCredential: false,
      }).success,
    ).toBe(true)

    expect(
      codeRepoSchema.safeParse({
        name: 'invalid',
        gitUrl: 'ftp://example.com/repo.git',
        branch: '',
        credential: '',
        clearCredential: false,
      }).success,
    ).toBe(false)
  })

  it('validates cron expressions, schedules, and manual scan requests', () => {
    expect(isValidUnixCron('0 3 * * *')).toBe(true)
    expect(isValidUnixCron('0 */6 * * 1-5')).toBe(true)
    expect(isValidUnixCron('0 3 * *')).toBe(false)

    const scheduleSchema = createScheduleSchema(t)
    expect(
      scheduleSchema.safeParse({
        name: 'nightly',
        imageId: '4',
        cron: '0 3 * * *',
        scanners: ['trivy', 'grype'],
        enabled: true,
      }).success,
    ).toBe(true)
    expect(
      scheduleSchema.safeParse({
        name: 'nightly-all',
        imageId: null,
        cron: '0 3 * * *',
        scanners: ['trivy'],
        enabled: true,
      }).success,
    ).toBe(true)
    expect(
      scheduleSchema.safeParse({
        name: 'n',
        imageId: '0',
        cron: 'invalid',
        scanners: [],
        enabled: true,
      }).success,
    ).toBe(false)

    const scanSchema = createTriggerScanSchema(t)
    expect(scanSchema.safeParse({ imageId: '1', scanners: ['syft'] }).success).toBe(true)
    expect(scanSchema.safeParse({ imageId: '0', scanners: [] }).success).toBe(false)
  })
})
