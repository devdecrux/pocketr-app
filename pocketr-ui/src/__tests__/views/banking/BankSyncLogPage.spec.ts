import { expect, it, vi } from 'vitest'
import { deleteSyncLogEntry, listSyncLog } from '@/api/banking'
import type { BankSyncLogEntry } from '@/types/banking'
import BankSyncLogPage from '@/views/banking/BankSyncLogPage.vue'
import {
  alertText,
  buttonIn,
  click,
  dialogByTitle,
  rowWith,
  tableRows,
} from '@/__tests__/support/dom'
import { httpError } from '@/__tests__/support/fixtures'
import { mountRoute } from '@/__tests__/support/mount'

const LIDL: BankSyncLogEntry = {
  id: 'log-1',
  type: 'TXN_NOT_IMPORTED',
  reason: 'INVALID_AMOUNT',
  bankName: 'DSK Bank',
  data: {
    accountName: 'Checking',
    bookingDate: '2026-12-12',
    amount: '-25.005',
    currency: 'EUR',
    description: 'LIDL SOFIA',
    counterparty: 'Lidl Bulgaria',
  },
  createdAt: '2026-12-13T02:00:00Z',
}
const UNKNOWN: BankSyncLogEntry = {
  ...LIDL,
  id: 'log-2',
  type: 'LATER_TYPE',
  reason: 'LATER_REASON',
  bankName: 'N26',
  data: {},
}

function answer(...content: BankSyncLogEntry[]) {
  return { content, page: 0, size: 15, totalElements: content.length, totalPages: 1 }
}

async function deleteLidl() {
  await click(buttonIn(document.body, 'Delete LIDL SOFIA'))
  await click(buttonIn(dialogByTitle('Delete this entry?'), 'Delete'))
}

async function mountPage() {
  const { wrapper } = await mountRoute(BankSyncLogPage, { path: '/banking/sync-log' })
  return wrapper
}

it('lists what the bank sent, also for an entry without data and with an unknown reason', async () => {
  vi.mocked(listSyncLog).mockResolvedValue(answer(LIDL, UNKNOWN))
  const wrapper = await mountPage()

  const lidl = rowWith(wrapper, 'LIDL SOFIA').text()
  for (const text of [
    '12/12/2026',
    'DSK Bank',
    'Checking',
    'Lidl Bulgaria',
    '-25.005 EUR',
    'Logged on 13/12/2026',
  ]) {
    expect(lidl).toContain(text)
  }
  expect(rowWith(wrapper, 'N26').text()).toContain('LATER_REASON')
})

it('deletes an entry once confirmed and reloads, and keeps it with the error when that fails', async () => {
  vi.mocked(listSyncLog).mockResolvedValue(answer(LIDL, UNKNOWN))
  const wrapper = await mountPage()

  vi.mocked(deleteSyncLogEntry).mockRejectedValueOnce(httpError('Not deleted'))
  await deleteLidl()
  expect(alertText(document.body)).toContain('Not deleted')
  expect(tableRows(wrapper)).toHaveLength(2)

  vi.mocked(listSyncLog).mockResolvedValue(answer(UNKNOWN))
  await deleteLidl()
  expect(deleteSyncLogEntry).toHaveBeenLastCalledWith('log-1')
  expect(alertText(document.body)).toBeNull()
  expect(tableRows(wrapper)).toHaveLength(1)
})

it('shows why the log could not be loaded', async () => {
  vi.mocked(listSyncLog).mockRejectedValue(httpError('Server is down'))
  await mountPage()

  expect(alertText(document.body)).toContain('Server is down')
})
