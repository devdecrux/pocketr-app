# Bank Sync Implementation Plan (Enable Banking)

Visual overview with diagrams: [`bank_sync_overview.html`](bank_sync_overview.html) (open in a browser).

## Status

- PR 0 is merged (#21).
- PR 1 to PR 3 are implemented on branch `feat/bank-sync`. They are not merged yet.
- Not yet tested end to end against the Enable Banking sandbox (see Verification).
- The code is the source of truth. Check a name there before relying on a name below.

## Context

Pocketr users want their bank accounts connected so that booked transactions arrive in the budgeting app without manual typing. Enable Banking covers Europe. Asia and USA providers are planned later and are out of scope here. Adding one means:

- a new `BankDataProvider` implementation
- its id in `BankProviderId`, in the backend enum and in the UI type
- a setup dialog in the UI
- its countries (`bankCountries.ts`) and its texts (`en`, `bg` and `de`)

The interface assumes a login that redirects to the bank and comes back with `code` and `state`. It may need changes when a provider's login works differently.

Guiding rules:

- Delegate all banking concerns to the provider: bank login, consent and bank API differences. Pocketr stores only what it needs to post a transaction, to sync again and to show the transactions it could not import.
- Pocketr is self-hosted for a family. Every user sets up their own provider app in Settings, connects their own banks and sees only their own connections and imports. Nothing is shared between users.
- There is no feature flag. Bank sync is always on, and nothing happens until a user sets up a provider.
- Each bank account has exactly one Pocketr counterpart account.
- Categorising is a manual step for now. Imports land in an Inbox, where the user picks the counter-account and category. An AI agent can take over this step later, and once it is mature the Inbox can post automatically.
- Make surgical changes. No over-engineering and no new dependencies. Add columns only when a feature needs them.

## Decisions

| Topic | Decision |
|---|---|
| Provider | Enable Banking, behind a `BankDataProvider` interface that has an `id` (`BankProviderId`), so other regions can plug in later |
| Provider settings | Per user and provider, in `bank_provider_credentials`. Enable Banking needs an application id, a private key (`.pem`, PKCS#8) and a redirect URL |
| Private key | Stored as plain text, with the same protection as the rest of the database. Never returned to the browser and never logged |
| Feature flag | None. Bank sync is always on |
| Transactions imported | Booked (`BOOK`) only. Pending ones have no stable id |
| Duplicates | `(account_id, external_ref)`, where `account_id` is the Pocketr counterpart account and `external_ref` = Enable Banking `entry_reference`, and nothing else: `transaction_id` can change between fetches. A bank row is skipped when it is already a draft (unique key on `bank_imported_txn`) or already on a ledger split of that account (`ledger_split.external_ref`) |
| Inbox storage | `bank_imported_txn` holds drafts only. Post and link move `external_ref` onto the bank account's ledger split and delete the draft. Reject deletes the draft |
| Rejected, deleted or moved entries | Come back as drafts on a later sync whose range covers them. The nightly sync fetches a day once, so that is usually a Sync now. Deciding again is the user's job |
| Description | The remittance information (the bank's own text for the transaction), lines joined by a space and trimmed, never cut. `bank_imported_txn.description` and `ledger_txn.description` are `text`. Empty when the bank sends none. Creditor and debtor names are not used for it, only shown in the sync log: banks fill them inconsistently (Revolut names the cardholder as the debtor of a card refund) |
| Transactions not imported | Written to `bank_txn_sync_log` and shown on the Sync log page, with a reason: `NO_REFERENCE` (no `entry_reference`), `OTHER_CURRENCY` (not the currency of the Pocketr account), `INVALID_AMOUNT` (more decimals than the currency allows) or `INCOMPLETE` (no usable date, amount, currency or direction). Pending transactions and transactions of 0.00 are left out and not logged: pending ones arrive later as booked, and 0.00 changes no balance |
| Pairing | The user may skip bank accounts ("Don't import"). A skipped bank account gets no `bank_account` row |
| Sync window | **Nightly**: exactly the previous calendar day, as the sync zone has it. No lookback and no catch-up after failed nights, by decision. **Sync now**: the From and To dates the user picks, both included, prefilled with yesterday. No per-user settings. A range that reaches further back than the bank allows is shortened to the last 89 days |
| Existing manual entries | The Inbox suggests a match (same account, same side and amount, ±3 days, not already linked, opening-balance transactions excluded) and the user can link it |
| Counter-account currency | May differ from the bank account's currency. The ledger converts |
| Categorising | Manual. No guessing logic in this round |
| Sync | 06:00 daily (cron, configurable zone) and **Sync now** |
| Bank picker | Pocketr dropdowns for country and bank. The countries are hard-coded per provider in the UI (30 for Enable Banking). The banks come from Enable Banking's `GET /aspsps`, served to the UI as Pocketr's `GET /banks`. Enable Banking needs the bank in `POST /auth` and has no hosted picker, and its JS widget is not used, so no third-party code runs in the app |
| JWT signing | Spring Security's `NimbusJwtEncoder` (`spring-security-oauth2-jose`, version from the Spring Boot BOM) and `RsaKeyConverters.pkcs8()` for the PEM. Only the jose module, not the resource-server starter, so login is unchanged |
| Session idle timeout | `server.servlet.session.timeout` stays 5m |
| PSU IP | `request.remoteAddr`. No forward-headers strategy is configured, by decision |
| Schema | Merged into `pocketr-api/src/main/resources/db/migration/V1__init.sql`. No separate migration: an existing database is rebuilt |

## PR 0: Edit transactions (pre-step, done)

Status: merged in #21 (`975e37a`). Do not rebuild it. This section stays as reference for PR 1 to PR 3. The merged code is the source of truth: check a name in it before relying on the name below.

Ledger transactions can currently be created and deleted, but not edited. Edit follows the delete approach: inside one database transaction it reverses the old splits' balance effect, then applies the new splits exactly as create does. The transaction keeps its `id`, `createdBy` and `createdAt`, so a bank import stays linked after an edit.

Backend:

- `PATCH /api/v1/ledger/transactions/{id}` takes the same body as create (`CreateTransactionDto`) and returns `TransactionDto`.
- `ManageLedger.updateTransaction`, in `services/ledger/ManageLedgerImpl.kt`:
  1. Load the transaction with a row lock (`PESSIMISTIC_WRITE`).
  2. Run `validateSplits` and `loadCurrency`.
  3. Lock the union of old and new account ids, sorted, using `findAllByIdInOrderByIdAsc`.
  4. Check the old side with the delete rules (`validateDeleteTransactionAccess`, archived check). Check the new side with the create rules (`validateAccountAccess`, `validateAccountsActive`, `loadCategoryTags`).
  5. Run `reverseCurrentBalanceProjection` on the old splits.
  6. Replace the splits using `buildSplits`, which is extracted from `buildTransaction` so create stays unchanged. Set `txnDate`, `description`, `currency` and `householdId`, and set `updatedAt` explicitly.
  7. Run `applyCurrentBalanceProjection` on the new splits.
- `deleteTransaction` uses the same locked load. This closes a race where two deletes could reverse a balance twice.

Frontend:

- `updateTxn` in `pocketr-ui/src/api/ledger.ts`.
- `TransactionForm` / `useTransactionDraft` accept an initial transaction. They inverse-map it into the tab for its kind and lock tab switching.
- `TransactionEditDialog.vue` follows the existing `useTargetAction` dialog pattern (as in `AccountRenameDialog.vue`).
- An Edit action sits next to Delete in `TransactionsList.vue` and in the details view. It is hidden for `OPENING_BALANCE` and `OPENING_DEBT`.
- i18n keys in `en`, `bg` and `de`.

## PR 1: Connect a bank

Status: implemented on `feat/bank-sync`.

Schema (in `V1__init.sql`):

```
bank_provider_credentials (owner_user_id, provider, settings TEXT)
                          PRIMARY KEY (owner_user_id, provider)
bank_connection    (id, owner_user_id, provider, bank_name, bank_country, session_id, valid_until)
bank_account       (id, connection_id ON DELETE CASCADE, account_id UNIQUE, provider_account_uid,
                    provider_account_key)
bank_imported_txn  (id, account_id, external_ref, booking_date, amount_minor, description)
                   UNIQUE (account_id, external_ref)
bank_txn_sync_log  (id, owner_user_id, type, reason, bank_name, data JSONB, created_at)
                   INDEX (owner_user_id, created_at)
ledger_split       + external_ref NULL
                   UNIQUE INDEX (account_id, external_ref) WHERE external_ref IS NOT NULL
```

- `settings` is a JSON object of strings, written and read with the app's Jackson. For Enable Banking it is `{"applicationId": ..., "privateKeyPem": ..., "redirectUrl": ...}`.
- A connection counts as expired once `valid_until` has passed. When the provider reports the session as expired early, `valid_until` is set to now. No status column is needed.
- A `bank_connection` row is created only when the callback succeeds, so there are no half-made rows.
- `provider_account_key` identifies the bank account across sessions, while `provider_account_uid` changes with each one. For Enable Banking it is `identification_hash`. It is never logged and never sent to the browser.
- `amount_minor` is signed: negative means money out.
- A `bank_imported_txn` row is a draft. It lives only until the user approves, links or rejects it.
- A `bank_txn_sync_log` row is one sync event. `type` is `TXN_NOT_IMPORTED` for now, and `reason` says why it happened (see Decisions). `data` holds only what differs between types, so a new type needs no schema change. For a transaction that was not imported it is `accountName`, `bookingDate`, `valueDate`, `amount`, `currency`, `description` and `counterparty`, all as text, with unknown ones left out. IBANs are not stored. `bank_name` is the name at that time, and there is no link to the connection, so the log survives a disconnect.
- `ledger_split.external_ref` is set by the Inbox only, never by the user. It sits on the split of the bank's Pocketr account, so a transfer between two connected accounts carries both banks' references.
- Editing a ledger transaction keeps a bank reference while its account stays on the transaction. Each reference moves to at most one free new split of that account: the best one by side, then by amount. Moving the transaction off that account drops it, and a later sync whose range covers the row imports it again.
- Deleting the ledger transaction drops the reference, and a later sync whose range covers the row imports it again.
- Drafts reference the Pocketr account, not the bank link, so a reconnect never duplicates anything.

Backend (`services/banking/`):

- `provider/BankDataProvider.kt` is the interface. Every method takes the caller's stored settings as a `Map<String, String>`. It has:
  - `id`, a `BankProviderId`, e.g. `ENABLE_BANKING`
  - `mergeSettings`, `settingsWithoutSecrets` and `redirectUrl`, which hold the provider's own settings rules
  - `listBanks`, `initiateAuthorization`, `createSession`, `fetchAccounts`, `deleteSession` and `fetchBookedTransactions`
- `BankProviders` finds the implementation by its `BankProviderId` and reads and writes the settings JSON.
- `ManageBankProviders` / `ManageBankProvidersImpl` list, save and remove a user's provider settings.
- `provider/enablebanking/` holds the client, the JWT signer, the mapper and `EnableBankingSettings`, following the `services/currency/frankfurter/FrankfurterClient.kt` pattern.
- Enable Banking settings rules:
  - application id: required, at most 255 characters
  - private key: an unencrypted PKCS#8 PEM, at most 16 KB. Saving checks only that it can be parsed, not that it belongs to the application id. A blank key on save keeps the stored one. It is required when nothing is stored yet
  - redirect URL: an absolute `https://` URL, also for `localhost`, no user info or fragment, a path ending in `/banking/callback`. There is no length limit
  - `settingsWithoutSecrets` returns the application id and the redirect URL only
- Changing the settings:
  - Saving never deletes connections. After a new application id or key, a connection Enable Banking no longer accepts expires when it is next used, and a reconnect keeps the account pairings it can match. A mistyped id can simply be corrected.
  - Removing the provider deletes the user's connections of that provider and their bank accounts. The provider sessions are ended after the database commit, best effort. Imports, the sync log and the ledger stay.
- The JWT header is `typ: JWT`, `alg: RS256`, with `kid` set to the application id. Claims are `iss: enablebanking.com`, `aud: api.enablebanking.com`, `iat`, and `exp` = `iat` + 1h. Every request signs a new token.
- The client uses its own `RestClient` with a longer read timeout (5 s connect, 15 s read). Errors are mapped from the Enable Banking `error` code, not the HTTP status. Pocketr keeps only the codes it acts on: `SESSION_ENDED` (Enable Banking's `EXPIRED_SESSION`, `REVOKED_SESSION`, `CLOSED_SESSION` and `SESSION_DOES_NOT_EXIST`), `WRONG_TRANSACTIONS_PERIOD` and `REDIRECT_URI_NOT_ALLOWED`. Anything else is `OTHER`; the log has Enable Banking's own code.
- Connect flow:
  1. `POST /connections` with the provider, bank and country. Pocketr calls `POST /auth` with a random `state` (32 bytes). The state is stored in the user's HttpSession together with the provider, the bank and the connection id (for a reconnect). It is single-use. The consent asks for `valid_until` = now + the ASPSP's `maximum_consent_validity` (90 days when the bank gives none).
  2. The bank redirects to the user's redirect URL, which points at the SPA route `/banking/callback`.
  3. `POST /callback` checks `state`, drops it when it matches (an old callback page must not end the current attempt), then calls `POST /sessions` with the code. A new connection row is created here, and the connection is complete. Its accounts can be chosen now or any time later.
  4. The user pairs each bank account with a Pocketr counterpart, or closes the dialog and does it later from Settings: a new ASSET account (the default while the connection has no pairing), an existing unlinked ASSET or LIABILITY account in the same currency, or "Don't import". A new account whose name an active account of the same type and currency already has is a 400, and nothing is saved. A suggested name always ends with the last four digits of the IBAN, when the bank gives one. Pairing imports nothing and asks for no period: the first import is the next nightly sync or a Sync now.
- Accounts can be added, changed and removed any time, down to none, without a new bank sign-in. Pocketr does not store the bank's account list: `GET /connections/{id}/accounts` asks Enable Banking (`GET /sessions/{id}`, then `GET /accounts/{uid}/details` for each account). When the bank fails on one account, a paired one stays in the list, marked as unavailable: saving keeps its pairing unless the user chooses "Don't import". An unpaired one is left out. The uids, keys and currencies of the listed accounts stay in the HttpSession (`BankAccountsToPair`), so saving needs no second request. Saving replaces all pairings of the connection. Removing one only stops its import: the Pocketr account, its transactions and its drafts stay. Days missed meanwhile need a Sync now.
- Reconnect repeats the flow, for an expired connection or, with "Share more accounts" in the accounts dialog, for an active one whose consent lacks an account. The callback gives the connection the new session and `valid_until` at once and keeps each pairing, matched by `provider_account_key` and currency (accounts in several currencies can share one IBAN). A bank account the bank no longer shares is unpaired. The old session is deleted at the provider after the database commit, best effort. Then the same dialog opens, with new bank accounts set to "Don't import".
- Disconnect deletes the connection and its bank accounts, then calls `DELETE /sessions/{id}` after the database commit, best effort. Posted ledger transactions, imports and the sync log are kept.
- App-wide config stays in `application.yaml`, prefix `pocketr.banking`:
  - `enable-banking.base-url` (`POCKETR_BANKING_ENABLE_BANKING_BASE_URL`)
  - `sync.cron` (`POCKETR_BANKING_SYNC_CRON`)
  - `sync.zone` (`POCKETR_BANKING_SYNC_ZONE`)
- There are no env vars, key file or `docker-compose.yaml` mount for the application id, the key or the redirect URL. `.gitignore` still covers `*.pem`.

Endpoints (base `/api/v1/banking`), in `controllers/`: `BankProviderController` (`/providers`), `BankConnectionController` (`/banks`, `/connections`, `/callback`), `BankSyncController` (`/sync`, `/sync-log`) and `ImportInboxController` (`/inbox`). An unknown provider id is a 400.

| Method | Path | Purpose |
|---|---|---|
| GET | `/providers` | Every registered provider, with `configured` and its settings without secrets |
| PUT | `/providers/{provider}` | Save the caller's settings. Body `{settings: {...}}`. A blank or missing secret keeps the stored one |
| DELETE | `/providers/{provider}` | Remove the caller's settings and connections of that provider |
| GET | `/banks?provider=&country=` | Bank list for the picker. Enable Banking: only banks with a personal login, the only kind Pocketr uses |
| GET | `/connections` | The caller's connections (all providers) with their paired accounts |
| POST | `/connections` | Initiate a connection. Body `{provider, bankName, bankCountry}`. Returns the bank login URL as plain text |
| POST | `/connections/{id}/reconnect` | Initiate a reconnect. Returns the bank login URL as plain text |
| POST | `/callback` | Exchange `code` + `state`. Returns the bank accounts, each with the Pocketr account it is paired with |
| GET | `/connections/{id}/accounts` | Ask the bank for the connection's accounts. Same answer as the callback. An ended session expires the connection and is a 400 |
| PATCH | `/connections/{id}/accounts` | Replace the pairings of the connection. Body: a JSON array of `{providerAccountUid, accountId}` or `{providerAccountUid, newAccountName}`; an empty array ends every import. Imports nothing |
| DELETE | `/connections/{id}` | Disconnect |
| POST | `/sync` | Sync now (PR 2). Body `{dateFrom, dateTo}`, both days included. `dateFrom` after `dateTo` is a 400 |
| GET | `/sync-log?page=&size=` | Sync log entries, newest first, one page at a time (PR 2) |
| DELETE | `/sync-log/{id}` | Delete one of the caller's own entries (PR 2) |
| GET | `/inbox?page=&size=` | Drafts, one page at a time (PR 3) |
| POST | `/inbox/approve` | Approve drafts (PR 3). Body: a JSON array of `{id, counterAccountId, categoryTagId?}` |
| POST | `/inbox/{id}/link` | Link to an existing ledger transaction (PR 3) |
| POST | `/inbox/reject` | Reject (delete) drafts (PR 3). Body: a JSON array of draft ids |

Every paged list, also the ledger's transaction list, takes a `size` from 1 to 100. Anything else, or a negative `page`, is a 400.

Every endpoint except the provider ones answers 400 "Bank sync is not set up" when the caller has no settings for the provider. The connection list, the Inbox and the sync log work without settings.

When the provider fails or rejects a request, for example while loading banks or initiating a connection, the answer is a 503 with a general message. Details go to the server log only.

UI:

- `SettingsBankConnectionsCard.vue` is the single "Bank sync" card in Settings:
  - Header: **Sync log**, **Sync now** and **Connect a bank**. Sync log opens `/banking/sync-log`. Connect is disabled with a hint until a provider is set up. Sync now is disabled until a connection is active and has a paired account.
  - Providers list: one row per provider from `GET /providers`, with its name, region, a short application id and a Set up / Edit button that opens the provider's dialog. The dialog comes from a small map `{ ENABLE_BANKING: EnableBankingSetupDialog }`.
  - Connections list: all connections of all providers, with expiry, Disconnect, and Accounts or, once expired, Reconnect.
- `EnableBankingSetupDialog.vue`: application id, redirect URL (prefilled with `${origin}/banking/callback` when Pocketr is open over HTTPS, otherwise empty with a warning that HTTPS is required) and a `.pem` upload. The key is never shown back. Save, Remove, and a confirmation before removing, which deletes the connections.
- `BankConnectDialog.vue`: asks for the provider only when more than one is set up, then country (hard-coded per provider in `views/banking/bankCountries.ts`; names come from `Intl.DisplayNames`), then bank (loaded from `GET /banks`).
- `/banking/callback` (`requiresAuth`, `BankingCallbackPage.vue`): the login guard already keeps `redirect: to.fullPath`.
- `BankAccountPairingDialog.vue`: opens after the callback and from the Accounts button of a connection.
- `BankSyncDialog.vue` (PR 2): Sync now asks for From and To, both prefilled with yesterday, and syncs all of the user's connections for that range. It closes when every bank was synced and every transaction was imported. Otherwise it stays open with the names of the banks that failed, the number of transactions that were not imported and a link to the sync log, or the error of a failed request. The connections and the Inbox badge refresh after every attempt, because some banks may have been synced.
- `/banking/sync-log` (`BankSyncLogPage.vue`, PR 2): the entries with date, bank and account, description and counterparty, amount, reason with the date it was logged, and a **Delete** button with a confirmation, with the same table and paging as the Inbox (cards below `lg`). It has no sidebar item: the ways in are the Bank sync card and the Sync now dialog.

## PR 2: Sync

Status: implemented on `feat/bank-sync`.

- `BankSyncServiceImpl` loops over each paired bank account of an unexpired connection. Each connection uses its owner's settings for its provider. A connection whose owner has no settings is skipped and logged. Archived Pocketr accounts are left out and don't count as failed.
  - Nightly: `date_from` = `date_to` = yesterday. `BankSyncScheduler` computes it in the sync zone.
  - Sync now: `date_from` and `date_to` are the caller's dates. A `date_to` after the server's today is accepted, because the browser can be a day ahead.
  - When the bank refuses the period (`WRONG_TRANSACTIONS_PERIOD`), it retries once with `date_from` = today − 89 days (UTC) and the same `date_to`, but only when that start is later than the requested one and not after `date_to`.
  - Enable Banking includes both dates and assumes UTC for them. With a zone other than UTC, a bank that filters by time instead of by booking date can place transactions around midnight on the neighbouring day.
  - Enable Banking requires the same parameters again with every `continuation_key`.
  - It sends `transaction_status=BOOK` and follows `continuation_key` until none is returned.
  - The provider mapper sets `external_ref` and the description (see Decisions). Rows it cannot fully read, for example without a credit/debit indicator, are returned with the data they have, so the direction of money is never guessed. The service leaves out zero amounts. It writes every other row it cannot import to `bank_txn_sync_log`, in the same database transaction as the imported rows, for the nightly sync and Sync now alike.
  - The log is an audit record: every sync adds an entry for every transaction it could not import, also when an earlier sync already logged it.
  - It writes with `BankImportedTxnRepository.insertIfNew`, a native `INSERT ... SELECT ... WHERE NOT EXISTS (ledger split on the account with that external_ref) ON CONFLICT (account_id, external_ref) DO NOTHING`.
  - Before inserting, it takes the row lock on the Pocketr account that approving and linking also take. So an insert never runs between writing `ledger_split.external_ref` and deleting the draft.
- Each connection syncs on its own, and so does each account in it, so one failure doesn't stop the others. When a connection cannot even be loaded (e.g. corrupt settings), the others still sync. Failures are logged per account or connection, followed by a summary of the run.
- Error handling per account:
  - `SESSION_ENDED`: Set the connection's `valid_until` to now, so the UI shows Reconnect and later runs skip it.
  - Any other error: log it, skip that account for this run and keep its stored data. Nothing retries the day: the next nightly run fetches its own day only, so the user fetches the missed one with Sync now.
- `BankSyncScheduler` runs `@Scheduled(cron = "${pocketr.banking.sync.cron}", zone = "${pocketr.banking.sync.zone}")` and sends no PSU headers. The defaults (`0 0 6 * * *`, `Europe/Sofia`) are only in `application.yaml`. The run is 1 background read per account per day, which stays under the PSD2 limit of 4.
- `POST /api/v1/banking/sync` syncs only the caller's accounts and sends PSU headers (IP, User-Agent, Accept*), so it doesn't count toward the bank's daily background limit. It returns 200 with `{ "failedBanks": ["DSK Bank"], "notImportedCount": 2 }`. `failedBanks` has the name, once each, of every bank with a connection that could not be loaded, has no usable provider settings, or has at least one account that failed. `notImportedCount` is the number of transactions this sync could not import, each a new sync log entry. After a nightly sync the user sees new entries only when opening the page. An invalid range is a 400.

## PR 3: Inbox

Status: implemented on `feat/bank-sync`.

- `GET /api/v1/banking/inbox` returns the caller's drafts, at most 100 per page, each with an optional match candidate. A candidate is a ledger transaction of the caller on the counterpart account with the same side and amount, within ±3 days, whose split on that account has no `external_ref`, and that is not an opening-balance or opening-debt entry. The closest date wins, and a page suggests each split only once.
- `POST /api/v1/banking/inbox/approve` posts up to 100 drafts to the ledger, a JSON array of `{id, counterAccountId, categoryTagId?}` (`AssignInboxItemDto`), through `ManageLedger.createTransaction` in INDIVIDUAL mode with `txnDate` = `booking_date`. All items post in one database transaction, so a failure rolls back all of them. More than 100 items or a duplicate id is a 400:
  - Money out: DEBIT the counter-account, CREDIT the bank counterpart.
  - Money in: the reverse.
  - The category goes on the counter-account split.
  - The counter-account must differ from the bank counterpart. It may be in another currency, and the ledger converts.
  - The bank counterpart's split gets the draft's `external_ref`, and the draft is deleted.
- `POST /api/v1/banking/inbox/{id}/link` applies the same rules as the match candidate: a split on the counterpart account with the same side and amount, within ±3 days, no `external_ref` yet, and not an opening-balance or opening-debt entry. Anything else is a 400. That split gets the draft's `external_ref`, and the draft is deleted. Access follows from owning the counterpart account.
- Transfers between two of the caller's connected accounts need no extra flow. The user approves the import on one side, with the other side's counterpart as the counter-account. That ledger transaction then becomes the match candidate for the import on the other side, which the user links.
- `POST /api/v1/banking/inbox/reject` deletes the drafts, with the same limit of 100 and the same duplicate check as approve. The UI asks for a confirmation before a bulk reject. There is no ignored list and no restore.
- UI: an `/inbox` route with a nav badge in `layout/AppSidebar.vue`, `ImportInboxPage.vue`, `ImportInboxList.vue` and `useImportInbox.ts`. A counter-account or category picked in bulk goes to the selected rows at once. A row selected later gets it only where it has no choice of its own. When the counter-account is an asset or liability, the row is a transfer or debt payment and has no category. The Income tab of the transaction form has a category field too, so money in keeps its category when it is edited. From and To follow the amount's sign: money out goes from the bank account to the picked counter-account, money in the other way.

## Security and privacy

- The private key is stored as plain text in `bank_provider_credentials`, with the same protection as the rest of the database. It is never returned to the browser, never logged and never committed. The settings DTO prints only key names.
- The redirect URL is the user's own setting, validated as above. The callback requires the single-use `state` from the caller's own session.
- Every banking query is scoped to `owner_user_id`. Other users' ids return 404.
- Posting and editing reuse the ledger's existing ownership, balance and validation rules.
- Pocketr does not store bank credentials, IBANs, counterparty account numbers, balances or raw bank payloads. For a transaction that could not be imported, the sync log keeps the counterparty's name, but no IBAN, until the user deletes the entry.
- Nothing runs for a user until they set up a provider. There is no flag to switch.

Enable Banking's free (restricted) mode has three limits to keep in mind:

- Every account must first be linked in the Enable Banking Control Panel of the application it is used with, which involves a login at that account's bank. Accounts that are not linked come back empty. With one application per user, each family member links their own accounts in their own application.
- Enable Banking describes restricted mode as "individual non-commercial use" of "own accounts". Each person registering their own application and linking only their own accounts fits that description. Check its terms before linking anyone else's accounts.
- Whoever operates the server holds the database, including every user's stored application id and private key, which the unattended 06:00 sync needs. Pocketr isolates users inside the app, but it cannot hide data from the server operator.

## Tests

Add only meaningful tests, as `AGENTS.md` requires.

- Edit (done in #21):
  - balances and projections are correct after changing the amount or the accounts
  - the projection mismatch count stays 0
  - a failed validation changes nothing
  - an archived old account is rejected
  - another user's transaction is rejected
  - frontend round trip per kind (transaction → draft → request)
- Banking:
  - the JWT signature verifies against the public key
  - the client follows pagination and maps error codes
  - PSU headers are sent only on manual sync
  - amount strings parse to minor units (EUR, JPY, BHD)
  - re-sync is idempotent, skips rows already on a ledger split of the account, the nightly run asks for the previous day of the sync zone, and Sync now asks for the chosen range
  - only BOOK transactions are imported
  - each reason a transaction is not imported is logged with its data, and a repeated sync or an identical transaction adds its own entry
  - the `data` JSON survives the round trip to PostgreSQL
  - the sync log page lists and deletes entries, and the Sync now dialog shows the count and the link
  - `SESSION_ENDED` sets `valid_until`; any other error skips only that account
  - Sync now names the banks that failed and still syncs the others; the page refreshes after every attempt
  - provider settings: validation, a blank key keeps the stored one, a changed setup keeps the connections
  - approved transactions are balanced with correct sides
  - the category is on the counter split
  - link validation works
  - a transfer approved from one connected account is the match candidate on the other
  - editing keeps `external_ref` while the bank account stays, and drops it when the account changes
  - reject deletes the drafts
  - another user's connection, import or sync log entry is rejected
  - `state` is single-use
  - a reconnect recognises each bank account, also with new uids in another order
  - a duplicate name for a new account is rejected and changes nothing

## Verification

- `./gradlew ktlintFormat`, then `./gradlew test`. In `pocketr-ui`: `npm run type-check`, `npm run lint`, `npx vitest run`.
- End to end with an Enable Banking Sandbox app and the Mock ASPSP. This has not been done yet:
  1. In Settings, set up Enable Banking with the sandbox application id, its key and a redirect URL.
  2. Connect a bank and pair its accounts.
  3. Run Sync now for a range that has transactions.
  4. Approve, link, reject and edit imports.
  5. Sync again. Approved and linked rows should not come back, rejected ones inside the chosen range should, and balances should be correct.
- Then register a Production app in restricted mode and link real accounts.

## Later

- AI categorising, followed by automatic posting.
- Asia and USA providers (see Context for what each one needs).
- Pending transactions.
- Banks that fail completely in the sync log, as a new `type`.
- Any further stored columns, only when a feature needs them.
