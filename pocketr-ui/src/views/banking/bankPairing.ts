import type { BankAccountChoice, PairBankAccountsRequest } from '@/types/banking'
import type { Account } from '@/types/ledger'

export type PairingMode = 'new' | 'existing' | 'skip'

/** What the user chose for one bank account of a connection. */
export interface PairingRow {
  bankAccount: BankAccountChoice
  mode: PairingMode
  newName: string
  accountId: string
}

/** The name a new Pocketr account starts with: bank and account name, or just the bank, or `fallback`. */
function defaultAccountName(
  account: BankAccountChoice,
  bankName: string,
  fallback: string,
): string {
  const name = [bankName, account.name ?? account.maskedIdentifier ?? '']
    .map((part) => part.trim())
    .filter(Boolean)
    .join(' ')
  return name || fallback
}

/**
 * One row per bank account: it starts as the Pocketr account it is paired with. Unpaired ones start as new
 * accounts while the connection has no pairing at all, and otherwise as not imported.
 * Banks often name every account after its owner, so a repeated name gets the end of its IBAN.
 */
export function buildPairingRows(
  accounts: BankAccountChoice[],
  bankName: string,
  fallbackName: string,
): PairingRow[] {
  const unpairedMode = accounts.some((account) => account.accountId) ? 'skip' : 'new'
  const names = accounts.map((account) => defaultAccountName(account, bankName, fallbackName))
  return accounts.map((bankAccount, index) => {
    const name = names[index]!
    const iban = bankAccount.maskedIdentifier ?? ''
    const isRepeated = names.filter((other) => other === name).length > 1
    return {
      bankAccount,
      mode: bankAccount.accountId ? 'existing' : unpairedMode,
      newName: isRepeated && !name.includes(iban) ? `${name} ${iban}` : name,
      accountId: bankAccount.accountId ?? '',
    }
  })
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
export function buildPairingRequest(rows: PairingRow[]): PairBankAccountsRequest {
  return {
    accounts: rows
      .filter((row) => row.mode !== 'skip')
      .map((row) =>
        row.mode === 'existing'
          ? { providerAccountUid: row.bankAccount.uid, accountId: row.accountId }
          : { providerAccountUid: row.bankAccount.uid, newAccountName: row.newName.trim() },
      ),
  }
}
