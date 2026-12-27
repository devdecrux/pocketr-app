<script setup lang="ts">
/** The bank data providers, each with its setup state and the button that opens its setup. */
import { useI18n } from 'vue-i18n'
import type { BankProvider } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import { providerDetail, useBankProviderLabels } from '@/views/banking/bankProviders'

defineProps<{
  providers: BankProvider[]
  /** Ids of the providers that have a setup dialog; the others cannot be set up here. */
  setupProviderIds: string[]
  disabled: boolean
}>()

const emit = defineEmits<{ setup: [provider: BankProvider] }>()

const { t } = useI18n()
const { providerName, providerRegion } = useBankProviderLabels()

function providerLabel(provider: BankProvider): string {
  const region = providerRegion(provider.provider)
  const name = providerName(provider.provider)
  return region ? `${name} · ${region}` : name
}
</script>

<template>
  <h4 class="mt-4 text-sm font-semibold text-highlighted">
    {{ t('views.settings.banking.providersTitle') }}
  </h4>
  <ul v-if="providers.length" class="mt-2 grid gap-3">
    <li
      v-for="provider in providers"
      :key="provider.provider"
      class="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-default p-3"
    >
      <div class="min-w-0 flex-1">
        <div class="flex flex-wrap items-center gap-2">
          <UIcon :name="APP_ICONS.key" class="size-5 shrink-0" aria-hidden="true" />
          <span class="truncate text-sm font-medium text-highlighted">
            {{ providerLabel(provider) }}
          </span>
          <UBadge
            :color="provider.configured ? 'success' : 'neutral'"
            variant="soft"
            :label="
              provider.configured
                ? t('views.settings.banking.configured')
                : t('views.settings.banking.notConfigured')
            "
            class="rounded-full px-2.5"
          />
        </div>
        <p v-if="providerDetail(provider)" class="mt-1 truncate text-sm text-muted">
          {{ providerDetail(provider) }}
        </p>
      </div>
      <UButton
        size="xl"
        :color="provider.configured ? 'neutral' : 'primary'"
        :variant="provider.configured ? 'outline' : 'solid'"
        :icon="provider.configured ? APP_ICONS.edit : APP_ICONS.settings"
        :label="provider.configured ? t('common.actions.edit') : t('views.settings.banking.setUp')"
        :disabled="disabled || !setupProviderIds.includes(provider.provider)"
        class="max-lg:w-full"
        @click="emit('setup', provider)"
      />
    </li>
  </ul>
</template>
