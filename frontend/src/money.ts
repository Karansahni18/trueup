/** How many decimal places a currency uses: 2 for USD, 0 for JPY. */
function fractionDigits(currency: string): number {
  return new Intl.NumberFormat(undefined, { style: 'currency', currency }).resolvedOptions().maximumFractionDigits ?? 2
}

/** Shows whole minor units (cents) as money, for example 9680 USD as $96.80. Display only, never for maths. */
export function formatMoney(amountMinor: number, currency: string): string {
  const formatter = new Intl.NumberFormat(undefined, { style: 'currency', currency })
  return formatter.format(amountMinor / 10 ** fractionDigits(currency))
}

/**
 * Reads what a person typed, like "3.20", into whole minor units (320) using text only, no decimal maths.
 * Returns null if it isn't a plain positive amount with at most the currency's number of decimals.
 */
export function parseMoney(text: string, currency: string): number | null {
  const digits = fractionDigits(currency)
  const trimmed = text.trim()
  const pattern = digits === 0 ? /^\d+$/ : new RegExp(`^\\d+(\\.\\d{1,${digits}})?$`)
  if (!pattern.test(trimmed)) {
    return null
  }
  const [whole, fraction = ''] = trimmed.split('.')
  return Number(whole) * 10 ** digits + Number(fraction.padEnd(digits, '0') || '0')
}