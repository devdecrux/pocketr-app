import { describe, expect, it, vi } from 'vitest'
import { approveInboxItems, linkInboxItem, listInbox, rejectInboxItems } from '@/api/banking'
import { useBankingStore } from '@/stores/banking'
import type { InboxItem } from '@/types/banking'
import type { PagedResponse } from '@/types/ledger'
import { buildAccount, httpError } from '@/__tests__/support/fixtures'
import { buildApproveItems, useImportInbox } from '@/views/inbox/useImportInbox'
import { listAccounts } from '@/api/accounts'

function buildItem(overrides: Partial<InboxItem> = {}): InboxItem {
  return {
    id: 'imp-1',
    accountId: 'bank-eur',
    accountName: 'DSK Current',
    bookingDate: '2026-11-12',
    amountMinor: -4250,
    currency: 'EUR',
    description: 'LIDL BULGARIA',
    match: null,
    ...overrides,
  }
}

const ROWS = [
  buildItem({ id: 'imp-1' }),
  buildItem({ id: 'imp-2', description: 'BILLA SOFIA', amountMinor: -1890 }),
  buildItem({ id: 'imp-3', description: 'SHELL', amountMinor: -6120 }),
]

function inboxPage(
  content: InboxItem[],
  overrides: Partial<PagedResponse<InboxItem>> = {},
): PagedResponse<InboxItem> {
  return {
    content,
    page: 0,
    size: 15,
    totalElements: content.length,
    totalPages: content.length ? 1 : 0,
    ...overrides,
  }
}

async function loadedInbox(rows: InboxItem[] = ROWS) {
  vi.mocked(listInbox).mockResolvedValue(inboxPage(rows))
  vi.mocked(listAccounts).mockResolvedValue([
    buildAccount({ id: 'bank-eur', name: 'DSK Current' }),
    buildAccount({ id: 'groceries', name: 'Groceries', type: 'EXPENSE' }),
    buildAccount({ id: 'savings', name: 'Savings' }),
    buildAccount({ id: 'card', name: 'Credit card', type: 'LIABILITY' }),
  ])
  const inbox = useImportInbox()
  await inbox.init()
  return inbox
}

describe('buildApproveItems', () => {
  it('sends only the listed rows that have a counter-account, and a category only when chosen', () => {
    const drafts = {
      'imp-1': { counterAccountId: 'groceries', categoryTagId: 'food' },
      'imp-2': { counterAccountId: 'groceries', categoryTagId: null },
      'imp-3': { counterAccountId: '', categoryTagId: 'food' },
      'imp-4': { counterAccountId: 'groceries', categoryTagId: null },
    }

    expect(buildApproveItems(['imp-1', 'imp-2', 'imp-3'], drafts)).toEqual([
      { id: 'imp-1', counterAccountId: 'groceries', categoryTagId: 'food' },
      { id: 'imp-2', counterAccountId: 'groceries' },
    ])
  })
})

