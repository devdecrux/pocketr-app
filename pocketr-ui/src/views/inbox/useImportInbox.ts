import { computed, ref } from 'vue'
import { approveInboxItems, linkInboxItem, listInbox, rejectInboxItems } from '@/api/banking'
import { resolveErrorMessage } from '@/api/errors'
import { usePagedList } from '@/components/lists/usePagedList'
import { translate } from '@/i18n/translate'
import { useBankingStore } from '@/stores/banking'
import { useCategoryStore } from '@/stores/category'
import { useCurrencyStore } from '@/stores/currency'
import type { AssignInboxItem, InboxItem } from '@/types/banking'
import { useOwnAccounts } from '@/views/banking/useOwnAccounts'

/** What the user chose for one imported row: where the other side goes and an optional category. */
interface RowDraft {
  counterAccountId: string
  categoryTagId: string | null
}

/**
 * The approve request items of `ids`: only rows that have a counter-account, the category only when one
 * is chosen. Rows outside `ids` are never sent.
 */
export function buildApproveItems(
  ids: string[],
  drafts: Record<string, RowDraft>,
): AssignInboxItem[] {
  return ids.flatMap((id) => {
    const draft = drafts[id]
    if (!draft?.counterAccountId) return []
    const item: AssignInboxItem = { id, counterAccountId: draft.counterAccountId }
    if (draft.categoryTagId) item.categoryTagId = draft.categoryTagId
    return [item]
  })
}

/**
 * State of the import Inbox: the rows of the current server-side page, the selection, the
 * counter-account and category chosen per row (and for many rows at once), and the actions on them.
 * Every action reloads the page (the last one, when this page no longer exists), which also updates
 * the sidebar badge; after a failed one this drops rows already handled elsewhere and keeps the
 * message. The selection covers the rows of the loaded page; the choices made per row are always kept.
 */
