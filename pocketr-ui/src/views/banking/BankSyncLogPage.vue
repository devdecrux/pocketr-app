<script setup lang="ts">
/**
 * The sync log: an audit record of the bank transactions that could not be imported, with what the bank
 * sent about them. Every sync that fails on a transaction adds an entry, so it can be listed more than once.
 */
import { computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { deleteSyncLogEntry, listSyncLog } from '@/api/banking'
import { resolveErrorMessage } from '@/api/errors'
import FormMessage from '@/components/fields/FormMessage.vue'
import AppResponsiveList from '@/components/lists/AppResponsiveList.vue'
import AppRowIconButton from '@/components/lists/AppRowIconButton.vue'
import AppRowPanelButton from '@/components/lists/AppRowPanelButton.vue'
import type { AppTableColumn } from '@/components/lists/dataTable'
import { usePagedList } from '@/components/lists/usePagedList'
import AppConfirmDialog from '@/components/overlays/AppConfirmDialog.vue'
import { useTargetAction } from '@/components/overlays/useTargetAction'
import AppPageHeading from '@/components/page/AppPageHeading.vue'
import AppContent from '@/layout/AppContent.vue'
import { useCurrencyStore } from '@/stores/currency'
import { PAGE_STACK_CLASS } from '@/styles/page'
import type { BankSyncLogEntry } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import { formatIsoDate, formatTimestampDate } from '@/utils/dates'
import { formatDecimalMoney } from '@/utils/money'

const { t, te } = useI18n()
const currencyStore = useCurrencyStore()
const { items, pagination, isLoading, loadError, load, goToPage, changePageSize } = usePagedList(
  listSyncLog,
  'errors.banking.loadSyncLog',
)
onMounted(() => Promise.all([load(), currencyStore.load()]))

const {
  isOpen: isDeleteOpen,
  label: deleteName,
  error: deleteError,
  busyId: deletingId,
  open: requestDelete,
  run: confirmDelete,
} = useTargetAction<BankSyncLogEntry>({
  labelOf: entryName,
  perform: (entry) => deleteSyncLogEntry(entry.id),
  afterClose: async () => {
    await load()
  },
  errorMessage: (caught) => resolveErrorMessage(caught, t('errors.banking.deleteSyncLogEntry')),
})

function dateText({ data }: BankSyncLogEntry): string {
  const date = data.bookingDate ?? data.valueDate
  return date ? formatIsoDate(date) : '—'
}

function amountText({ data }: BankSyncLogEntry): string {
  return data.amount
    ? formatDecimalMoney(data.amount, data.currency, currencyStore.currencies)
    : '—'
}

function amountClass({ data }: BankSyncLogEntry): string {
  if (!data.amount) return 'text-muted'
  return data.amount.startsWith('-')
    ? 'text-error dark:text-error-400'
    : 'text-(--pocketr-success-fg)'
}

/** A reason this version does not know is shown as its code. */
function reasonText({ reason }: BankSyncLogEntry): string {
  const key = `views.banking.syncLog.reasons.${reason}`
  return te(key) ? t(key) : reason
}

function entryName(entry: BankSyncLogEntry): string {
  return entry.data.description ?? `${dateText(entry)} ${amountText(entry)}`
}

function deleteLabel(entry: BankSyncLogEntry): string {
  return t('views.banking.syncLog.deleteRow', { description: entryName(entry) })
}

function loggedText({ createdAt }: BankSyncLogEntry): string {
  return t('views.banking.syncLog.loggedOn', { date: formatTimestampDate(createdAt) })
}

// The tight padding and the cut texts keep the Delete button in view on a 1024px wide window.
const FIT = { class: { th: 'w-px px-2 whitespace-nowrap', td: 'w-px px-2 whitespace-nowrap' } }
const TEXT = { class: { th: 'px-2', td: 'max-w-40 px-2 xl:max-w-72' } }

const columns = computed<AppTableColumn<BankSyncLogEntry>[]>(() => [
  { id: 'date', header: t('common.fields.date'), meta: FIT },
  { id: 'bank', header: t('views.banking.syncLog.bankAccount'), meta: TEXT },
  { id: 'description', header: t('common.fields.description'), meta: TEXT },
  { id: 'amount', header: t('common.fields.amount'), meta: { ...FIT, align: 'end' } },
  { id: 'reason', header: t('views.banking.syncLog.reason'), meta: TEXT },
  { id: 'actions', header: t('common.table.actions'), meta: { ...FIT, align: 'center' } },
])
</script>

<template>
  <AppContent :title="t('views.banking.syncLog.title')">
    <div :class="PAGE_STACK_CLASS">
      <AppPageHeading
        :title="t('views.banking.syncLog.title')"
        :subtitle="t('views.banking.syncLog.subtitle')"
      />

      <FormMessage
        v-if="deleteError || loadError"
        tone="error"
        :message="deleteError || loadError"
      />

      <AppResponsiveList
        :rows="items"
        :columns="columns"
        :row-key="(entry: BankSyncLogEntry) => entry.id"
        panel-id-prefix="sync-log-entry"
        :loading="isLoading"
        :loading-text="t('common.feedback.loading')"
        :empty-text="t('views.banking.syncLog.empty')"
        :pagination="pagination"
        @update:page="goToPage"
        @update:page-size="changePageSize"
      >
        <template #date-cell="{ row }">
          <span class="text-muted">{{ dateText(row.original) }}</span>
        </template>
        <template #bank-cell="{ row }">
          <p class="truncate text-default">{{ row.original.bankName }}</p>
          <p class="truncate text-[13px] text-muted">{{ row.original.data.accountName ?? '—' }}</p>
        </template>
        <template #description-cell="{ row }">
          <p
            class="truncate text-[15px] font-medium text-highlighted"
            :title="row.original.data.description"
          >
            {{ row.original.data.description ?? '—' }}
          </p>
          <p class="truncate text-[13px] text-muted">{{ row.original.data.counterparty ?? '—' }}</p>
        </template>
        <template #amount-cell="{ row }">
          <span class="text-[15px] font-semibold tabular-nums" :class="amountClass(row.original)">
            {{ amountText(row.original) }}
          </span>
        </template>
        <template #reason-cell="{ row }">
          <p class="whitespace-normal">{{ reasonText(row.original) }}</p>
          <p class="truncate text-[13px] text-muted">{{ loggedText(row.original) }}</p>
        </template>
        <template #actions-cell="{ row }">
          <AppRowIconButton
            destructive
            :icon="APP_ICONS.remove"
            :tooltip="t('common.actions.delete')"
            :label="deleteLabel(row.original)"
            :disabled="deletingId !== null"
            @click="requestDelete(row.original)"
          />
        </template>

        <template #row="{ item }">
          <span class="min-w-0 flex-1">
            <span class="block truncate text-[15px] font-medium text-highlighted">
              {{ item.data.description ?? '—' }}
            </span>
            <span class="block truncate text-[13px] text-muted">
              {{ dateText(item) }} · {{ reasonText(item) }}
            </span>
          </span>
          <span
            class="shrink-0 text-[15px] font-semibold whitespace-nowrap tabular-nums"
            :class="amountClass(item)"
          >
            {{ amountText(item) }}
          </span>
        </template>
        <template #details="{ item }">
          <div class="text-sm text-muted">
            <p>{{ item.bankName }} · {{ item.data.accountName ?? '—' }}</p>
            <p>{{ item.data.description ?? '—' }} · {{ item.data.counterparty ?? '—' }}</p>
            <p>{{ reasonText(item) }} · {{ loggedText(item) }}</p>
          </div>
          <AppRowPanelButton
            destructive
            :icon="APP_ICONS.remove"
            :label="t('common.actions.delete')"
            :accessible-label="deleteLabel(item)"
            :disabled="deletingId !== null"
            @click="requestDelete(item)"
          />
        </template>
      </AppResponsiveList>
    </div>

    <AppConfirmDialog
      v-model:open="isDeleteOpen"
      :title="t('views.banking.syncLog.deleteTitle')"
      :description="t('views.banking.syncLog.deleteDescription', { name: deleteName })"
      :confirm-label="t('common.actions.delete')"
      :loading="deletingId !== null"
      @confirm="confirmDelete()"
    />
  </AppContent>
</template>
