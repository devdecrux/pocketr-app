import { flushPromises } from '@vue/test-utils'
import { h, ref } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { syncNow } from '@/api/banking'
import AppDateField from '@/components/fields/AppDateField.vue'
import BankSyncDialog from '@/views/banking/BankSyncDialog.vue'
import { alertText, buttonIn, click, dialogByTitle, dialogs } from '@/__tests__/support/dom'
import { freezeToday, httpError } from '@/__tests__/support/fixtures'
import { mountInApp } from '@/__tests__/support/mount'

async function openDialog() {
  const dialog = ref<InstanceType<typeof BankSyncDialog> | null>(null)
  const onSynced = vi.fn()
  const wrapper = mountInApp(() => h(BankSyncDialog, { ref: dialog, onSynced }))
  dialog.value!.open()
  await flushPromises()
  const pick = async (field: 'from' | 'to', iso: string) => {
    const [from, to] = wrapper.findAllComponents(AppDateField)
    ;(field === 'from' ? from : to)!.vm.$emit('update:modelValue', iso)
    await flushPromises()
  }
  return { onSynced, pick, root: dialogByTitle('Sync now') }
}

describe('BankSyncDialog', () => {
  beforeEach(() => {
    freezeToday('2026-03-01T00:30:00')
    vi.mocked(syncNow).mockResolvedValue({ failedBanks: [], notImportedCount: 0 })
  })

  it('starts with yesterday only, and sends the chosen days', async () => {
    const { onSynced, root } = await openDialog()

    await click(buttonIn(root, 'Sync'))
    expect(syncNow).toHaveBeenLastCalledWith({ dateFrom: '2026-02-28', dateTo: '2026-02-28' })
    expect(onSynced).toHaveBeenCalledOnce()
    expect(dialogs()).toHaveLength(0)

    const again = await openDialog()
    await again.pick('from', '2025-12-01')
    await again.pick('to', '2025-12-23')
    await click(buttonIn(again.root, 'Sync'))
    expect(syncNow).toHaveBeenLastCalledWith({ dateFrom: '2025-12-01', dateTo: '2025-12-23' })
  })

  it('sends nothing while From is after To', async () => {
    const { pick, root } = await openDialog()

    await pick('from', '2026-03-01')
    root.querySelector('form')!.dispatchEvent(new Event('submit'))
    await flushPromises()

    expect(syncNow).not.toHaveBeenCalled()
  })

  it('stays open naming the banks that failed, and still refreshes the page', async () => {
    vi.mocked(syncNow).mockResolvedValueOnce({
      failedBanks: ['DSK Bank', 'N26'],
      notImportedCount: 0,
    })
    const { onSynced, root } = await openDialog()

    await click(buttonIn(root, 'Sync'))
    expect(alertText(dialogByTitle('Sync now'))).toContain('DSK Bank, N26')
    expect(onSynced).toHaveBeenCalledOnce()
  })

  it('stays open with the number of transactions not imported and a link to them, until the next sync', async () => {
    vi.mocked(syncNow).mockResolvedValueOnce({ failedBanks: ['N26'], notImportedCount: 2 })
    const { root } = await openDialog()

    await click(buttonIn(root, 'Sync'))
    const dialog = dialogByTitle('Sync now')
    expect(alertText(dialog)).toContain('N26')
    expect(dialog.textContent).toContain('2 transactions were not imported.')
    expect(dialog.querySelector('a')?.getAttribute('href')).toBe('/banking/sync-log')

    vi.mocked(syncNow).mockRejectedValueOnce(httpError('Bank is not reachable'))
    await click(buttonIn(root, 'Sync'))
    expect(dialogByTitle('Sync now').textContent).not.toContain('not imported')
  })

  it('ignores a second submit while syncing, and refreshes but stays open when the request fails', async () => {
    let fail: (reason: unknown) => void = () => undefined
    vi.mocked(syncNow).mockReturnValueOnce(new Promise((_, reject) => (fail = reject)))
    const { onSynced, root } = await openDialog()

    const form = root.querySelector('form')!
    form.dispatchEvent(new Event('submit'))
    form.dispatchEvent(new Event('submit'))
    expect(syncNow).toHaveBeenCalledOnce()

    fail(httpError('Bank is not reachable'))
    await flushPromises()
    expect(alertText(dialogByTitle('Sync now'))).toContain('Bank is not reachable')
    expect(onSynced).toHaveBeenCalledOnce()
  })
})
