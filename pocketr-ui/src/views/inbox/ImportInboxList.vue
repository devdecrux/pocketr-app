<script setup lang="ts">
/**
 * The import Inbox rows as the shared responsive list: a table on desktop, expandable rows on the
 * phone. Each imported bank transaction shows its date, bank account and signed amount, a select box
 * and the counter-account and category pickers with Approve and Reject. A row the user may already have
 * entered by hand says so and offers to link it.
 */
import { computed, type Reactive } from 'vue'
import { useI18n } from 'vue-i18n'
import AppSelect from '@/components/fields/AppSelect.vue'
import type { AppSelectOption } from '@/components/fields/selectItems'
import type { useCategoryOptions } from '@/components/fields/useCategoryOptions'
import AppResponsiveList from '@/components/lists/AppResponsiveList.vue'
import AppRowIconButton from '@/components/lists/AppRowIconButton.vue'
import AppRowPanelButton from '@/components/lists/AppRowPanelButton.vue'
import type { AppTableColumn } from '@/components/lists/dataTable'
import { useCurrencyStore } from '@/stores/currency'
import type { InboxItem } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import { formatIsoDate } from '@/utils/dates'
import { formatSignedMoney } from '@/utils/money'
import InboxAccountCell from '@/views/inbox/InboxAccountCell.vue'
import InboxCounterAccountSelect from '@/views/inbox/InboxCounterAccountSelect.vue'
import InboxMatchNotice from '@/views/inbox/InboxMatchNotice.vue'
import type { useImportInbox } from '@/views/inbox/useImportInbox'

const props = defineProps<{
  inbox: Reactive<ReturnType<typeof useImportInbox>>
  /** The user's own accounts; a row's counter-account choice leaves out the row's own account. */
  accountItems: AppSelectOption[]
  /** The `AppSelect` props of the category picker. */
  categoryBind: ReturnType<ReturnType<typeof useCategoryOptions>['categorySelect']>
}>()

const { t } = useI18n()
const currencyStore = useCurrencyStore()

function accountItemsFor(item: InboxItem) {
  return props.accountItems.filter((account) => account.value !== item.accountId)
}

function amountText(item: InboxItem): string {
  return formatSignedMoney(item.amountMinor, item.currency, currencyStore.getMinorUnit)
}

/** Names a row in its accessible labels: its description or, when blank, its date and amount. */
function rowLabel(item: InboxItem): string {
  return item.description.trim() || `${formatIsoDate(item.bookingDate)} ${amountText(item)}`
}

function amountClass(item: InboxItem): string {
  return item.amountMinor < 0 ? 'text-error dark:text-error-400' : 'text-(--pocketr-success-fg)'
}

/** Money in: the bank account receives, so the picked counter-account is the source. */
function isIncoming(item: InboxItem): boolean {
  return item.amountMinor > 0
}

function hasCategory(item: InboxItem): boolean {
  return !props.inbox.isTransferAccount(props.inbox.draftOf(item.id).counterAccountId)
}

function isSelected(item: InboxItem): boolean {
  return props.inbox.selectedIds.includes(item.id)
}

function categoryOf(value: unknown): string | null {
  return value ? String(value) : null
}

// Date, Amount and Actions shrink to their content with tighter padding; Description is fixed and
// cuts long text. From and To swap by the amount's sign: money out goes from the bank account to the
// picked counter-account, money in the other way. So both have the picker's width, as Category has;
// it is capped, so that a long name is cut and the table still fits a 1440px wide window.
const FIT = 'w-px whitespace-nowrap px-2'
const PICKER = 'w-44 max-w-44 px-2'

function cellClasses(width: string, bodyOnly = '') {
  return { th: `h-[50px] ${width}`, td: `h-[63px] ${width} ${bodyOnly}` }
}

const columns = computed<AppTableColumn<InboxItem>[]>(() => [
  { id: 'select', header: '', meta: { class: cellClasses('w-12') } },
  { id: 'date', header: t('common.fields.date'), meta: { class: cellClasses(FIT) } },
  {
    id: 'description',
    accessorKey: 'description',
    header: t('common.fields.description'),
    meta: { class: cellClasses('w-64', 'max-w-64') },
  },
  { id: 'from', header: t('views.inbox.from'), meta: { class: cellClasses(PICKER) } },
  { id: 'to', header: t('views.inbox.to'), meta: { class: cellClasses(PICKER) } },
  {
    id: 'amount',
    header: t('common.fields.amount'),
    meta: { align: 'end', class: cellClasses(FIT) },
  },
  { id: 'category', header: t('common.fields.category'), meta: { class: cellClasses(PICKER) } },
  {
    id: 'actions',
    header: t('common.table.actions'),
    meta: { align: 'center', class: cellClasses(FIT, 'py-0') },
  },
])
</script>

