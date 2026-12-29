<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import FormMessage from '@/components/fields/FormMessage.vue'
import AppDataTable from '@/components/lists/AppDataTable.vue'
import AppRowIconButton from '@/components/lists/AppRowIconButton.vue'
import type { AppTableColumn, AppTablePagination } from '@/components/lists/dataTable'
import { CARD_DESCRIPTION_CLASS, CARD_TITLE_CLASS, CARD_UI } from '@/styles/card'
import { translate } from '@/i18n/translate'
import { useAccountStore } from '@/stores/account'
import { useAuthStore } from '@/stores/auth'
import { useHouseholdStore } from '@/stores/household'
import type { Account } from '@/types/ledger'
import { getAccountAppearance } from '@/utils/appearance/accountAppearance'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import { useCurrentHousehold } from './useCurrentHousehold'

const props = defineProps<{ loaded: boolean; loadError: string }>()

const { t } = useI18n()
const householdStore = useHouseholdStore()
const accountStore = useAccountStore()
const authStore = useAuthStore()
const { householdId } = useCurrentHousehold()

const sharedAccountIds = computed(
  () => new Set(householdStore.sharedAccounts.map((share) => share.accountId)),
)

function isAccountShared(accountId: string): boolean {
  return sharedAccountIds.value.has(accountId)
}

// Own accounts by type, excluding equity; archived ones only while still shared so they can be unshared.
// None until loaded: the account store may be filled before the shares are known.
const myAccounts = computed(() => {
  const userId = authStore.user?.id
  if (!props.loaded || userId == null) return []
  return accountStore.accounts
    .filter(
      (account) =>
        account.ownerUserId === userId &&
        account.type !== 'EQUITY' &&
        (account.status === 'ACTIVE' || isAccountShared(account.id)),
    )
    .sort((a, b) => a.type.localeCompare(b.type))
})

const PAGE_SIZE = 5
const page = ref(0)
const pagination = computed<AppTablePagination>(() => {
  const totalElements = myAccounts.value.length
  const totalPages = Math.ceil(totalElements / PAGE_SIZE)
  // Unsharing an archived account can empty the last page.
  const lastPage = Math.max(totalPages - 1, 0)
  return {
    page: Math.min(page.value, lastPage),
    pageSize: PAGE_SIZE,
    totalPages,
    totalElements,
  }
})

const pageAccounts = computed(() => {
  const start = pagination.value.page * PAGE_SIZE
  return myAccounts.value.slice(start, start + PAGE_SIZE)
})

const columns = computed<AppTableColumn<Account>[]>(() => [
  {
    id: 'name',
    header: t('common.fields.account'),
    meta: { class: { td: 'w-full max-w-0' } },
  },
  {
    id: 'actions',
    header: t('common.table.actions'),
    meta: { align: 'center', class: { td: 'py-1' } },
  },
])

const accountsHeading = ref<HTMLElement | null>(null)
const sharingAccountId = ref<string | null>(null)
const shareError = ref('')

function shareButtonId(accountId: string): string {
  return `household-share-${accountId}`
}

async function toggleShareAccount(account: Account): Promise<void> {
  if (sharingAccountId.value === account.id) return

  const wasShared = isAccountShared(account.id)
  shareError.value = ''
  sharingAccountId.value = account.id
  try {
    const success = wasShared
      ? await householdStore.unshareAccount(householdId.value, account.id)
      : await householdStore.shareAccount(householdId.value, account.id)
    if (!success) {
      shareError.value =
        householdStore.error ??
        translate(wasShared ? 'errors.households.unshareAccount' : 'errors.households.shareAccount')
    }
  } finally {
    sharingAccountId.value = null
  }

  // An unshared archived account leaves the list, so its button can no longer take focus back.
  await nextTick()
  const button = document.getElementById(shareButtonId(account.id))
  if (button) {
    button.focus()
  } else {
    accountsHeading.value?.focus()
  }
}
</script>

<template>
  <UCard :ui="CARD_UI">
    <h3 ref="accountsHeading" tabindex="-1" :class="[CARD_TITLE_CLASS, 'outline-none']">
      {{ t('views.accounts.title') }}
    </h3>
    <p :class="CARD_DESCRIPTION_CLASS">
      {{ t('views.householdSettings.accounts.description') }}
    </p>

    <FormMessage v-if="shareError" tone="error" :message="shareError" class="mt-3" />
    <FormMessage
      v-if="accountStore.error || loadError"
      tone="error"
      :message="accountStore.error || loadError"
      class="mt-3"
    />
    <AppDataTable
      v-else
      :data="pageAccounts"
      :columns="columns"
      :get-row-id="(account: Account) => account.id"
      :loading="!loaded"
      :empty-text="t('views.householdSettings.accounts.emptyMine')"
      :pagination="pagination"
      :page-size-options="[]"
      class="mt-3"
      @update:page="page = $event"
    >
      <template #loading>{{ t('views.accounts.loading') }}</template>
      <template #name-cell="{ row: { original: account } }">
        <div class="flex min-w-0 items-center gap-3">
          <UIcon
            :name="getAccountAppearance(account.type).icon"
            class="size-6 shrink-0 text-highlighted"
            aria-hidden="true"
          />
          <div class="min-w-0">
            <p class="flex min-w-0 items-center gap-2">
              <span class="truncate font-medium text-highlighted">{{ account.name }}</span>
              <UBadge
                v-if="account.status === 'ARCHIVED'"
                color="neutral"
                variant="outline"
                size="sm"
                :label="t('common.states.archived')"
                class="shrink-0 rounded-full"
              />
            </p>
            <p class="truncate text-xs text-muted">
              <span :class="getAccountAppearance(account.type).textClass">
                {{ t(`display.accountTypes.${account.type}`) }}
              </span>
              · {{ account.currency }}
            </p>
          </div>
        </div>
      </template>
      <template #actions-cell="{ row: { original: account } }">
        <AppRowIconButton
          :id="shareButtonId(account.id)"
          :icon="APP_ICONS.share"
          :success="isAccountShared(account.id)"
          :muted="!isAccountShared(account.id)"
          :tooltip="
            isAccountShared(account.id) ? t('common.actions.unshare') : t('common.actions.share')
          "
          :label="
            t(
              isAccountShared(account.id)
                ? 'views.householdSettings.accounts.unshareAction'
                : 'views.householdSettings.accounts.shareAction',
              { name: account.name },
            )
          "
          :loading="sharingAccountId === account.id"
          :class="isAccountShared(account.id) && 'bg-success/10'"
          @click="toggleShareAccount(account)"
        />
      </template>
    </AppDataTable>
  </UCard>
</template>
