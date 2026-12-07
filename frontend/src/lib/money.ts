/** Rupees are grouped the Indian way (1,23,456.78); everything else follows the visitor's own locale. */
function localeFor(currency: string): string | undefined {
  return currency === 'INR' ? 'en-IN' : undefined
}

/** How many decimal places a currency uses: 2 for INR and USD, 0 for JPY. */
export function fractionDigits(currency: string): number {
  return new Intl.NumberFormat(undefined, { style: 'currency', currency }).resolvedOptions().maximumFractionDigits ?? 2
}

/** Shows whole minor units (paise, cents) as money: 12345678 INR becomes ₹1,23,456.78. Display only, never for maths. */
export function formatMoney(amountMinor: number, currency: string): string {
  const formatter = new Intl.NumberFormat(localeFor(currency), { style: 'currency', currency })
  return formatter.format(amountMinor / 10 ** fractionDigits(currency))
}

/** A short form for tiles and charts: ₹1.2L, ₹3.4Cr, $12K. */
export function formatMoneyCompact(amountMinor: number, currency: string): string {
  const formatter = new Intl.NumberFormat(localeFor(currency), {
    style: 'currency',
    currency,
    notation: 'compact',
    maximumFractionDigits: 1,
  })
  return formatter.format(amountMinor / 10 ** fractionDigits(currency))
}

/**
 * Reads what a person typed, like "3.20" or "1,23,456.50", into whole minor units using text only, no decimal maths.
 * Returns null if it isn't a plain positive amount with at most the currency's number of decimals.
 */
export function parseMoney(text: string, currency: string): number | null {
  const digits = fractionDigits(currency)
  const trimmed = text.trim().replace(/,/g, '')
  const pattern = digits === 0 ? /^\d+$/ : new RegExp(`^\\d+(\\.\\d{1,${digits}})?$`)
  if (!pattern.test(trimmed)) {
    return null
  }
  const [whole, fraction = ''] = trimmed.split('.')
  const value = Number(whole) * 10 ** digits + Number(fraction.padEnd(digits, '0') || '0')
  return Number.isSafeInteger(value) ? value : null
}

const ONES = ['', 'one', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten', 'eleven', 'twelve',
  'thirteen', 'fourteen', 'fifteen', 'sixteen', 'seventeen', 'eighteen', 'nineteen']
const TENS = ['', '', 'twenty', 'thirty', 'forty', 'fifty', 'sixty', 'seventy', 'eighty', 'ninety']

function belowHundred(n: number): string {
  if (n < 20) {
    return ONES[n]
  }
  return TENS[Math.floor(n / 10)] + (n % 10 ? '-' + ONES[n % 10] : '')
}

function belowThousand(n: number): string {
  const hundreds = Math.floor(n / 100)
  const rest = n % 100
  return [hundreds ? ONES[hundreds] + ' hundred' : '', rest ? belowHundred(rest) : ''].filter(Boolean).join(' ')
}

/** Whole rupees in words the way they are said in India: 12345678 is "one crore twenty-three lakh ...". */
export function rupeesInWords(rupees: number): string {
  if (!Number.isSafeInteger(rupees) || rupees < 0) {
    return ''
  }
  if (rupees === 0) {
    return 'zero'
  }
  const crore = Math.floor(rupees / 10_000_000)
  const lakh = Math.floor((rupees % 10_000_000) / 100_000)
  const thousand = Math.floor((rupees % 100_000) / 1000)
  const rest = rupees % 1000
  return [
    crore ? rupeesInWords(crore) + ' crore' : '',
    lakh ? belowHundred(lakh) + ' lakh' : '',
    thousand ? belowHundred(thousand) + ' thousand' : '',
    rest ? belowThousand(rest) : '',
  ]
    .filter(Boolean)
    .join(' ')
}