<template>
  <AppResponsiveList
    :rows="inbox.items"
    :columns="columns"
    :row-key="(item: InboxItem) => item.id"
    panel-id-prefix="inbox-item"
    :loading="inbox.isLoading"
    :loading-text="t('views.transactions.loading')"
    :empty-text="t('views.inbox.empty')"
    :pagination="inbox.pagination"
    @update:page="inbox.goToPage($event)"
    @update:page-size="inbox.changePageSize($event)"
  >
    <template #select-header>
      <UCheckbox
        :model-value="inbox.allSelected"
        :aria-label="t('views.inbox.selectAll')"
        @update:model-value="inbox.toggleAll()"
      />
    </template>
    <template #select-cell="{ row }">
      <UCheckbox
        :model-value="isSelected(row.original)"
        :aria-label="t('views.inbox.selectRow', { description: rowLabel(row.original) })"
        @update:model-value="inbox.toggle(row.original.id)"
      />
    </template>
    <template #description-cell="{ row }">
      <p
        class="truncate text-[15px] font-medium text-highlighted"
        :title="row.original.description"
      >
        {{ row.original.description || '—' }}
      </p>
      <InboxMatchNotice
        v-if="row.original.match"
        :match="row.original.match"
        :disabled="inbox.isBusy"
        class="text-[13px] text-muted"
        @link="inbox.link(row.original)"
      />
    </template>
    <template #date-cell="{ row }">
      <span class="text-muted">{{ formatIsoDate(row.original.bookingDate) }}</span>
    </template>
    <template #from-cell="{ row }">
      <InboxAccountCell
        :is-picker="isIncoming(row.original)"
        :account-name="row.original.accountName"
        :model-value="inbox.draftOf(row.original.id).counterAccountId"
        :items="accountItemsFor(row.original)"
        @update:model-value="inbox.setDraft(row.original.id, { counterAccountId: $event })"
      />
    </template>
    <template #amount-cell="{ row }">
      <span class="text-[15px] font-semibold tabular-nums" :class="amountClass(row.original)">
        {{ amountText(row.original) }}
      </span>
    </template>
    <template #to-cell="{ row }">
      <InboxAccountCell
        :is-picker="!isIncoming(row.original)"
        :account-name="row.original.accountName"
        :model-value="inbox.draftOf(row.original.id).counterAccountId"
        :items="accountItemsFor(row.original)"
        @update:model-value="inbox.setDraft(row.original.id, { counterAccountId: $event })"
      />
    </template>
    <template #category-cell="{ row }">
      <AppSelect
        v-if="hasCategory(row.original)"
        v-bind="categoryBind"
        :model-value="inbox.draftOf(row.original.id).categoryTagId"
        :aria-label="t('common.fields.category')"
        @update:model-value="inbox.setDraft(row.original.id, { categoryTagId: categoryOf($event) })"
      />
      <span v-else class="text-muted">—</span>
    </template>
    <template #actions-cell="{ row }">
      <div class="inline-flex items-center justify-center gap-1">
        <AppRowIconButton
          success
          :icon="APP_ICONS.confirm"
          :tooltip="t('views.inbox.approve')"
          :label="t('views.inbox.approveRow', { description: rowLabel(row.original) })"
          :disabled="inbox.isBusy || !inbox.draftOf(row.original.id).counterAccountId"
          @click="inbox.approveOne(row.original.id)"
        />
        <AppRowIconButton
          destructive
          :icon="APP_ICONS.close"
          :tooltip="t('views.inbox.reject')"
          :label="t('views.inbox.rejectRow', { description: rowLabel(row.original) })"
          :disabled="inbox.isBusy"
          @click="inbox.rejectIds([row.original.id])"
        />
      </div>
    </template>
    <template #row="{ item }">
      <span class="min-w-0 flex-1">
        <span class="block truncate text-[15px] font-medium text-highlighted">
          {{ item.description || '—' }}
        </span>
        <span class="block truncate text-[13px] text-muted">
          {{ formatIsoDate(item.bookingDate) }} · {{ item.accountName }}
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
      <UCheckbox
        :model-value="isSelected(item)"
        :label="t('views.inbox.selectRow', { description: rowLabel(item) })"
        @update:model-value="inbox.toggle(item.id)"
      />
      <InboxMatchNotice
        v-if="item.match"
        :match="item.match"
        :disabled="inbox.isBusy"
        class="rounded-lg bg-(--pocketr-icon-bg) px-3 py-2 text-sm"
        @link="inbox.link(item)"
      />
      <InboxCounterAccountSelect
        :model-value="inbox.draftOf(item.id).counterAccountId"
        :items="accountItemsFor(item)"
        @update:model-value="inbox.setDraft(item.id, { counterAccountId: $event })"
      />
      <AppSelect
        v-if="hasCategory(item)"
        v-bind="categoryBind"
        :model-value="inbox.draftOf(item.id).categoryTagId"
        :aria-label="t('common.fields.category')"
        @update:model-value="inbox.setDraft(item.id, { categoryTagId: categoryOf($event) })"
      />
      <AppRowPanelButton
        success
        :icon="APP_ICONS.confirm"
        :label="t('views.inbox.approve')"
        :accessible-label="t('views.inbox.approveRow', { description: rowLabel(item) })"
        :disabled="inbox.isBusy || !inbox.draftOf(item.id).counterAccountId"
        @click="inbox.approveOne(item.id)"
      />
      <AppRowPanelButton
        destructive
        :icon="APP_ICONS.close"
        :label="t('views.inbox.reject')"
        :accessible-label="t('views.inbox.rejectRow', { description: rowLabel(item) })"
        :disabled="inbox.isBusy"
        @click="inbox.rejectIds([item.id])"
      />
    </template>
  </AppResponsiveList>
</template>
