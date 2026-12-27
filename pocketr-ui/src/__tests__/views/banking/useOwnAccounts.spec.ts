import { describe, expect, it, vi } from 'vitest'
import { listAccounts } from '@/api/accounts'
import { buildAccount } from '@/__tests__/support/fixtures'
import { useOwnAccounts } from '@/views/banking/useOwnAccounts'

describe('useOwnAccounts', () => {
  it('leaves out archived and system-managed equity accounts', async () => {
    vi.mocked(listAccounts).mockResolvedValue([
      buildAccount({ id: 'active' }),
      buildAccount({ id: 'archived', status: 'ARCHIVED' }),
      buildAccount({ id: 'equity', type: 'EQUITY' }),
    ])
    const { accounts, load } = useOwnAccounts()

    await load()

    expect(accounts.value.map((account) => account.id)).toEqual(['active'])
  })
})
