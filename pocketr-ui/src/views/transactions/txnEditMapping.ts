import type { CreateTxnRequest, LedgerSplit, LedgerTxn, SplitSide } from '@/types/ledger'
import { isReversedTxn } from '@/utils/txnAccounts'
import type { TxnTab } from '@/views/transactions/useTransactionDraft'

/** Field values of one tab, ready to be assigned to the matching draft field set. */
export type TxnPrefill =
  | {
      tab: 'expense'
      date: string
      payFrom: string
      account: string
      amount: number
      category: string | null
      description: string
    }
  | {
      tab: 'income'
      date: string
      deposit: string
      account: string
      amount: number
      description: string
    }
  | { tab: 'transfer'; date: string; from: string; to: string; amount: number; description: string }
  | {
      tab: 'debt-payment'
      date: string
      payFrom: string
      liabilityAccount: string
      amount: number
      description: string
    }

/** The transaction kinds the form can create, and so edit, with the tab of each. */
const KIND_TABS: Record<string, TxnTab> = {
  EXPENSE: 'expense',
  INCOME: 'income',
  TRANSFER: 'transfer',
  DEBT_PAYMENT: 'debt-payment',
}

const OPPOSITE_SIDE: Record<SplitSide, SplitSide> = { CREDIT: 'DEBIT', DEBIT: 'CREDIT' }

interface TxnSides {
  credit: LedgerSplit
  debit: LedgerSplit
}

/**
 * The single credit and debit split the form builds; anything else does not fit a tab. A refund or
 * income paid back has them swapped, so that each account lands in its usual field.
 */
function twoSides(txn: LedgerTxn): TxnSides | null {
  if (txn.splits.length !== 2) return null
  const credit = txn.splits.filter((split) => split.side === 'CREDIT')
  const debit = txn.splits.filter((split) => split.side === 'DEBIT')
  if (credit.length !== 1 || debit.length !== 1) return null
  return isReversedTxn(txn)
    ? { credit: debit[0]!, debit: credit[0]! }
    : { credit: credit[0]!, debit: debit[0]! }
}

/**
 * The amount of the form is in the transaction currency. Split amounts are in their account's
 * currency, so the split whose account has the transaction currency carries it.
 */
function txnAmount({ credit, debit }: TxnSides, currency: string): number {
  return (debit.accountCurrency === currency ? debit : credit).amountMinor
}

/** Whether the edit form can represent `txn`: a form-created kind with one credit and one debit. */
export function isTxnEditable(txn: LedgerTxn): boolean {
  return txn.txnKind in KIND_TABS && twoSides(txn) !== null
}

/**
 * Keeps what the form cannot show of the edited `txn`: the direction of a refund or income paid
 * back, and a category the Inbox put on a kind whose tab has no category field.
 */
export function keepFromOriginal(request: CreateTxnRequest, txn: LedgerTxn): CreateTxnRequest {
  const reversed = isReversedTxn(txn)
  return {
    ...request,
    splits: request.splits.map((split) => {
      const side = reversed ? OPPOSITE_SIDE[split.side] : split.side
      const original = txn.splits.find((candidate) => candidate.side === side)
      return { categoryTagId: original?.categoryTagId, ...split, side }
    }),
  }
}

/**
 * The inverse of the `txnStrategies` request builders: the tab and field values that rebuild the
 * request `txn` was created from, or `null` when the form cannot represent it.
 */
export function prefillFromTxn(txn: LedgerTxn): TxnPrefill | null {
  const tab = KIND_TABS[txn.txnKind]
  const sides = twoSides(txn)
  if (!tab || !sides) return null

  const { credit, debit } = sides
  const common = {
    date: txn.txnDate,
    amount: txnAmount(sides, txn.currency),
    description: txn.description,
  }
  switch (tab) {
    case 'expense':
      return {
        tab,
        ...common,
        payFrom: credit.accountId,
        account: debit.accountId,
        category: debit.categoryTagId ?? null,
      }
    case 'income':
      return { tab, ...common, deposit: debit.accountId, account: credit.accountId }
    case 'transfer':
      return { tab, ...common, from: credit.accountId, to: debit.accountId }
    default:
      return { tab, ...common, payFrom: credit.accountId, liabilityAccount: debit.accountId }
  }
}
