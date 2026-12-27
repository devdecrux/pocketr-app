import { ref, shallowRef } from 'vue'
import { resolveErrorMessage } from '@/api/errors'
import type { AppTablePagination } from '@/components/lists/dataTable'
import { translate } from '@/i18n/translate'
import type { PagedResponse } from '@/types/ledger'

/**
 * Rows of a server-side paged list, one page at a time. A failed load keeps the rows on screen and
 * sets `loadError`. `onLoaded` runs after each page that is shown.
 */
export function usePagedList<T>(
  fetchPage: (page: number, pageSize: number) => Promise<PagedResponse<T>>,
  errorKey: string,
  onLoaded?: (loaded: PagedResponse<T>) => void,
) {
  const items = shallowRef<T[]>([])
  // Describes the rows on screen: only a successful load changes it.
  const pagination = ref<AppTablePagination>({
    page: 0,
    pageSize: 15,
    totalPages: 0,
    totalElements: 0,
  })
  const isLoading = ref(true)
  const loadError = ref('')

  // Only the newest request may change the list: a slow answer for an earlier page or size is dropped.
  let latestLoad = 0

  /** Loads a page, by default the current one. Returns false when the request failed. */
  async function load(
    page = pagination.value.page,
    pageSize = pagination.value.pageSize,
  ): Promise<boolean> {
    const request = ++latestLoad
    isLoading.value = true
    loadError.value = ''
    try {
      let loaded = await fetchPage(page, pageSize)
      if (request !== latestLoad) return true
      // A write may have emptied the last page: show the new last page instead.
      if (page > 0 && page >= loaded.totalPages) {
        page = Math.max(loaded.totalPages - 1, 0)
        loaded = await fetchPage(page, pageSize)
        if (request !== latestLoad) return true
      }
      items.value = loaded.content
      const { totalPages, totalElements } = loaded
      pagination.value = { page, pageSize, totalPages, totalElements }
      onLoaded?.(loaded)
      return true
    } catch (caught: unknown) {
      if (request !== latestLoad) return true
      loadError.value = resolveErrorMessage(caught, translate(errorKey))
      return false
    } finally {
      if (request === latestLoad) isLoading.value = false
    }
  }

  const goToPage = (page: number) => load(page)
  const changePageSize = (pageSize: number) => load(0, pageSize)

  return { items, pagination, isLoading, loadError, load, goToPage, changePageSize }
}
