import { describe, expect, it } from 'vitest'
import { buildStartRequest } from '@/views/banking/bankProviders'

describe('buildStartRequest', () => {
  it('uses the only configured provider without a choice', () => {
    expect(buildStartRequest(['ENABLE_BANKING'], '', 'DE', 'Sparkasse')).toEqual({
      provider: 'ENABLE_BANKING',
      bankName: 'Sparkasse',
      bankCountry: 'DE',
    })
  })

  it('uses the chosen provider when several are configured', () => {
    expect(
      buildStartRequest(['ENABLE_BANKING', 'OTHER'], 'OTHER', 'DE', 'Sparkasse')?.provider,
    ).toBe('OTHER')
  })

  it('needs a choice when several are configured', () => {
    expect(buildStartRequest(['ENABLE_BANKING', 'OTHER'], '', 'DE', 'Sparkasse')).toBeNull()
    expect(buildStartRequest(['ENABLE_BANKING', 'OTHER'], 'GONE', 'DE', 'Sparkasse')).toBeNull()
  })

  it('needs a configured provider, a country and a bank', () => {
    expect(buildStartRequest([], 'ENABLE_BANKING', 'DE', 'Sparkasse')).toBeNull()
    expect(buildStartRequest(['ENABLE_BANKING'], '', '', 'Sparkasse')).toBeNull()
    expect(buildStartRequest(['ENABLE_BANKING'], '', 'DE', '')).toBeNull()
  })
})
