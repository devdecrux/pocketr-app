/** The name of an ISO 3166 country code in `locale`; the code itself when the runtime has no name. */
export function countryName(code: string, locale: string): string {
  try {
    return new Intl.DisplayNames([locale], { type: 'region' }).of(code) ?? code
  } catch {
    return code
  }
}

/**
 * Country codes as select entries, named and sorted in `locale`. The codes come from the bank provider, so
 * Pocketr keeps no list of its own.
 */
export function bankCountryItems(
  codes: readonly string[],
  locale: string,
): { value: string; label: string }[] {
  return codes
    .map((code) => ({ value: code, label: countryName(code, locale) }))
    .sort((a, b) => a.label.localeCompare(b.label, locale))
}
