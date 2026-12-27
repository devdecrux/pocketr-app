<script setup lang="ts">
/**
 * Starts a bank connection: pick the provider (asked only when more than one is set up), the
 * country (the provider's own list), then one of its banks (listed by the server), and continue to the bank's own login page. The browser leaves the app for the bank, which sends the
 * user back to the `/banking/callback` route.
 */
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { listBankCountries, listBanks, startConnection } from '@/api/banking'
import { resolveErrorMessage } from '@/api/errors'
import AppSelect from '@/components/fields/AppSelect.vue'
import FormMessage from '@/components/fields/FormMessage.vue'
import AppFormOverlay from '@/components/overlays/AppFormOverlay.vue'
import { useCreateOverlay } from '@/components/overlays/useCreateOverlay'
import type { Bank, BankProvider, StartBankConnectionRequest } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import { bankCountryItems } from '@/views/banking/bankCountries'
import {
  buildStartRequest,
  configuredProviderIds,
  resolveConnectProvider,
  useBankProviderLabels,
} from '@/views/banking/bankProviders'

const FORM_ID = 'connect-bank-form'

const props = defineProps<{ providers: BankProvider[] }>()

const { t, locale } = useI18n()
const { providerName } = useBankProviderLabels()

const selectedProvider = ref('')

const countries = ref<string[]>([])
const isLoadingCountries = ref(false)
const country = ref('')
const bank = ref('')
const banks = ref<Bank[]>([])
const isLoadingBanks = ref(false)
const loadError = ref('')

const configuredIds = computed(() => configuredProviderIds(props.providers))
const provider = computed(() => resolveConnectProvider(configuredIds.value, selectedProvider.value))
const providerItems = computed(() =>
  configuredIds.value.map((id) => ({ value: id, label: providerName(id) })),
)
const countryItems = computed(() => bankCountryItems(countries.value, locale.value))
const bankItems = computed(() =>
  banks.value.map((bank) => ({ value: bank.name, label: bank.name })),
)

const { isOpen, isBusy, error, open, onOpenChange, submit } =
  useCreateOverlay<StartBankConnectionRequest>({
    // The page is left for the bank's login, so there is nothing to reload afterwards.
    create: async (request) => window.location.assign((await startConnection(request)).authUrl),
    afterCreate: () => undefined,
    errorMessage: (caught) => resolveErrorMessage(caught, t('errors.banking.connect')),
  })

// The countries depend on the provider; a newer choice supersedes a slow earlier answer.
watch([isOpen, provider], async ([opened, providerId]) => {
  country.value = ''
  countries.value = []
  isLoadingCountries.value = false
  if (!opened || !providerId) return
  const isCurrent = () => isOpen.value && provider.value === providerId
  isLoadingCountries.value = true
  try {
    const loaded = await listBankCountries(providerId)
    if (isCurrent()) countries.value = loaded
  } catch (caught: unknown) {
    if (isCurrent())
      loadError.value = resolveErrorMessage(caught, t('errors.banking.loadCountries'))
  } finally {
    if (isCurrent()) isLoadingCountries.value = false
  }
})

// The banks depend on the provider and the country; a newer choice supersedes a slow earlier answer.
watch([provider, country], async ([providerId, code]) => {
  bank.value = ''
  banks.value = []
  loadError.value = ''
  isLoadingBanks.value = false
  if (!providerId || !code) return
  const isCurrent = () => provider.value === providerId && country.value === code
  isLoadingBanks.value = true
  try {
    const loaded = await listBanks(providerId, code)
    if (isCurrent()) banks.value = loaded
  } catch (caught: unknown) {
    if (isCurrent()) loadError.value = resolveErrorMessage(caught, t('errors.banking.loadBanks'))
  } finally {
    if (isCurrent()) isLoadingBanks.value = false
  }
})

function openDialog(): void {
  selectedProvider.value = ''
  country.value = ''
  bank.value = ''
  banks.value = []
  loadError.value = ''
  isLoadingBanks.value = false
  open()
}

function onSubmit(): void {
  const request = buildStartRequest(
    configuredIds.value,
    selectedProvider.value,
    country.value,
    bank.value,
  )
  if (request) void submit(request)
}

defineExpose({ open: openDialog })
</script>

<template>
  <AppFormOverlay
    :open="isOpen"
    :title="t('views.settings.banking.connect')"
    :description="t('views.banking.connect.description')"
    :form-id="FORM_ID"
    :submit-label="isBusy ? t('common.feedback.sending') : t('views.banking.connect.submit')"
    :loading="isBusy"
    :submit-disabled="!provider || !country || !bank"
    @update:open="onOpenChange"
  >
    <form :id="FORM_ID" novalidate class="flex flex-col gap-4" @submit.prevent="onSubmit">
      <FormMessage v-if="error" tone="error" :message="error" />
      <FormMessage v-if="loadError" tone="error" :message="loadError" />

      <UFormField
        v-if="configuredIds.length > 1"
        :label="t('views.banking.connect.provider')"
        for="connect-bank-provider"
      >
        <AppSelect
          id="connect-bank-provider"
          v-model="selectedProvider"
          :items="providerItems"
          :icon="APP_ICONS.bank"
          :placeholder="t('views.banking.connect.selectProvider')"
        />
      </UFormField>

      <UFormField :label="t('views.banking.connect.country')" for="connect-bank-country">
        <AppSelect
          id="connect-bank-country"
          v-model="country"
          :items="countryItems"
          searchable
          :search-placeholder="t('views.banking.connect.search')"
          :empty-text="t('views.banking.connect.noResults')"
          :icon="APP_ICONS.bank"
          :placeholder="
            isLoadingCountries
              ? t('common.feedback.loading')
              : t('views.banking.connect.selectCountry')
          "
        />
      </UFormField>

      <UFormField :label="t('views.banking.connect.bank')" for="connect-bank-bank">
        <AppSelect
          id="connect-bank-bank"
          v-model="bank"
          :items="bankItems"
          searchable
          :search-placeholder="t('views.banking.connect.search')"
          :empty-text="t('views.banking.connect.noResults')"
          :icon="APP_ICONS.bank"
          :placeholder="
            isLoadingBanks ? t('common.feedback.loading') : t('views.banking.connect.selectBank')
          "
        />
      </UFormField>
    </form>
  </AppFormOverlay>
</template>
