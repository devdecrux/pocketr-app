import { describe, expect, it } from 'vitest'
import type { BankAccountChoice } from '@/types/banking'
import { buildAccount } from '@/__tests__/support/fixtures'
import {
  buildPairingRequest,
  buildPairingRows,
  isPairingValid,
  pairableAccounts,
  type PairingRow,
} from '@/views/banking/bankPairing'

function bankAccount(overrides: Partial<BankAccountChoice> = {}): BankAccountChoice {
  return {
    uid: 'uid-1',
    name: null,
    currency: 'EUR',
    maskedIdentifier: null,
    accountId: null,
    unavailable: false,
    ...overrides,
  }
}

describe('buildPairingRows', () => {
  it('suggests new accounts for a connection without pairings, and otherwise leaves unpaired ones out', () => {
    const unpaired = bankAccount({ uid: 'uid-2' })
    const modesOf = (accounts: BankAccountChoice[]) =>
      buildPairingRows(accounts, 'DSK', 'Bank account').map((row) => [row.mode, row.accountId])

    expect(modesOf([bankAccount(), unpaired])).toEqual([
      ['new', ''],
      ['new', ''],
    ])
    expect(modesOf([bankAccount({ accountId: 'acc-1' }), unpaired])).toEqual([
      ['existing', 'acc-1'],
      ['skip', ''],
    ])
  })

  it('tells accounts with the same name apart by the end of their IBAN', () => {
    const owner = { name: 'Ivan Petrov' }
    const accounts = [
      bankAccount({ ...owner, maskedIdentifier: '•••• 1234' }),
      bankAccount({ ...owner, maskedIdentifier: '•••• 5678' }),
      bankAccount({ name: 'Savings', maskedIdentifier: '•••• 9012' }),
    ]

    expect(buildPairingRows(accounts, 'DSK', 'Bank account').map((row) => row.newName)).toEqual([
      'DSK Ivan Petrov •••• 1234',
      'DSK Ivan Petrov •••• 5678',
      'DSK Savings',
    ])
  })
})

describe('buildPairingRequest', () => {
  it('omits skipped rows and sends exactly one of accountId and newAccountName', () => {
    const rows: PairingRow[] = [
      {
        bankAccount: bankAccount({ uid: 'uid-1' }),
        mode: 'new',
        newName: '  DSK Current ',
        accountId: 'stale',
      },
      {
        bankAccount: bankAccount({ uid: 'uid-2' }),
        mode: 'existing',
        newName: 'ignored name',
        accountId: 'acc-7',
      },
      {
        bankAccount: bankAccount({ uid: 'uid-3' }),
        mode: 'skip',
        newName: 'Savings',
        accountId: '',
      },
    ]

    expect(buildPairingRequest(rows)).toEqual({
      accounts: [
        { providerAccountUid: 'uid-1', newAccountName: 'DSK Current' },
        { providerAccountUid: 'uid-2', accountId: 'acc-7' },
      ],
    })
  })
})

describe('isPairingValid', () => {
  const row = (overrides: Partial<PairingRow>): PairingRow => ({
    bankAccount: bankAccount(),
    mode: 'new',
    newName: 'DSK',
    accountId: '',
    ...overrides,
  })

  it('rejects a blank new name, no chosen account and one account used twice', () => {
    expect(isPairingValid([row({ newName: '  ' })])).toBe(false)
    expect(isPairingValid([row({ mode: 'existing' })])).toBe(false)
    expect(
      isPairingValid([
        row({ mode: 'existing', accountId: 'acc-1' }),
        row({ bankAccount: bankAccount({ uid: 'uid-2' }), mode: 'existing', accountId: 'acc-1' }),
      ]),
    ).toBe(false)
  })

  it('accepts new and existing accounts mixed with skipped ones, and no import at all', () => {
    expect(isPairingValid([row({ mode: 'skip' })])).toBe(true)
    expect(
      isPairingValid([
        row({}),
        row({ bankAccount: bankAccount({ uid: 'uid-2' }), mode: 'existing', accountId: 'acc-1' }),
        row({ bankAccount: bankAccount({ uid: 'uid-3' }), mode: 'skip', newName: '' }),
      ]),
    ).toBe(true)
  })
})

describe('pairableAccounts', () => {
  it('offers only asset and liability accounts of the currency that are not paired elsewhere', () => {
    const accounts = [
      buildAccount({ id: 'asset', type: 'ASSET' }),
      buildAccount({ id: 'liability', type: 'LIABILITY' }),
      buildAccount({ id: 'expense', type: 'EXPENSE' }),
      buildAccount({ id: 'usd', currency: 'USD' }),
      buildAccount({ id: 'taken' }),
    ]

    expect(pairableAccounts(accounts, 'EUR', new Set(['taken'])).map((a) => a.id)).toEqual([
      'asset',
      'liability',
    ])
  })
})
