import { useI18n } from 'vue-i18n'
import type { BankProvider, StartBankConnectionRequest } from '@/types/banking'

/** Id of the Enable Banking provider, the one implemented bank data provider. */
export const ENABLE_BANKING = 'ENABLE_BANKING'

/** Ids of the providers the user has set up, in the server's order. */
export function configuredProviderIds(providers: BankProvider[]): string[] {
  return providers.filter((provider) => provider.configured).map((provider) => provider.provider)
}

/**
 * The provider a new connection uses: the only configured one without asking, otherwise the user's
 * choice. Empty when none applies (nothing configured, or no choice made yet).
 */
export function resolveConnectProvider(configured: string[], selected: string): string {
  if (configured.length === 1) return configured[0] as string
  return configured.includes(selected) ? selected : ''
}

/** The start request of a new connection, or `null` while the provider, country or bank is missing. */
export function buildStartRequest(
  configured: string[],
  selectedProvider: string,
  country: string,
  bank: string,
): StartBankConnectionRequest | null {
  const provider = resolveConnectProvider(configured, selectedProvider)
  if (!provider || !country || !bank) return null
  return { provider, bankName: bank, bankCountry: country }
}

const DETAIL_ID_LENGTH = 8

/** The short public detail of a provider row: its application id, shortened. Empty when it has none. */
export function providerDetail(provider: BankProvider): string {
  const id = provider.settings.applicationId ?? ''
  return id.length > DETAIL_ID_LENGTH ? `${id.slice(0, DETAIL_ID_LENGTH)}…` : id
}

/** Display name and region of a provider, from the messages keyed by its id; the id itself when unknown. */
export function useBankProviderLabels() {
  const { t, te } = useI18n()
  const base = (id: string) => `views.settings.banking.providers.${id}`
  return {
    providerName: (id: string): string => (te(`${base(id)}.name`) ? t(`${base(id)}.name`) : id),
    providerRegion: (id: string): string =>
      te(`${base(id)}.region`) ? t(`${base(id)}.region`) : '',
  }
}