export function useImportInbox() {
  const bankingStore = useBankingStore()
  const categoryStore = useCategoryStore()
  const currencyStore = useCurrencyStore()
  const { accounts, load: loadAccounts } = useOwnAccounts()

  const { items, pagination, isLoading, loadError, load, goToPage, changePageSize } = usePagedList(
    listInbox,
    'errors.banking.loadInbox',
    ({ content, totalElements }) => {
      // The new rows are what the sidebar badge counts, on every page.
      bankingStore.inboxCount = totalElements
      // The selection only covers the rows on this page. Drafts stay: a stale one is never sent,
      // as only selected or approved ids are.
      const present = new Set(content.map((item) => item.id))
      select(selectedIds.value.filter((id) => present.has(id)))
    },
  )
  const isBusy = ref(false)
  // Also holds the failed accounts load of `init`, which a list load must not clear either.
  const actionError = ref('')
  const error = computed(() => actionError.value || loadError.value)
  const selectedIds = ref<string[]>([])
  const drafts = ref<Record<string, RowDraft>>({})
  const bulkDraft = ref<RowDraft>({ counterAccountId: '', categoryTagId: null })

  const approvableCount = computed(() => buildApproveItems(selectedIds.value, drafts.value).length)
  const allSelected = computed(
    () => items.value.length > 0 && selectedIds.value.length === items.value.length,
  )

  async function init(): Promise<void> {
    await Promise.all([
      load(),
      loadAccounts().catch(() => {
        actionError.value = translate('errors.accounts.load')
      }),
      categoryStore.load(),
      currencyStore.load(),
    ])
  }

  /**
   * Runs a write, then reloads, also when it failed: a row handled in another tab would otherwise
   * fail every retry. The write's message stays, also when the reload fails too.
   */
  async function act(action: () => Promise<void>, fallbackKey: string): Promise<void> {
    if (isBusy.value) return
    actionError.value = ''
    isBusy.value = true
    try {
      await action()
    } catch (caught: unknown) {
      actionError.value = resolveErrorMessage(caught, translate(fallbackKey))
    }
    // A load updates the badge itself; when it fails, the badge would still count the written rows.
    if (!(await load())) await bankingStore.refresh()
    isBusy.value = false
  }

  function draftOf(id: string): RowDraft {
    return drafts.value[id] ?? { counterAccountId: '', categoryTagId: null }
  }

  /** Money to or from an asset or liability account is a transfer or debt payment. */
  function isTransferAccount(accountId: string): boolean {
    const type = accounts.value.find((account) => account.id === accountId)?.type
    return type === 'ASSET' || type === 'LIABILITY'
  }

  /** Applies `patch`; transfers and debt payments have no category, so theirs is dropped. */
  function patchDraft(draft: RowDraft, patch: Partial<RowDraft>): RowDraft {
    const patched = { ...draft, ...patch }
    return isTransferAccount(patched.counterAccountId)
      ? { ...patched, categoryTagId: null }
      : patched
  }

  function setDraft(id: string, patch: Partial<RowDraft>): void {
    drafts.value = { ...drafts.value, [id]: patchDraft(draftOf(id), patch) }
  }

  function toggle(id: string): void {
    select(
      selectedIds.value.includes(id)
        ? selectedIds.value.filter((selected) => selected !== id)
        : [...selectedIds.value, id],
    )
  }

  function toggleAll(): void {
    select(allSelected.value ? [] : items.value.map((item) => item.id))
  }

  /** Gives one row a bulk choice; its own account is never its counter-account. */
  function applyBulk(id: string, { counterAccountId, ...choice }: Partial<RowDraft>): void {
    const ownAccountId = items.value.find((item) => item.id === id)?.accountId
    const canCounter = counterAccountId && counterAccountId !== ownAccountId
    setDraft(id, canCounter ? { ...choice, counterAccountId } : choice)
  }

  /** Gives every selected row what was just picked in bulk, and keeps the rest of each row. */
  function setBulkDraft(patch: Partial<RowDraft>): void {
    bulkDraft.value = patchDraft(bulkDraft.value, patch)
    selectedIds.value.forEach((id) => applyBulk(id, patch))
  }

  /**
   * Changes the selection. A row selected after a bulk pick gets it too, where it has no choice of its
   * own; an empty selection forgets the pick.
   */
  function select(ids: string[]): void {
    const added = ids.filter((id) => !selectedIds.value.includes(id))
    selectedIds.value = ids
    if (ids.length === 0) bulkDraft.value = { counterAccountId: '', categoryTagId: null }
    for (const id of added) {
      const own = draftOf(id)
      applyBulk(id, {
        counterAccountId: own.counterAccountId || bulkDraft.value.counterAccountId,
        categoryTagId: own.categoryTagId ?? bulkDraft.value.categoryTagId,
      })
    }
  }

  function approveIds(ids: string[]): Promise<void> {
    const assigned = buildApproveItems(ids, drafts.value)
    if (assigned.length === 0) return Promise.resolve()
    return act(() => approveInboxItems(assigned), 'errors.banking.approve')
  }

  const approveSelected = () => approveIds(selectedIds.value)
  const approveOne = (id: string) => approveIds([id])
  const rejectIds = (ids: string[]) => act(() => rejectInboxItems(ids), 'errors.banking.reject')
  function link(item: InboxItem): Promise<void> {
    const match = item.match
    if (!match) return Promise.resolve()
    return act(
      () => linkInboxItem(item.id, { ledgerTxnId: match.ledgerTxnId }),
      'errors.banking.link',
    )
  }

  return {
    items,
    pagination,
    accounts,
    isLoading,
    isBusy,
    error,
    selectedIds,
    drafts,
    bulkDraft,
    approvableCount,
    allSelected,
    init,
    goToPage,
    changePageSize,
    draftOf,
    isTransferAccount,
    setDraft,
    toggle,
    toggleAll,
    setBulkDraft,
    approveSelected,
    approveOne,
    rejectIds,
    link,
  }
}
