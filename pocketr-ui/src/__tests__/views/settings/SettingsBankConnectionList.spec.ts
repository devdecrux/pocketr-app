import { h } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import type { BankConnection } from '@/types/banking'
import SettingsBankConnectionList from '@/views/settings/SettingsBankConnectionList.vue'
import { click } from '@/__tests__/support/dom'
import { mountInApp } from '@/__tests__/support/mount'

const PAIRED = [{ accountName: 'Checking', currency: 'EUR' }]

function connection(overrides: Partial<BankConnection>): BankConnection {
  return {
    id: 'conn-1',
    provider: 'ENABLE_BANKING',
    bankName: 'Bank',
    bankCountry: 'DE',
    validUntil: '2026-12-31T00:00:00Z',
    expired: false,
    accounts: PAIRED,
    ...overrides,
  }
}

describe('SettingsBankConnectionList', () => {
  it('offers a reconnect for an expired connection and the accounts for any other', async () => {
    const onReconnect = vi.fn()
    const onAccounts = vi.fn()
    const wrapper = mountInApp(() =>
      h(SettingsBankConnectionList, {
        connections: [
          connection({ id: 'healthy' }),
          connection({ id: 'expired', expired: true }),
          connection({ id: 'unpaired', accounts: [] }),
        ],
        loadingId: null,
        disabled: false,
        onReconnect,
        onAccounts,
      }),
    )

    for (const button of wrapper.findAll('button').filter((b) => b.text() !== 'Disconnect')) {
      await click(button.element)
    }

    expect(onReconnect.mock.calls.map(([target]) => target.id)).toEqual(['expired'])
    expect(onAccounts.mock.calls.map(([target]) => target.id)).toEqual(['healthy', 'unpaired'])
  })
})
