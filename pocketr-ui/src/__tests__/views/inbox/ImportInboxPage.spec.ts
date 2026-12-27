import { expect, it, vi } from 'vitest'
import { listInbox, rejectInboxItems } from '@/api/banking'
import type { InboxItem } from '@/types/banking'
import ImportInboxPage from '@/views/inbox/ImportInboxPage.vue'
import { buttonIn, click, dialogByTitle } from '@/__tests__/support/dom'
import { mountRoute } from '@/__tests__/support/mount'

const ROWS: InboxItem[] = ['LIDL', 'BILLA', 'SHELL'].map((description) => ({
  id: `imp-${description}`,
  accountId: 'bank-eur',
  accountName: 'DSK Current',
  bookingDate: '2026-11-12',
  amountMinor: -4250,
  currency: 'EUR',
  description,
  match: null,
}))

it('rejects the selected rows only after the user confirms', async () => {
  vi.mocked(listInbox).mockResolvedValue({
    content: ROWS,
    page: 0,
    size: 15,
    totalElements: 3,
    totalPages: 1,
  })
  await mountRoute(ImportInboxPage, { path: '/inbox' })
  await click(buttonIn(document.body, 'Select LIDL'))
  await click(buttonIn(document.body, 'Select SHELL'))

  await click(buttonIn(document.body, 'Reject 2'))
  expect(rejectInboxItems).not.toHaveBeenCalled()

  await click(buttonIn(dialogByTitle('Reject 2 transactions?'), 'Reject 2'))
  expect(rejectInboxItems).toHaveBeenCalledExactlyOnceWith({ ids: ['imp-LIDL', 'imp-SHELL'] })
})
