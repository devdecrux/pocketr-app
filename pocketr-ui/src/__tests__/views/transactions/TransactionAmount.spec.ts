import { describe, expect, it } from 'vitest'
import { h } from 'vue'
import TransactionAmount from '@/views/transactions/TransactionAmount.vue'
import { buildSplit, buildTxn } from '@/__tests__/support/fixtures'
import { mountInApp } from '@/__tests__/support/mount'

const render = (txnKind: string) =>
  mountInApp(() => h(TransactionAmount, { txn: buildTxn({ txnKind }) }))

describe('TransactionAmount', () => {
  it('signs spending with a true minus and income with a plus, and shows no sign for transfers', () => {
    expect(render('EXPENSE').text()).toMatch(/^−.*46[.,]80/)
    expect(render('INCOME').text()).toMatch(/^\+.*46[.,]80/)
    expect(render('TRANSFER').text()).not.toMatch(/^[+−-]/)
  })

  it('signs a refund as money in and income paid back as money out', () => {
    const refund = buildTxn({
      txnKind: 'EXPENSE',
      splits: [
        buildSplit({ accountId: 'daily', side: 'DEBIT', accountType: 'ASSET' }),
        buildSplit({ accountId: 'living', side: 'CREDIT', accountType: 'EXPENSE' }),
      ],
    })
    const paidBack = buildTxn({
      txnKind: 'INCOME',
      splits: [
        buildSplit({ accountId: 'daily', side: 'CREDIT', accountType: 'ASSET' }),
        buildSplit({ accountId: 'salary', side: 'DEBIT', accountType: 'INCOME' }),
      ],
    })

    expect(mountInApp(() => h(TransactionAmount, { txn: refund })).text()).toMatch(/^\+.*46[.,]80/)
    expect(mountInApp(() => h(TransactionAmount, { txn: paidBack })).text()).toMatch(/^−.*46[.,]80/)
  })
})
