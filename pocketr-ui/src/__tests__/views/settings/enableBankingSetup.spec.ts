import { describe, expect, it } from 'vitest'
import { buildSaveRequest, defaultRedirectUrl } from '@/views/settings/enableBankingSetup'

const REDIRECT_URL = 'https://pocketr.example/banking/callback'

describe('defaultRedirectUrl', () => {
  it('suggests the callback page only over HTTPS, because the server refuses any other URL', () => {
    expect(defaultRedirectUrl('https://pocketr.example')).toBe(REDIRECT_URL)
    expect(defaultRedirectUrl('http://pocketr.example')).toBe('')
    expect(defaultRedirectUrl('http://localhost:5173')).toBe('')
  })
})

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
