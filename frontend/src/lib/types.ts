export type Country = { code: string; name: string; dialCode: string; currency: string }

export type AuthConfig = {
  google: boolean
  developmentCodes: boolean
  defaultCountry: string
  passwordMinLength: number
  codeLength: number
  countries: Country[]
}

export type Business = { id: string; name: string; country: string; currency: string; gstin: string | null }

export type Me = {
  userId: string
  tenantId: string
  role: string
  fullName: string | null
  email: string | null
  phone: string | null
  emailVerified: boolean
  phoneVerified: boolean
  hasPassword: boolean
  googleLinked: boolean
  business: Business
}

export type CodeSent = {
  challengeId: string
  expiresInSeconds: number
  resendAfterSeconds: number
  sentTo: string
  devCode: string | null
}

export type PendingSignup = { method: string; email?: string; phone?: string; fullName?: string }

export type AuthResult = {
  status: 'AUTHENTICATED' | 'SIGNUP_REQUIRED'
  accessToken?: string
  expiresInSeconds?: number
  signup?: PendingSignup
}

export type LoginResponse = { accessToken: string; tokenType: string; expiresInSeconds: number }

export type Account = { id: string; code: string; name: string; type: string; currency: string }

export type Match = {
  id: string
  bankDate: string
  bankDescription: string
  amountMinor: number
  ledgerDate: string
  ledgerDescription: string
  rule: string
  confidence: number
}

export type BankLine = {
  id: string
  date: string
  description: string
  reference: string | null
  amountMinor: number
  reason: string
  explanation: string
}

export type LedgerLine = {
  id: string
  date: string
  description: string
  amountMinor: number
  reason: string
  explanation: string
}

export type Exceptions = { currency: string; bankTransactions: BankLine[]; ledgerLines: LedgerLine[] }

export type Clearing = {
  currency: string
  debitsMinor: number
  creditsMinor: number
  balanceMinor: number
  explanation: string
}

export type BankTransaction = {
  id: string
  date: string
  description: string
  reference: string | null
  amountMinor: number
  currency: string
}

export type Suggestion = {
  available: boolean
  accountCode: string | null
  accountName: string | null
  confidence: string | null
  reason: string | null
  message: string | null
  /** HISTORY: from this business's own earlier decisions. AI: proposed by a model. */
  source?: 'HISTORY' | 'AI'
  /** Set instead of accountCode when no existing account fits. */
  newAccount?: { code: string; name: string; type: string }
  description?: string
}

export type Briefing = {
  source: 'RULES' | 'AI'
  period: string | null
  bullets: string[]
  note: string | null
  aiAvailable: boolean
}

export type SessionView = {
  id: string
  method: string
  ipAddress: string | null
  userAgent: string | null
  createdAt: string
  lastUsedAt: string
  current: boolean
}

export type ActivityView = {
  type: string
  detail: string | null
  ipAddress: string | null
  userAgent: string | null
  at: string
}
