/**
 * A made-up statement in the shape Indian banks export (account details on top, Narration,
 * separate Withdrawal and Deposit columns, day/month/year dates, lakh-style commas),
 * dated over the last few days so it looks current. For trying the app without a real file.
 */
export function sampleStatement(country: string): { filename: string; csv: string } {
  const today = new Date()
  const day = (daysAgo: number) => {
    const date = new Date(today.getFullYear(), today.getMonth(), today.getDate() - daysAgo)
    const dd = String(date.getDate()).padStart(2, '0')
    const mm = String(date.getMonth() + 1).padStart(2, '0')
    const yyyy = date.getFullYear()
    return country === 'US' ? `${mm}/${dd}/${yyyy}` : `${dd}/${mm}/${yyyy}`
  }
  const ref = () => String(Math.floor(100000000000 + Math.random() * 900000000000))

  if (country !== 'IN') {
    const rows = [
      [day(9), 'ACH CREDIT CUSTOMER PAYMENT NORTHWIND', ref(), '', '2,450.00'],
      [day(8), 'AWS CLOUD SERVICES', ref(), '312.40', ''],
      [day(7), 'OFFICE RENT', ref(), '1,800.00', ''],
      [day(6), 'CARD PAYMENT CUSTOMER 4471', ref(), '', '640.00'],
      [day(4), 'GOOGLE WORKSPACE', ref(), '72.00', ''],
      [day(3), 'PAYROLL', ref(), '4,200.00', ''],
      [day(2), 'WIRE CREDIT CONTOSO LTD', ref(), '', '5,125.50'],
      [day(1), 'MONTHLY SERVICE FEE', ref(), '15.00', ''],
    ]
    return { filename: `sample-statement-${Date.now()}.csv`, csv: toCsv([], rows) }
  }

  const preamble = [
    'SAMPLE BANK LTD (made-up data for trying TrueUp)',
    'Account No :,50100XXXXXX789',
    `Statement From : ${day(10)} To : ${day(0)}`,
    '',
  ]
  const rows = [
    [day(9), 'UPI-ANITA DESAI-ANITA@OKHDFCBANK-PAYMENT FOR ORDER 1182', ref(), '', '12,500.00'],
    [day(8), 'NEFT DR-ICIC0001234-SHREE PROPERTIES-OFFICE RENT', ref(), '45,000.00', ''],
    [day(7), 'UPI-KIRAN ELECTRICALS-QR PAYMENT', ref(), '', '8,260.00'],
    [day(6), 'ACH D-AWS INDIA-CLOUD SERVICES', ref(), '3,245.60', ''],
    [day(5), 'IMPS-P2A-SALARY-RAHUL VERMA', ref(), '65,000.00', ''],
    [day(4), 'NEFT CR-SBIN0004321-MEHTA TEXTILES-INV 2291', ref(), '', '1,23,456.78'],
    [day(3), 'GST PAYMENT-CBIC-CPIN 26110400012345', ref(), '18,000.00', ''],
    [day(2), 'UPI-ZOHO CORPORATION-SUBSCRIPTION', ref(), '2,360.00', ''],
    [day(1), 'DEBIT CARD ANNUAL FEE INCL GST', ref(), '236.00', ''],
  ]
  return { filename: `sample-statement-${Date.now()}.csv`, csv: toCsv(preamble, rows) }
}

function toCsv(preamble: string[], rows: string[][]): string {
  const quote = (cell: string) => (cell.includes(',') ? `"${cell}"` : cell)
  return [
    ...preamble,
    'Date,Narration,Chq./Ref.No.,Withdrawal Amt.,Deposit Amt.',
    ...rows.map((row) => row.map(quote).join(',')),
    '',
  ].join('\n')
}
