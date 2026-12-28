import { useI18n } from 'vue-i18n'
import type { BankProvider, BankProviderId } from '@/types/banking'

/** Ids of the providers the user has set up, in the server's order. */
export function configuredProviderIds(providers: BankProvider[]): BankProviderId[] {
  return providers.filter((provider) => provider.configured).map((provider) => provider.provider)
}

/**
 * The provider a new connection uses: the only configured one without asking, otherwise the user's
 * choice. Empty when none applies (nothing configured, or no choice made yet).
 */
export function resolveConnectProvider(
  configured: BankProviderId[],
  selected: string,
): BankProviderId | '' {
  if (configured.length === 1) return configured[0]!
  return configured.find((id) => id === selected) ?? ''
}

/** Display name and region of a provider, from the messages keyed by its id. */
export function useBankProviderLabels() {
  const { t } = useI18n()
  const base = (id: BankProviderId) => `views.settings.banking.providers.${id}`
  return {
    providerName: (id: BankProviderId): string => t(`${base(id)}.name`),
    providerRegion: (id: BankProviderId): string => t(`${base(id)}.region`),
  }
}
