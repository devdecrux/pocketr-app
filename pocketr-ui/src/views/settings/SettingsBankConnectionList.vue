<script setup lang="ts">
/** The bank connections of all providers with their expiry, paired accounts and row actions. */
import { useI18n } from 'vue-i18n'
import type { BankConnection } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import { formatTimestampDate } from '@/utils/dates'
import { countryName } from '@/views/banking/bankCountries'
import { useBankProviderLabels } from '@/views/banking/bankProviders'

defineProps<{
  /** `null` when they are not loaded, so the list does not claim there are none. */
  connections: BankConnection[] | null
  /** The connection whose reconnect or account list is being loaded, if any. */
  loadingId: string | null
  disabled: boolean
}>()

const emit = defineEmits<{
  reconnect: [connection: BankConnection]
  accounts: [connection: BankConnection]
  disconnect: [connection: BankConnection]
}>()

const { t, locale } = useI18n()
const { providerName } = useBankProviderLabels()

function accountsLabel(connection: BankConnection): string {
  return connection.accounts.length
    ? connection.accounts
        .map((account) => `${account.accountName} (${account.currency})`)
        .join(', ')
    : t('views.settings.banking.noAccounts')
}
</script>

<template>
  <h4 class="mt-4 text-sm font-semibold text-highlighted">
    {{ t('views.settings.banking.connectionsTitle') }}
  </h4>
  <p v-if="connections?.length === 0" class="mt-2 text-sm text-muted">
    {{ t('views.settings.banking.empty') }}
  </p>

  <ul v-else-if="connections" class="mt-2 grid gap-3">
    <li
      v-for="connection in connections"
      :key="connection.id"
      class="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-default p-3"
    >
      <div class="min-w-0 flex-1">
        <div class="flex flex-wrap items-center gap-2">
          <UIcon :name="APP_ICONS.bank" class="size-5 shrink-0" aria-hidden="true" />
          <span class="truncate text-sm font-medium text-highlighted">
            {{ connection.bankName }}
          </span>
          <span class="text-sm text-muted">
            {{ countryName(connection.bankCountry, locale) }} ·
            {{ providerName(connection.provider) }}
          </span>
          <UBadge
            v-if="connection.expired"
            color="warning"
            variant="soft"
            :label="t('views.settings.banking.expired')"
            class="rounded-full px-2.5 text-(color:--pocketr-warning-fg)"
          />
        </div>
        <p class="mt-1 text-sm text-muted">
          {{
            t(
              connection.expired
                ? 'views.settings.banking.expiredOn'
                : 'views.settings.banking.validUntil',
              { date: formatTimestampDate(connection.validUntil) },
            )
          }}
        </p>
        <p class="mt-0.5 text-sm text-muted">{{ accountsLabel(connection) }}</p>
      </div>
      <div class="flex flex-wrap gap-2 max-lg:w-full">
        <UButton
          v-if="connection.expired"
          size="xl"
          :icon="APP_ICONS.sync"
          :label="t('views.settings.banking.reconnect')"
          :loading="loadingId === connection.id"
          :disabled="disabled"
          class="max-lg:flex-1"
          @click="emit('reconnect', connection)"
        />
        <UButton
          v-else
          size="xl"
          color="neutral"
          variant="outline"
          :icon="APP_ICONS.accounts"
          :label="t('views.settings.banking.accounts')"
          :loading="loadingId === connection.id"
          :disabled="disabled"
          class="max-lg:flex-1"
          @click="emit('accounts', connection)"
        />
        <UButton
          size="xl"
          color="error"
          variant="outline"
          :icon="APP_ICONS.remove"
          :label="t('views.settings.banking.disconnect')"
          :disabled="disabled"
          class="max-lg:flex-1"
          @click="emit('disconnect', connection)"
        />
      </div>
    </li>
  </ul>
</template>
