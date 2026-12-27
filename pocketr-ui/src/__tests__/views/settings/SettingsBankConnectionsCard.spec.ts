import { flushPromises } from '@vue/test-utils'
import { h } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import {
  disconnectConnection,
  listBankAccounts,
  listConnections,
  pairAccounts,
  reconnectConnection,
} from '@/api/banking'
import type { BankConnection } from '@/types/banking'
import SettingsBankConnectionsCard from '@/views/settings/SettingsBankConnectionsCard.vue'
import { alertText, buttonIn, click, dialogByTitle } from '@/__tests__/support/dom'
import { httpError } from '@/__tests__/support/fixtures'
import { mountInApp } from '@/__tests__/support/mount'

describe('SettingsBankConnectionsCard connection actions', () => {
  const EXPIRED: BankConnection = {
    id: 'conn-1',
    provider: 'ENABLE_BANKING',
    bankName: 'Bank',
    bankCountry: 'DE',
    validUntil: '2026-01-01T00:00:00Z',
    expired: true,
    accounts: [],
  }

  async function mountCard(connections = [EXPIRED]): Promise<Element> {
    vi.mocked(listConnections).mockResolvedValue(connections)
    const card = mountInApp(() => h(SettingsBankConnectionsCard)).element.parentElement!
    await flushPromises()
    return card
  }

  async function disconnect(card: Element): Promise<void> {
    await click(buttonIn(card, 'Disconnect'))
    await click(buttonIn(dialogByTitle('Disconnect Bank?'), 'Disconnect'))
  }

  it.each([
    ['disables', 'only expired or unpaired connections', true, true],
    ['enables', 'an active paired connection', false, false],
  ])('%s the sync with %s', async (_, __, expired, disabled) => {
    const accounts = [{ accountName: 'Checking', currency: 'EUR' }]
    const card = await mountCard([
      { ...EXPIRED, expired, accounts },
      { ...EXPIRED, id: 'conn-2', expired: false },
    ])

    expect((buttonIn(card, 'Sync now') as HTMLButtonElement).disabled).toBe(disabled)
  })

  it('offers to share accounts at the bank, but not to save, when it returned none', async () => {
    const card = await mountCard([{ ...EXPIRED, expired: false }])
    vi.mocked(listBankAccounts).mockResolvedValue({
      connectionId: 'conn-1',
      bankName: 'Bank',
      accounts: [],
      takenAccountIds: [],
    })
    await click(buttonIn(card, 'Accounts'))
    // Saving it would end every import.
    const empty = buttonIn(dialogByTitle('Accounts from Bank'), 'Save') as HTMLButtonElement
    expect(empty.disabled).toBe(true)
    expect(pairAccounts).not.toHaveBeenCalled()

    vi.mocked(reconnectConnection).mockResolvedValue({ authUrl: '#bank' })
    await click(buttonIn(dialogByTitle('Accounts from Bank'), 'Share more accounts'))
    expect(reconnectConnection).toHaveBeenCalledExactlyOnceWith('conn-1')
  })

  it('marks an account the bank failed on and keeps its pairing on save', async () => {
    const card = await mountCard([{ ...EXPIRED, expired: false }])
    vi.mocked(listBankAccounts).mockResolvedValue({
      connectionId: 'conn-1',
      bankName: 'Bank',
      accounts: [
        {
          uid: 'uid-1',
          name: 'Blocked',
          currency: 'EUR',
          maskedIdentifier: null,
          accountId: 'acc-1',
          unavailable: true,
        },
      ],
      takenAccountIds: [],
    })

    await click(buttonIn(card, 'Accounts'))
    const dialog = dialogByTitle('Accounts from Bank')
    expect(dialog.textContent).toContain('The bank could not load this account')
    await click(buttonIn(dialog, 'Save'))

    expect(pairAccounts).toHaveBeenCalledExactlyOnceWith('conn-1', {
      accounts: [{ providerAccountUid: 'uid-1', accountId: 'acc-1' }],
    })
  })

  it('offers a reconnect when the access turns out to have ended', async () => {
    const card = await mountCard([{ ...EXPIRED, expired: false }])
    vi.mocked(listBankAccounts).mockRejectedValue(httpError('Access has ended'))
    vi.mocked(listConnections).mockResolvedValue([EXPIRED])

    await click(buttonIn(card, 'Accounts'))

    expect(alertText(card)).toContain('Access has ended')
    expect(buttonIn(card, 'Reconnect')).toBeTruthy()
  })

  it('can reconnect again after the browser restores the page left for the bank', async () => {
    // Only the fragment changes, because jsdom cannot leave the page.
    vi.mocked(reconnectConnection).mockResolvedValue({ authUrl: '#bank' })
    const card = await mountCard()

    await click(buttonIn(card, 'Reconnect'))
    await click(buttonIn(card, 'Reconnect'))
    expect(reconnectConnection).toHaveBeenCalledOnce()

    window.dispatchEvent(new PageTransitionEvent('pageshow', { persisted: true }))
    await flushPromises()
    await click(buttonIn(card, 'Reconnect'))
    expect(reconnectConnection).toHaveBeenCalledTimes(2)
  })

  it('replaces an older card error with the disconnect failure, then with a failed reload', async () => {
    vi.mocked(reconnectConnection).mockRejectedValue(httpError('Reconnect refused'))
    vi.mocked(disconnectConnection).mockRejectedValueOnce(httpError('Disconnect refused'))
    const card = await mountCard()

    await click(buttonIn(card, 'Reconnect'))
    expect(alertText(card)).toContain('Reconnect refused')

    await disconnect(card)
    expect(alertText(card)).toContain('Disconnect refused')

    vi.mocked(disconnectConnection).mockResolvedValueOnce(undefined)
    vi.mocked(listConnections).mockRejectedValueOnce(httpError('Reload failed'))
    await disconnect(card)
    expect(alertText(card)).toContain('Reload failed')
  })
})
