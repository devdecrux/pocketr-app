<script setup lang="ts">
/**
 * Bank sync of the signed-in user, whatever the bank data provider: loads the providers and the
 * connections, and owns the dialogs and the actions Connect, Reconnect, Accounts, Disconnect and Sync now. The
 * two lists only show their rows. Connect and Sync now wait for at least one provider to be set up.
 */
import { useEventListener } from '@vueuse/core'
import type { Component } from 'vue'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  disconnectConnection,
  listBankAccounts,
  listConnections,
  listProviders,
  reconnectConnection,
} from '@/api/banking'
import { resolveErrorMessage } from '@/api/errors'
import FormMessage from '@/components/fields/FormMessage.vue'
import AppConfirmDialog from '@/components/overlays/AppConfirmDialog.vue'
import { useTargetAction } from '@/components/overlays/useTargetAction'
import { useBankingStore } from '@/stores/banking'
import { CARD_DESCRIPTION_CLASS, CARD_TITLE_CLASS, NARROW_CARD_UI } from '@/styles/card'
import type { BankAccountChoices, BankConnection, BankProvider } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import BankAccountPairingDialog from '@/views/banking/BankAccountPairingDialog.vue'
import BankConnectDialog from '@/views/banking/BankConnectDialog.vue'
import { configuredProviderIds, ENABLE_BANKING } from '@/views/banking/bankProviders'
import BankSyncDialog from '@/views/banking/BankSyncDialog.vue'
import EnableBankingSetupDialog from '@/views/settings/EnableBankingSetupDialog.vue'
import SettingsBankConnectionList from '@/views/settings/SettingsBankConnectionList.vue'
import SettingsBankProviderList from '@/views/settings/SettingsBankProviderList.vue'

/** The setup dialog of each provider; a new provider adds its entry here. */
const SETUP_DIALOGS: Record<string, Component> = { [ENABLE_BANKING]: EnableBankingSetupDialog }

const { t } = useI18n()
const bankingStore = useBankingStore()

// `null` until the providers have loaded, so the hint does not flash.
const providers = ref<BankProvider[] | null>(null)
// `null` until they have loaded and after a failed load.
const connections = ref<BankConnection[] | null>(null)
const error = ref('')
const loadingId = ref<string | null>(null)
const connectDialog = ref<InstanceType<typeof BankConnectDialog> | null>(null)
const syncDialog = ref<InstanceType<typeof BankSyncDialog> | null>(null)
const accountChoices = ref<BankAccountChoices | null>(null)
const isAccountsOpen = ref(false)
// The dialog stays mounted for its provider after closing, so it can animate out.
const setupProviderId = ref<string | null>(null)
const isSetupOpen = ref(false)

const setupProvider = computed(
  () => providers.value?.find((provider) => provider.provider === setupProviderId.value) ?? null,
)
const setupDialog = computed(() =>
  setupProviderId.value ? (SETUP_DIALOGS[setupProviderId.value] ?? null) : null,
)
const hasConfiguredProvider = computed(
  () => configuredProviderIds(providers.value ?? []).length > 0,
)
// A sync skips expired and unpaired connections, and would report success without contacting a bank.
const canSync = computed(
  () =>
    connections.value?.some(({ expired, accounts }) => !expired && accounts.length > 0) ?? false,
)
const isBusy = computed(() => loadingId.value !== null || disconnectingId.value !== null)

async function loadProviders(): Promise<void> {
  try {
    providers.value = await listProviders()
  } catch (caught: unknown) {
    error.value = resolveErrorMessage(caught, t('errors.banking.loadProviders'))
  }
}

async function loadConnections(): Promise<void> {
  try {
    connections.value = await listConnections()
  } catch (caught: unknown) {
    connections.value = null
    error.value = resolveErrorMessage(caught, t('errors.banking.load'))
  }
}

// Also runs after a setup change: removing the setup deletes the provider's connections.
async function load(): Promise<void> {
  error.value = ''
  await Promise.all([loadProviders(), loadConnections()])
}

function openSetup(provider: BankProvider): void {
  if (!SETUP_DIALOGS[provider.provider]) return
  setupProviderId.value = provider.provider
  isSetupOpen.value = true
}

onMounted(load)

const {
  isOpen: isDisconnectOpen,
  label: disconnectName,
  busyId: disconnectingId,
  open: requestDisconnect,
  run: confirmDisconnect,
} = useTargetAction<BankConnection>({
  labelOf: (connection) => connection.bankName,
  perform: (connection) => disconnectConnection(connection.id),
  afterClose: loadConnections,
  errorMessage: (caught) => resolveErrorMessage(caught, t('errors.banking.disconnect')),
  error,
})

