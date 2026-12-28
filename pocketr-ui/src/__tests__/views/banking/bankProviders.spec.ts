import { describe, expect, it } from 'vitest'
import { resolveConnectProvider } from '@/views/banking/bankProviders'

/** Stands for a second provider; there is only one so far. */
const OTHER = 'OTHER' as never

describe('resolveConnectProvider', () => {
  it('uses the only configured provider without a choice', () => {
    expect(resolveConnectProvider(['ENABLE_BANKING'], '')).toBe('ENABLE_BANKING')
  })

  it('uses the chosen provider when several are configured', () => {
    expect(resolveConnectProvider(['ENABLE_BANKING', OTHER], 'OTHER')).toBe('OTHER')
  })

  it('needs a configured provider, and a valid choice when there are several', () => {
    expect(resolveConnectProvider([], 'ENABLE_BANKING')).toBe('')
    expect(resolveConnectProvider(['ENABLE_BANKING', OTHER], '')).toBe('')
    expect(resolveConnectProvider(['ENABLE_BANKING', OTHER], 'GONE')).toBe('')
  })
})
