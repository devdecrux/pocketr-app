import { defineStore } from 'pinia'
import { ref } from 'vue'
import { listInbox } from '@/api/banking'

/** What the shell needs to know about bank sync: how many imports wait in the Inbox, for the sidebar badge. */
export const useBankingStore = defineStore('banking', () => {
  const inboxCount = ref(0)

  async function refresh(): Promise<void> {
    try {
      // One row per page: only the total is wanted.
      inboxCount.value = (await listInbox(0, 1)).totalElements
    } catch {
      // Keeps what is known: the badge is a hint, not a blocker.
    }
  }

  function $reset(): void {
    inboxCount.value = 0
  }

  return { inboxCount, refresh, $reset }
})
