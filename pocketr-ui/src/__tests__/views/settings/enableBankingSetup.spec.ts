import { describe, expect, it } from 'vitest'
import { buildSaveRequest } from '@/views/settings/enableBankingSetup'

const REDIRECT_URL = 'https://pocketr.example/banking/callback'

describe('buildSaveRequest', () => {
  const form = { applicationId: ' app-1 ', redirectUrl: REDIRECT_URL }

  it('leaves the private key out when no new file was picked, so the stored key is kept', () => {
    const request = buildSaveRequest(form, null)

    expect(request).toEqual({
      settings: { applicationId: 'app-1', redirectUrl: REDIRECT_URL },
    })
    expect('privateKeyPem' in request.settings).toBe(false)
  })

  it('sends the picked key', () => {
    expect(buildSaveRequest(form, '-----BEGIN PRIVATE KEY-----').settings.privateKeyPem).toBe(
      '-----BEGIN PRIVATE KEY-----',
    )
  })
})
