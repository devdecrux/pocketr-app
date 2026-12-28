import type { BankProviderId } from '@/types/banking'

/** The countries each provider has banks in. */
const PROVIDER_COUNTRIES: Record<BankProviderId, readonly string[]> = {
  ENABLE_BANKING: [
    'AT',
    'BE',
    'BG',
    'CY',
    'CZ',
    'DE',
    'DK',
    'EE',
    'ES',
    'FI',
    'FR',
    'GR',
    'HR',
    'HU',
    'IE',
    'IS',
    'IT',
    'LI',
    'LT',
    'LU',
    'LV',
    'MT',
    'NL',
    'NO',
    'PL',
    'PT',
    'RO',
    'SE',
    'SI',
    'SK',
  ],
}

/** The name of an ISO 3166 country code in `locale`; the code itself when the runtime has no name. */
export function countryName(code: string, locale: string): string {
  try {
    return new Intl.DisplayNames([locale], { type: 'region' }).of(code) ?? code
  } catch {
    return code
  }
}

/** The countries of `provider` as select entries, named and sorted in `locale`. */
export function bankCountryItems(
  provider: BankProviderId,
  locale: string,
): { value: string; label: string }[] {
  return PROVIDER_COUNTRIES[provider]
    .map((code) => ({ value: code, label: countryName(code, locale) }))
    .sort((a, b) => a.label.localeCompare(b.label, locale))
}
