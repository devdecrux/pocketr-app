/** Wire types of `/api/v1/banking`; dates are ISO strings, ids are UUIDs, amounts signed minor units. */

/**
 * A bank data provider and the user's setup of it. `settings` holds the public fields only (for
 * Enable Banking `applicationId` and `redirectUrl`); secrets are never returned by the server.
 */
export interface BankProvider {
  provider: string
  configured: boolean
  settings: Record<string, string>
}

/** Secret fields (Enable Banking: `privateKeyPem`) are sent only when changed; absent keeps the stored value. */
export interface SaveBankProviderRequest {
  settings: Record<string, string>
}

export interface Bank {
  name: string
}

export interface BankConnectionAccount {
  accountName: string
  currency: string
}

export interface BankConnection {
  id: string
  provider: string
  bankName: string
  bankCountry: string
  validUntil: string
  expired: boolean
  accounts: BankConnectionAccount[]
}

export interface StartBankConnectionRequest {
  provider: string
  bankName: string
  bankCountry: string
}

export interface BankAuthUrl {
  authUrl: string
}

export interface BankCallbackRequest {
  code: string
  state: string
}

/** A bank account the user can import from. */
export interface BankAccountChoice {
  uid: string
  name: string | null
  currency: string
  maskedIdentifier: string | null
  /** The active Pocketr account it is paired with, if any. */
  accountId: string | null
  /** The bank did not return this paired account: `name` and `currency` are the Pocketr account's. */
  unavailable: boolean
}

export interface BankAccountChoices {
  connectionId: string
  bankName: string
  accounts: BankAccountChoice[]
  /** Pocketr accounts already paired through the user's other connections. */
  takenAccountIds: string[]
}

/** Exactly one of `accountId` (an existing account) and `newAccountName` is set. */
export interface PairBankAccount {
  providerAccountUid: string
  accountId?: string
  newAccountName?: string
}

/** Replaces the pairings of a connection: bank accounts left out are no longer imported. */
export interface PairBankAccountsRequest {
  accounts: PairBankAccount[]
}

/** Both days are included. */
export interface SyncBankAccountsRequest {
  dateFrom: string
  dateTo: string
}

export interface BankSyncResult {
  /** Names of the banks that could not be synced completely. */
  failedBanks: string[]
  /** Number of new sync log entries: payments that could not be imported. */
  notImportedCount: number
}

/** An event of a bank sync, such as a payment that could not be imported. */
export interface BankSyncLogEntry {
  id: string
  type: string
  reason: string
  bankName: string
  /**
   * What differs between types. For a payment that was not imported: `accountName`, `bookingDate`,
   * `valueDate`, `amount` (signed decimal), `currency`, `description` and `counterparty`, if known.
   */
  data: Partial<Record<string, string>>
  createdAt: string
}

export interface InboxMatch {
  ledgerTxnId: string
  txnDate: string
  description: string
}

export interface InboxItem {
  id: string
  accountId: string
  accountName: string
  bookingDate: string
  /** Signed: negative is money out. */
  amountMinor: number
  currency: string
  description: string
  match: InboxMatch | null
}

export interface ApproveInboxItem {
  id: string
  counterAccountId: string
  categoryTagId?: string
}

export interface ApproveInboxItemsRequest {
  items: ApproveInboxItem[]
}

export interface LinkInboxItemRequest {
  ledgerTxnId: string
}

export interface InboxItemIdsRequest {
  ids: string[]
}
