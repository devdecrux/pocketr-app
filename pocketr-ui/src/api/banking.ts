import { api } from '@/api/http'
import type {
  ApproveInboxItemsRequest,
  Bank,
  BankAccountChoices,
  BankAuthUrl,
  BankCallbackRequest,
  BankConnection,
  BankProvider,
  BankSyncLogEntry,
  BankSyncResult,
  InboxItem,
  InboxItemIdsRequest,
  LinkInboxItemRequest,
  PairBankAccountsRequest,
  SaveBankProviderRequest,
  StartBankConnectionRequest,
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
  provider: string,
  req: SaveBankProviderRequest,
): Promise<BankProvider> {
  return api
    .put(`${BASE}/providers/${provider}`, { json: req, timeout: PROVIDER_TIMEOUT_MS })
    .json<BankProvider>()
}

export function deleteProvider(provider: string): Promise<void> {
  return api
    .delete(`${BASE}/providers/${provider}`, { timeout: PROVIDER_TIMEOUT_MS })
    .then(() => undefined)
}

/** ISO 3166 codes of the countries the provider has banks in. */
export function listBankCountries(provider: string): Promise<string[]> {
  return api
    .get(`${BASE}/countries`, { searchParams: { provider }, timeout: PROVIDER_TIMEOUT_MS })
    .json<string[]>()
}

export function listBanks(provider: string, country: string): Promise<Bank[]> {
  return api
    .get(`${BASE}/banks`, { searchParams: { provider, country }, timeout: PROVIDER_TIMEOUT_MS })
    .json<Bank[]>()
}

export function listConnections(): Promise<BankConnection[]> {
  return api.get(`${BASE}/connections`).json<BankConnection[]>()
}

export function startConnection(req: StartBankConnectionRequest): Promise<BankAuthUrl> {
  return api
    .post(`${BASE}/connections`, { json: req, timeout: PROVIDER_TIMEOUT_MS })
    .json<BankAuthUrl>()
}

export function reconnectConnection(id: string): Promise<BankAuthUrl> {
  return api
    .post(`${BASE}/connections/${id}/reconnect`, { timeout: PROVIDER_TIMEOUT_MS })
    .json<BankAuthUrl>()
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

export function pairAccounts(id: string, req: PairBankAccountsRequest): Promise<BankConnection> {
  return api
    .patch(`${BASE}/connections/${id}/accounts`, { json: req, timeout: PROVIDER_TIMEOUT_MS })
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

export function approveInboxItems(req: ApproveInboxItemsRequest): Promise<void> {
  return api.post(`${BASE}/inbox/approve`, { json: req }).then(() => undefined)
}

export function linkInboxItem(id: string, req: LinkInboxItemRequest): Promise<void> {
  return api.post(`${BASE}/inbox/${id}/link`, { json: req }).then(() => undefined)
}

/** Deletes the drafts; a later sync whose range covers a rejected bank transaction brings it back. */
export function rejectInboxItems(req: InboxItemIdsRequest): Promise<void> {
  return api.post(`${BASE}/inbox/reject`, { json: req }).then(() => undefined)
}