async function reconnect(connectionId: string): Promise<void> {
  if (isBusy.value) return
  error.value = ''
  loadingId.value = connectionId
  try {
    const { authUrl } = await reconnectConnection(connectionId)
    window.location.assign(authUrl)
  } catch (caught: unknown) {
    error.value = resolveErrorMessage(caught, t('errors.banking.reconnect'))
    loadingId.value = null
  }
}

async function openAccounts(connection: BankConnection): Promise<void> {
  if (isBusy.value) return
  error.value = ''
  loadingId.value = connection.id
  // Unmounts the dialog of an earlier opening, so it starts from the new list.
  accountChoices.value = null
  try {
    accountChoices.value = await listBankAccounts(connection.id)
    isAccountsOpen.value = true
  } catch (caught: unknown) {
    // The access may turn out to have ended: the reload then offers Reconnect.
    await loadConnections()
    error.value = resolveErrorMessage(caught, t('errors.banking.loadAccounts'))
  } finally {
    loadingId.value = null
  }
}

// Back from the bank's site can restore this page as it was left, still busy with the reconnect.
useEventListener('pageshow', (event: PageTransitionEvent) => {
  if (event.persisted) loadingId.value = null
})

async function refreshAfterSync(): Promise<void> {
  error.value = ''
  await Promise.all([loadConnections(), bankingStore.refresh()])
}
</script>

<template>
  <UCard :ui="NARROW_CARD_UI" class="lg:col-span-2">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div class="min-w-0">
        <h3 :class="CARD_TITLE_CLASS">{{ t('views.settings.banking.title') }}</h3>
        <p :class="CARD_DESCRIPTION_CLASS">{{ t('views.settings.banking.description') }}</p>
      </div>
      <div class="flex flex-wrap gap-2 max-lg:w-full">
        <UButton
          size="xl"
          color="neutral"
          variant="outline"
          :icon="APP_ICONS.syncLog"
          :label="t('views.banking.syncLog.title')"
          to="/banking/sync-log"
          class="max-lg:flex-1"
        />
        <UButton
          size="xl"
          color="neutral"
          variant="outline"
          :icon="APP_ICONS.sync"
          :label="t('views.settings.banking.sync')"
          :disabled="isBusy || !canSync"
          class="max-lg:flex-1"
          @click="syncDialog?.open()"
        />
        <UButton
          size="xl"
          :icon="APP_ICONS.add"
          :label="t('views.settings.banking.connect')"
          :disabled="isBusy || !hasConfiguredProvider"
          class="max-lg:flex-1"
          @click="connectDialog?.open()"
        />
      </div>
    </div>

    <p v-if="providers !== null && !hasConfiguredProvider" class="mt-3 text-sm text-muted">
      {{ t('views.settings.banking.setupFirst') }}
    </p>

    <FormMessage v-if="error" tone="error" :message="error" class="mt-3" />

    <SettingsBankProviderList
      :providers="providers ?? []"
      :setup-provider-ids="Object.keys(SETUP_DIALOGS)"
      :disabled="isBusy"
      @setup="openSetup"
    />

    <SettingsBankConnectionList
      :connections="connections"
      :loading-id="loadingId"
      :disabled="isBusy"
      @reconnect="reconnect($event.id)"
      @accounts="openAccounts"
      @disconnect="requestDisconnect"
    />

    <BankConnectDialog ref="connectDialog" :providers="providers ?? []" />

    <BankAccountPairingDialog
      v-if="accountChoices"
      v-model:open="isAccountsOpen"
      :choices="accountChoices"
      can-share-more
      @paired="loadConnections"
      @share-more="reconnect(accountChoices.connectionId)"
    />

    <BankSyncDialog ref="syncDialog" @synced="refreshAfterSync" />

    <component
      :is="setupDialog"
      v-if="setupDialog && setupProvider"
      v-model:open="isSetupOpen"
      :provider="setupProvider"
      @changed="load"
    />

    <AppConfirmDialog
      v-model:open="isDisconnectOpen"
      :title="t('views.settings.banking.disconnectTitle', { name: disconnectName })"
      :description="t('views.settings.banking.disconnectDescription')"
      :confirm-label="
        disconnectingId !== null
          ? t('common.feedback.disconnecting')
          : t('views.settings.banking.disconnect')
      "
      :loading="disconnectingId !== null"
      @confirm="confirmDisconnect()"
    />
  </UCard>
</template>
