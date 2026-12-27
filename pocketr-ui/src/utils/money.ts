import type { Currency } from '@/types/ledger'

/** The currency Pocketr shows large and preselects: EUR. Other currencies come after it. */
export const PRIMARY_CURRENCY = 'EUR'

/**
 * Format a minor-unit integer amount to a display string.
 * e.g. formatMinor(4500, 'EUR', 2) => '45.00'
 */
export function formatMinor(amountMinor: number, currencyCode: string, minorUnit: number): string {
  if (minorUnit === 0) {
    return new Intl.NumberFormat(undefined, {
      style: 'currency',
      currency: currencyCode,
      minimumFractionDigits: 0,
      maximumFractionDigits: 0,
    }).format(amountMinor)
  }

  const divisor = 10 ** minorUnit
  const value = amountMinor / divisor

  return new Intl.NumberFormat(undefined, {
    style: 'currency',
    currency: currencyCode,
    minimumFractionDigits: minorUnit,
    maximumFractionDigits: minorUnit,
  }).format(value)
}

/**
 * `formatMinor` with the currency's minor unit looked up, e.g. through `currencyStore.getMinorUnit`.
 */
export function formatMoney(
  amountMinor: number,
  currencyCode: string,
  getMinorUnit: (code: string) => number,
): string {
  return formatMinor(amountMinor, currencyCode, getMinorUnit(currencyCode))
}

/**
 * `formatMoney` with an explicit minus or plus, like "−€42.50" or "+€2,400.00". For imported bank
 * transactions: negative is money out, positive is money in.
 */
export function formatSignedMoney(
  amountMinor: number,
  currencyCode: string,
  getMinorUnit: (code: string) => number,
): string {
  const sign = amountMinor < 0 ? '−' : '+'
  return `${sign}${formatMoney(Math.abs(amountMinor), currencyCode, getMinorUnit)}`
}

/**
 * `formatSignedMoney` of a decimal text such as "-25.00". An amount with too many decimals for its
 * currency is shown as it is: "-25.005 EUR". So is one in an unknown currency, with its code:
 * "-3.10 XYZ". Without a currency only the amount is shown: "-3.10".
 */
export function formatDecimalMoney(
  amount: string,
  currencyCode: string | undefined,
  currencies: Currency[],
): string {
  const currency = currencies.find(({ code }) => code === currencyCode)
  if (currency) {
    const { code, minorUnit } = currency
    const amountMinor = parseToMinor(amount, minorUnit, true)
    // Differs when decimals were cut or rounded, and when the text is no number.
    if (amountMinor / 10 ** minorUnit === Number(amount)) {
      return formatSignedMoney(amountMinor, code, () => minorUnit)
    }
  }
  return currencyCode ? `${amount} ${currencyCode}` : amount
}

/**
 * Format a minor-unit integer amount to a plain number string (no currency symbol).
 * e.g. formatMinorPlain(4500, 2) => '45.00'
 */
export function formatMinorPlain(amountMinor: number, minorUnit: number): string {
  if (minorUnit === 0) return String(amountMinor)
  const divisor = 10 ** minorUnit
  return (amountMinor / divisor).toFixed(minorUnit)
}

/**
 * Parse a display string to a minor-unit integer.
 * e.g. parseToMinor('45.00', 2) => 4500
 * Handles comma as decimal separator.
 * Returns NaN if the input is not a valid number.
 */
export function parseToMinor(
  inputString: string,
  minorUnit: number,
  allowNegative = false,
): number {
  const cleaned = inputString.trim().replaceAll(',', '.')

  const pattern = allowNegative ? /^-?\d+(\.\d*)?$/ : /^\d+(\.\d*)?$/
  if (cleaned === '' || !pattern.test(cleaned)) {
    return Number.NaN
  }

  const isNegative = cleaned.startsWith('-')
  const normalized = isNegative ? cleaned.slice(1) : cleaned

  if (minorUnit === 0) {
    const parsed = Math.round(Number(normalized))
    return isNegative ? -parsed : parsed
  }

  const parts = normalized.split('.')
  const intPart = parts[0]
  const fracPart = (parts[1] ?? '').padEnd(minorUnit, '0').slice(0, minorUnit)
  const parsed = Number.parseInt(intPart + fracPart, 10)
  return isNegative ? -parsed : parsed
}
