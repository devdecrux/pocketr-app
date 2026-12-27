import { describe, expect, it } from 'vitest'
import { formatDecimalMoney, formatSignedMoney } from '@/utils/money'
import { CURRENCIES } from '@/__tests__/support/fixtures'

describe('formatSignedMoney', () => {
  it('shows money out with a true minus and money in with a plus, using the currency minor unit', () => {
    // Digit grouping and separators depend on the runtime locale, so only sign and digits are compared.
    const digits = (text: string) => text.replace(/\D/g, '')

    const out = formatSignedMoney(-4250, 'EUR', () => 2)
    const into = formatSignedMoney(240000, 'EUR', () => 2)
    const yen = formatSignedMoney(-500, 'JPY', () => 0)

    expect([out[0], digits(out)]).toEqual(['−', '4250'])
    expect([into[0], digits(into)]).toEqual(['+', '240000'])
    expect([yen[0], digits(yen)]).toEqual(['−', '500'])
  })
})

describe('formatDecimalMoney', () => {
  const currencies = [...CURRENCIES, { code: 'JPY', minorUnit: 0, name: 'Yen' }]

  it('formats an amount that fits its currency', () => {
    expect(formatDecimalMoney('-25.00', 'EUR', currencies)).toBe(
      formatSignedMoney(-2500, 'EUR', () => 2),
    )
    expect(formatDecimalMoney('0.29', 'EUR', currencies)).toBe(
      formatSignedMoney(29, 'EUR', () => 2),
    )
  })

  it.each([
    ['-25.005', 'EUR', '-25.005 EUR'],
    ['100.5', 'JPY', '100.5 JPY'],
    ['-3.10', 'X', '-3.10 X'],
    ['-3.10', undefined, '-3.10'],
  ])('never rounds or drops anything of %s %s', (amount, currency, expected) => {
    expect(formatDecimalMoney(amount, currency, currencies)).toBe(expected)
  })
})
