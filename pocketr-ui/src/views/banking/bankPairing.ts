import type { BankAccountChoice, PairBankAccount } from '@/types/banking'
import type { Account } from '@/types/ledger'

export type PairingMode = 'new' | 'existing' | 'skip'

/** What the user chose for one bank account of a connection. */
export interface PairingRow {
  bankAccount: BankAccountChoice
  mode: PairingMode
  newName: string
  accountId: string
}

/** The name a new Pocketr account starts with: bank, account name and the end of the IBAN, if known. */
function defaultAccountName(account: BankAccountChoice, bankName: string): string {
  return [bankName, account.name, account.maskedIdentifier]
    .map((part) => part?.trim())
    .filter(Boolean)
    .join(' ')
}

/**
 * One row per bank account: it starts as the Pocketr account it is paired with. Unpaired ones start as new
 * accounts while the connection has no pairing at all, and otherwise as not imported.
 */
export function buildPairingRows(accounts: BankAccountChoice[], bankName: string): PairingRow[] {
  const unpairedMode = accounts.some((account) => account.accountId) ? 'skip' : 'new'
  return accounts.map((bankAccount) => ({
    bankAccount,
    mode: bankAccount.accountId ? 'existing' : unpairedMode,
    newName: defaultAccountName(bankAccount, bankName),
    accountId: bankAccount.accountId ?? '',
  }))
}

/** The `accounts` a bank account can be paired with: ASSET or LIABILITY of its currency. */
export function pairableAccounts(
  accounts: Account[],
  currency: string,
  excludedIds: ReadonlySet<string>,
): Account[] {
  return accounts.filter(
    (account) =>
      (account.type === 'ASSET' || account.type === 'LIABILITY') &&
      account.currency === currency &&
      !excludedIds.has(account.id),
  )
}

/** A new account has a name, and an existing one is chosen only once. Pairing none is fine. */
export function isPairingValid(rows: PairingRow[]): boolean {
  const paired = rows.filter((row) => row.mode !== 'skip')
  const existingIds = paired.filter((row) => row.mode === 'existing').map((row) => row.accountId)
  return (
    paired.every((row) =>
      row.mode === 'new' ? row.newName.trim() !== '' : row.accountId !== '',
    ) && new Set(existingIds).size === existingIds.length
  )
}

/** The PATCH body: skipped rows are left out, and each row names an existing account or a new one, never both. */
export function buildPairingRequest(rows: PairingRow[]): PairBankAccount[] {
  return rows
    .filter((row) => row.mode !== 'skip')
    .map((row) =>
      row.mode === 'existing'
        ? { providerAccountUid: row.bankAccount.uid, accountId: row.accountId }
        : { providerAccountUid: row.bankAccount.uid, newAccountName: row.newName.trim() },
    )
}
