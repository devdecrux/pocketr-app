import { api } from '@/api/http'
import type {
  AssignInboxItem,
  Bank,
  BankAccountChoices,
  BankCallbackRequest,
  BankConnection,
  BankProvider,
  BankProviderId,
  BankSyncLogEntry,
  BankSyncResult,
  InboxItem,
  InitiateBankConnectionRequest,
  LinkInboxItemRequest,
  PairBankAccount,
  SaveBankProviderRequest,
  SyncBankAccountsRequest,
} from '@/types/banking'
import type { PagedResponse } from '@/types/ledger'

const BASE = '/api/v1/banking'

/** Covers the server's limit for one provider call (5 s connect + 15 s read). */
const PROVIDER_TIMEOUT_MS = 20_000

/** The server may make two provider calls: for the new session and to end the one it replaces. */
const CALLBACK_TIMEOUT_MS = 40_000

/** The server makes one provider call for the list and one for each account in it. */
const ACCOUNTS_TIMEOUT_MS = 60_000

export function listProviders(): Promise<BankProvider[]> {
  return api.get(`${BASE}/providers`).json<BankProvider[]>()
}

export function saveProvider(
  provider: BankProviderId,
  req: SaveBankProviderRequest,
): Promise<BankProvider> {
  return api
    .put(`${BASE}/providers/${provider}`, { json: req, timeout: PROVIDER_TIMEOUT_MS })
    .json<BankProvider>()
}

export function deleteProvider(provider: BankProviderId): Promise<void> {
  return api
    .delete(`${BASE}/providers/${provider}`, { timeout: PROVIDER_TIMEOUT_MS })
    .then(() => undefined)
}

export function listBanks(provider: BankProviderId, country: string): Promise<Bank[]> {
  return api
    .get(`${BASE}/banks`, { searchParams: { provider, country }, timeout: PROVIDER_TIMEOUT_MS })
    .json<Bank[]>()
}

export function listConnections(): Promise<BankConnection[]> {
  return api.get(`${BASE}/connections`).json<BankConnection[]>()
}

/** Returns the URL of the bank's login page. */
export function initiateConnection(req: InitiateBankConnectionRequest): Promise<string> {
  return api.post(`${BASE}/connections`, { json: req, timeout: PROVIDER_TIMEOUT_MS }).text()
}

/** Returns the URL of the bank's login page. */
export function initiateReconnect(id: string): Promise<string> {
  return api.post(`${BASE}/connections/${id}/reconnect`, { timeout: PROVIDER_TIMEOUT_MS }).text()
}

export function completeCallback(req: BankCallbackRequest): Promise<BankAccountChoices> {
  return api
    .post(`${BASE}/callback`, { json: req, timeout: CALLBACK_TIMEOUT_MS })
    .json<BankAccountChoices>()
}

/** Asks the bank for the connection's accounts. */
export function listBankAccounts(id: string): Promise<BankAccountChoices> {
  return api
    .get(`${BASE}/connections/${id}/accounts`, { timeout: ACCOUNTS_TIMEOUT_MS })
    .json<BankAccountChoices>()
}

/** Replaces the pairings of the connection: bank accounts left out are no longer imported. */
export function pairAccounts(id: string, accounts: PairBankAccount[]): Promise<BankConnection> {
  return api
    .patch(`${BASE}/connections/${id}/accounts`, { json: accounts, timeout: PROVIDER_TIMEOUT_MS })
    .json<BankConnection>()
}

export function disconnectConnection(id: string): Promise<void> {
  return api
    .delete(`${BASE}/connections/${id}`, { timeout: PROVIDER_TIMEOUT_MS })
    .then(() => undefined)
}

export function syncNow(req: SyncBankAccountsRequest): Promise<BankSyncResult> {
  return api
    .post(`${BASE}/sync`, { json: req, timeout: PROVIDER_TIMEOUT_MS })
    .json<BankSyncResult>()
}

/** One page of the sync log, newest first; `page` is zero-based. */
export function listSyncLog(page: number, size: number): Promise<PagedResponse<BankSyncLogEntry>> {
  return api
    .get(`${BASE}/sync-log`, { searchParams: { page: String(page), size: String(size) } })
    .json<PagedResponse<BankSyncLogEntry>>()
}

export function deleteSyncLogEntry(id: string): Promise<void> {
  return api.delete(`${BASE}/sync-log/${id}`).then(() => undefined)
}

/** One page of the Inbox; `page` is zero-based, as the ledger API's. */
export function listInbox(page: number, size: number): Promise<PagedResponse<InboxItem>> {
  return api
    .get(`${BASE}/inbox`, { searchParams: { page: String(page), size: String(size) } })
    .json<PagedResponse<InboxItem>>()
}

export function approveInboxItems(items: AssignInboxItem[]): Promise<void> {
  return api.post(`${BASE}/inbox/approve`, { json: items }).then(() => undefined)
}

export function linkInboxItem(id: string, req: LinkInboxItemRequest): Promise<void> {
  return api.post(`${BASE}/inbox/${id}/link`, { json: req }).then(() => undefined)
}

/** Deletes the drafts; a later sync whose range covers a rejected bank transaction brings it back. */
export function rejectInboxItems(ids: string[]): Promise<void> {
  return api.post(`${BASE}/inbox/reject`, { json: ids }).then(() => undefined)
}
