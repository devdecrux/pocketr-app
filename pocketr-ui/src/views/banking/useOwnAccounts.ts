import { ref } from 'vue'
import { listAccounts } from '@/api/accounts'
import type { Account } from '@/types/ledger'

/**
 * The signed-in user's own active accounts, whatever the view mode: bank imports and bank accounts
 * always belong to the user, never to a household. EQUITY accounts are system-managed and left out.
 */
export function useOwnAccounts() {
  const accounts = ref<Account[]>([])

  async function load(): Promise<void> {
    const own = await listAccounts({ mode: 'INDIVIDUAL' })
    accounts.value = own.filter(
      (account) => account.status === 'ACTIVE' && account.type !== 'EQUITY',
    )
  }

  return { accounts, load }
}