describe('useImportInbox', () => {
  it("applies the bulk choice to the selected rows only, and never a row's own account as its counter-account", async () => {
    const inbox = await loadedInbox([...ROWS, buildItem({ id: 'imp-4', accountId: 'groceries' })])
    inbox.toggle('imp-1')
    inbox.toggle('imp-2')
    inbox.toggle('imp-4')
    inbox.setBulkDraft({ counterAccountId: 'groceries', categoryTagId: 'food' })

    expect(inbox.drafts.value).toEqual({
      'imp-1': { counterAccountId: 'groceries', categoryTagId: 'food' },
      'imp-2': { counterAccountId: 'groceries', categoryTagId: 'food' },
      'imp-4': { counterAccountId: '', categoryTagId: 'food' },
    })
  })

  it('applies a bulk category alone, keeping the counter-accounts already chosen', async () => {
    const inbox = await loadedInbox()
    inbox.setDraft('imp-1', { counterAccountId: 'groceries' })
    inbox.toggle('imp-1')
    inbox.toggle('imp-2')
    inbox.setBulkDraft({ categoryTagId: 'food' })

    expect(inbox.drafts.value).toEqual({
      'imp-1': { counterAccountId: 'groceries', categoryTagId: 'food' },
      'imp-2': { counterAccountId: '', categoryTagId: 'food' },
    })
  })

  it('gives the bulk choice to a row selected later only where it has none, and forgets it with the selection', async () => {
    const inbox = await loadedInbox()
    inbox.setDraft('imp-2', { counterAccountId: 'rent' })
    inbox.toggle('imp-1')
    inbox.setBulkDraft({ counterAccountId: 'groceries', categoryTagId: 'food' })

    inbox.toggle('imp-2')

    expect(inbox.drafts.value['imp-2']).toEqual({ counterAccountId: 'rent', categoryTagId: 'food' })

    inbox.toggle('imp-1')
    inbox.toggle('imp-2')
    inbox.toggle('imp-3')

    expect(inbox.draftOf('imp-3')).toEqual({ counterAccountId: '', categoryTagId: null })
  })

  it('approves the selected rows, keeping a row category the bulk choice leaves empty, then reloads the list and the badge', async () => {
    const inbox = await loadedInbox()
    inbox.setDraft('imp-1', { categoryTagId: 'food' })
    inbox.toggle('imp-1')
    inbox.toggle('imp-2')
    inbox.setBulkDraft({ counterAccountId: 'groceries' })
    vi.mocked(approveInboxItems).mockResolvedValue()
    vi.mocked(listInbox).mockResolvedValue(inboxPage([ROWS[2]!]))

    await inbox.approveSelected()

    expect(approveInboxItems).toHaveBeenCalledExactlyOnceWith([
      { id: 'imp-1', counterAccountId: 'groceries', categoryTagId: 'food' },
      { id: 'imp-2', counterAccountId: 'groceries' },
    ])
    expect(inbox.items.value.map((item) => item.id)).toEqual(['imp-3'])
    expect(inbox.selectedIds.value).toEqual([])
    expect(useBankingStore().inboxCount).toBe(1)
  })

  it.each(['savings', 'card'])(
    'approves a row to %s without the category chosen before',
    async (counterAccountId) => {
      const inbox = await loadedInbox()
      inbox.setDraft('imp-1', { counterAccountId: 'groceries', categoryTagId: 'food' })
      inbox.setDraft('imp-1', { counterAccountId })

      await inbox.approveOne('imp-1')

      expect(approveInboxItems).toHaveBeenCalledExactlyOnceWith([{ id: 'imp-1', counterAccountId }])
    },
  )

  it('gives a bulk category to the selected rows except transfers and debt payments', async () => {
    const inbox = await loadedInbox()
    inbox.setDraft('imp-1', { counterAccountId: 'groceries' })
    inbox.setDraft('imp-2', { counterAccountId: 'savings' })
    inbox.setDraft('imp-3', { counterAccountId: 'card' })
    inbox.toggleAll()
    inbox.setBulkDraft({ categoryTagId: 'food' })

    await inbox.approveSelected()

    expect(approveInboxItems).toHaveBeenCalledExactlyOnceWith([
      { id: 'imp-1', counterAccountId: 'groceries', categoryTagId: 'food' },
      { id: 'imp-2', counterAccountId: 'savings' },
      { id: 'imp-3', counterAccountId: 'card' },
    ])
  })

  it('drops the bulk category when the bulk account makes the rows transfers', async () => {
    const inbox = await loadedInbox()
    inbox.setDraft('imp-3', { counterAccountId: 'groceries' })
    inbox.toggle('imp-1')
    inbox.setBulkDraft({ categoryTagId: 'food' })
    inbox.setBulkDraft({ counterAccountId: 'savings' })
    inbox.toggle('imp-3')

    await inbox.approveSelected()

    expect(approveInboxItems).toHaveBeenCalledExactlyOnceWith([
      { id: 'imp-1', counterAccountId: 'savings' },
      { id: 'imp-3', counterAccountId: 'groceries' },
    ])
  })

  it('updates the badge even when the reload after a write fails', async () => {
    const inbox = await loadedInbox()
    vi.mocked(rejectInboxItems).mockResolvedValue()
    vi.mocked(listInbox)
      .mockRejectedValueOnce(httpError('Inbox is down', 503))
      .mockResolvedValueOnce(inboxPage([ROWS[1]!], { size: 1, totalElements: 2, totalPages: 2 }))

    await inbox.rejectIds(['imp-1'])

    expect(inbox.error.value).toBe('Inbox is down')
    expect(useBankingStore().inboxCount).toBe(2)
  })

  it('keeps the rows, the selection, the choices and the error when approving fails', async () => {
    const inbox = await loadedInbox()
    inbox.toggle('imp-1')
    inbox.setBulkDraft({ counterAccountId: 'groceries', categoryTagId: 'food' })
    vi.mocked(approveInboxItems).mockRejectedValue(httpError('Account is archived', 400))

    await inbox.approveSelected()

    expect(inbox.error.value).toBe('Account is archived')
    expect(inbox.items.value).toHaveLength(3)
    expect(inbox.selectedIds.value).toEqual(['imp-1'])
    expect(inbox.drafts.value['imp-1']).toEqual({
      counterAccountId: 'groceries',
      categoryTagId: 'food',
    })
    expect(inbox.isBusy.value).toBe(false)
  })

  it('drops a row handled in another tab when approving fails, so a retry approves the remaining rows', async () => {
    const inbox = await loadedInbox()
    inbox.toggleAll()
    inbox.setBulkDraft({ counterAccountId: 'groceries', categoryTagId: 'food' })
    vi.mocked(approveInboxItems)
      .mockRejectedValueOnce(httpError('Inbox item not found', 404))
      .mockResolvedValueOnce()
    vi.mocked(listInbox).mockResolvedValue(inboxPage([ROWS[1]!, ROWS[2]!]))

    await inbox.approveSelected()

    expect(inbox.error.value).toBe('Inbox item not found')
    expect(inbox.items.value.map((item) => item.id)).toEqual(['imp-2', 'imp-3'])
    expect(inbox.selectedIds.value).toEqual(['imp-2', 'imp-3'])

    await inbox.approveSelected()

    expect(approveInboxItems).toHaveBeenLastCalledWith([
      { id: 'imp-2', counterAccountId: 'groceries', categoryTagId: 'food' },
      { id: 'imp-3', counterAccountId: 'groceries', categoryTagId: 'food' },
    ])
    expect(inbox.error.value).toBe('')
  })

  it('links a matched row to the ledger transaction it matched, and rejects by id', async () => {
    const matched = buildItem({
      id: 'imp-9',
      match: { ledgerTxnId: 'txn-7', txnDate: '2026-11-10', description: 'Salary' },
    })
    const inbox = await loadedInbox([matched])
    vi.mocked(linkInboxItem).mockResolvedValue()
    vi.mocked(rejectInboxItems).mockResolvedValue()

    await inbox.link(matched)
    await inbox.rejectIds(['imp-9'])

    expect(linkInboxItem).toHaveBeenCalledExactlyOnceWith('imp-9', { ledgerTxnId: 'txn-7' })
    expect(rejectInboxItems).toHaveBeenCalledExactlyOnceWith(['imp-9'])
  })

  it('requests the chosen page and size, and the badge counts every new row, not the page', async () => {
    const inbox = await loadedInbox()
    vi.mocked(listInbox).mockResolvedValue(
      inboxPage([ROWS[2]!], { page: 1, totalElements: 16, totalPages: 2 }),
    )

    await inbox.goToPage(1)

    expect(listInbox).toHaveBeenLastCalledWith(1, 15)
    expect(useBankingStore().inboxCount).toBe(16)
    expect(inbox.pagination.value).toEqual({
      page: 1,
      pageSize: 15,
      totalPages: 2,
      totalElements: 16,
    })

    await inbox.changePageSize(50)

    expect(listInbox).toHaveBeenLastCalledWith(0, 50)
  })

  it('keeps the shown page and size when a page fails to load, and clears the error on the next load', async () => {
    const inbox = await loadedInbox()
    vi.mocked(listInbox).mockResolvedValue(
      inboxPage([ROWS[2]!], { page: 1, totalElements: 16, totalPages: 2 }),
    )
    await inbox.goToPage(1)
    vi.mocked(listInbox).mockRejectedValueOnce(httpError('Inbox is down', 503))

    await inbox.changePageSize(50)

    expect(inbox.error.value).toBe('Inbox is down')
    expect(inbox.pagination.value).toMatchObject({ page: 1, pageSize: 15 })
    expect(inbox.items.value.map((item) => item.id)).toEqual(['imp-3'])

    await inbox.goToPage(0)

    expect(inbox.error.value).toBe('')
    expect(inbox.pagination.value).toMatchObject({ page: 0, pageSize: 15 })
  })

  it('keeps the error of another request when a page loads', async () => {
    vi.mocked(listInbox).mockResolvedValue(inboxPage(ROWS, { totalElements: 16, totalPages: 2 }))
    vi.mocked(listAccounts).mockRejectedValue(httpError('Down', 503))
    const inbox = useImportInbox()
    await inbox.init()
    const accountsError = inbox.error.value
    expect(accountsError).not.toBe('')

    await inbox.goToPage(1)

    expect(inbox.error.value).toBe(accountsError)
  })

  it('loads the previous page when a write empties the last one', async () => {
    const inbox = await loadedInbox()
    vi.mocked(listInbox).mockResolvedValue(
      inboxPage([ROWS[2]!], { page: 1, totalElements: 16, totalPages: 2 }),
    )
    await inbox.goToPage(1)
    vi.mocked(rejectInboxItems).mockResolvedValue()
    vi.mocked(listInbox).mockClear()
    vi.mocked(listInbox)
      .mockResolvedValueOnce(inboxPage([], { page: 1, totalElements: 15, totalPages: 1 }))
      .mockResolvedValueOnce(inboxPage(ROWS, { totalElements: 15, totalPages: 1 }))

    await inbox.rejectIds(['imp-3'])

    expect(vi.mocked(listInbox).mock.calls).toEqual([
      [1, 15],
      [0, 15],
    ])
    expect(inbox.items.value.map((item) => item.id)).toEqual(['imp-1', 'imp-2', 'imp-3'])
    expect(inbox.pagination.value.page).toBe(0)
  })
})
