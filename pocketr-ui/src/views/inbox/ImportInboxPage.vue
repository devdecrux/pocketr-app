<script setup lang="ts">
/**
 * The import Inbox: bank transactions waiting for the user, listed in the shared responsive table.
 * Each row gets a counter-account and an optional category and is posted to the ledger, linked to an entry made by hand,
 * or rejected (deleted; a later sync of its day brings it back). Many rows can be selected and given one counter-account and
 * category together.
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import AppSelect from '@/components/fields/AppSelect.vue'
import FormMessage from '@/components/fields/FormMessage.vue'
import { useCategoryOptions } from '@/components/fields/useCategoryOptions'
import AppConfirmDialog from '@/components/overlays/AppConfirmDialog.vue'
import AppPageHeading from '@/components/page/AppPageHeading.vue'
import AppContent from '@/layout/AppContent.vue'
import { PAGE_STACK_CLASS } from '@/styles/page'
import { useIsDesktop } from '@/utils/useIsDesktop'
import ImportInboxList from '@/views/inbox/ImportInboxList.vue'
import InboxCounterAccountSelect from '@/views/inbox/InboxCounterAccountSelect.vue'
import { useImportInbox } from '@/views/inbox/useImportInbox'

const { t } = useI18n()
const { categorySelect } = useCategoryOptions()
const isDesktop = useIsDesktop()
// Reactive, so the template reads the refs of the composable without `.value`.
const inbox = reactive(useImportInbox())

onMounted(() => inbox.init())

const categoryBind = computed(() => categorySelect(t('views.transactions.formHints.noCategory')))

const accountItems = computed(() =>
  inbox.accounts.map((account) => ({
    value: account.id,
    label: account.name,
    trailing: account.currency,
  })),
)

const selectedCount = computed(() => inbox.selectedIds.length)

const isRejectOpen = ref(false)
// The selection when the dialog opened: a reload meanwhile must not change what the user confirms.
const idsToReject = ref<string[]>([])

function requestReject(): void {
  idsToReject.value = [...inbox.selectedIds]
  isRejectOpen.value = true
}

// A failure closes the dialog too: the page shows the error.
async function confirmReject(): Promise<void> {
  await inbox.rejectIds(idsToReject.value)
  isRejectOpen.value = false
}
</script>

<template>
  <AppContent :title="t('views.inbox.title')">
    <div :class="PAGE_STACK_CLASS">
      <AppPageHeading :title="t('views.inbox.title')" :subtitle="t('views.inbox.subtitle')" />

      <FormMessage v-if="inbox.error" tone="error" :message="inbox.error" />

      <div
        v-if="selectedCount"
        class="flex flex-col gap-2 rounded-lg border border-default bg-(--pocketr-icon-bg) p-3 lg:flex-row lg:flex-wrap lg:items-center"
      >
        <span class="text-sm font-medium text-highlighted">
          {{ t('views.inbox.selectedCount', { count: selectedCount }) }}
        </span>
        <InboxCounterAccountSelect
          :model-value="inbox.bulkDraft.counterAccountId"
          :items="accountItems"
          class="lg:w-56"
          @update:model-value="inbox.setBulkDraft({ counterAccountId: $event })"
        />
        <AppSelect
          v-if="!inbox.isTransferAccount(inbox.bulkDraft.counterAccountId)"
          v-bind="categoryBind"
          :model-value="inbox.bulkDraft.categoryTagId"
          :aria-label="t('common.fields.category')"
          class="lg:w-56"
          @update:model-value="
            inbox.setBulkDraft({ categoryTagId: $event ? String($event) : null })
          "
        />
        <UButton
          size="lg"
          color="success"
          :label="t('views.inbox.approveSelected', { count: inbox.approvableCount })"
          :disabled="inbox.isBusy || inbox.approvableCount === 0"
          @click="inbox.approveSelected()"
        />
        <UButton
          size="lg"
          color="neutral"
          variant="outline"
          :label="t('views.inbox.rejectSelected', { count: selectedCount })"
          :disabled="inbox.isBusy"
          @click="requestReject()"
        />
      </div>

      <!-- Below `lg` the table header's checkbox is gone, so "Select all" sits under the subtitle. -->
      <UCheckbox
        v-if="!isDesktop && inbox.items.length"
        :model-value="inbox.allSelected"
        :label="t('views.inbox.selectAll')"
        @update:model-value="inbox.toggleAll()"
      />

      <ImportInboxList :inbox="inbox" :account-items="accountItems" :category-bind="categoryBind" />
    </div>

    <AppConfirmDialog
      v-model:open="isRejectOpen"
      :title="t('views.inbox.rejectConfirmTitle', idsToReject.length)"
      :description="t('views.inbox.rejectConfirmDescription')"
      :confirm-label="t('views.inbox.rejectSelected', { count: idsToReject.length })"
      :loading="inbox.isBusy"
      @confirm="confirmReject()"
    />
  </AppContent>
</template>
