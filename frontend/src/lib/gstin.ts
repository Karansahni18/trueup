const SHAPE = /^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$/
const ALPHABET = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ'

export const GST_STATES: Record<string, string> = {
  '01': 'Jammu & Kashmir', '02': 'Himachal Pradesh', '03': 'Punjab', '04': 'Chandigarh', '05': 'Uttarakhand',
  '06': 'Haryana', '07': 'Delhi', '08': 'Rajasthan', '09': 'Uttar Pradesh', '10': 'Bihar', '11': 'Sikkim',
  '12': 'Arunachal Pradesh', '13': 'Nagaland', '14': 'Manipur', '15': 'Mizoram', '16': 'Tripura',
  '17': 'Meghalaya', '18': 'Assam', '19': 'West Bengal', '20': 'Jharkhand', '21': 'Odisha',
  '22': 'Chhattisgarh', '23': 'Madhya Pradesh', '24': 'Gujarat', '26': 'Dadra & Nagar Haveli and Daman & Diu',
  '27': 'Maharashtra', '29': 'Karnataka', '30': 'Goa', '31': 'Lakshadweep', '32': 'Kerala', '33': 'Tamil Nadu',
  '34': 'Puducherry', '35': 'Andaman & Nicobar Islands', '36': 'Telangana', '37': 'Andhra Pradesh', '38': 'Ladakh',
}

export function normalizeGstin(raw: string): string {
  return raw.replace(/\s/g, '').toUpperCase()
}

/** The same check the server runs: the right shape, and a last character that matches the other fourteen. */
export function isValidGstin(gstin: string): boolean {
  if (!SHAPE.test(gstin)) {
    return false
  }
  let sum = 0
  for (let i = 0; i < 14; i++) {
    const product = ALPHABET.indexOf(gstin[i]) * (i % 2 === 0 ? 1 : 2)
    sum += Math.floor(product / 36) + (product % 36)
  }
  return gstin[14] === ALPHABET[(36 - (sum % 36)) % 36]
}

export type GstinCheck =
  | { state: 'empty' }
  | { state: 'typing'; hint: string }
  | { state: 'invalid'; hint: string }
  | { state: 'valid'; region: string; pan: string }

export function checkGstin(raw: string): GstinCheck {
  const gstin = normalizeGstin(raw)
  if (gstin.length === 0) {
    return { state: 'empty' }
  }
  if (gstin.length < 15) {
    return { state: 'typing', hint: `${15 - gstin.length} more characters` }
  }
  if (gstin.length > 15 || !SHAPE.test(gstin)) {
    return { state: 'invalid', hint: 'A GSTIN is 15 characters, like 27AAPFU0939F1ZV.' }
  }
  if (!isValidGstin(gstin)) {
    return { state: 'invalid', hint: 'The check character does not match. One character is probably mistyped.' }
  }
  return { state: 'valid', region: GST_STATES[gstin.slice(0, 2)] ?? 'India', pan: gstin.slice(2, 12) }
}
