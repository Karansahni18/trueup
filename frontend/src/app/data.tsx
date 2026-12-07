import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { api, errorMessage } from '../lib/api'
import { useAuth } from '../lib/auth'
import type { Account, BankTransaction, Clearing, Exceptions, Match } from '../lib/types'

type AppData = {
  accounts: Account[]
  matches: Match[]
  exceptions: Exceptions | null
  clearing: Clearing | null
  bankLines: BankTransaction[]
  currency: string
  /** True only for the very first load; later refreshes keep the old numbers on screen. */
  loading: boolean
  error: string | null
  refresh: () => Promise<void>
}

const DataContext = createContext<AppData | null>(null)

/** Loads the business's numbers once and shares them with every page, so pages never disagree. */
export function DataProvider({ children }: { children: ReactNode }) {
  const { me } = useAuth()
  const [accounts, setAccounts] = useState<Account[]>([])
  const [matches, setMatches] = useState<Match[]>([])
  const [exceptions, setExceptions] = useState<Exceptions | null>(null)
  const [clearing, setClearing] = useState<Clearing | null>(null)
  const [bankLines, setBankLines] = useState<BankTransaction[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const refresh = useCallback(async () => {
    try {
      const [a, m, e, c, b] = await Promise.all([
        api<Account[]>('/api/accounts'),
        api<Match[]>('/api/reconciliation/matches'),
        api<Exceptions>('/api/reconciliation/exceptions'),
        api<Clearing>('/api/reconciliation/clearing'),
        api<BankTransaction[]>('/api/bank-transactions'),
      ])
      setAccounts(a)
      setMatches(m)
      setExceptions(e)
      setClearing(c)
      setBankLines(b)
      setError(null)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    let cancelled = false
    // Start on the next tick so a strict-mode double mount does not fire two rounds of requests.
    const timer = window.setTimeout(() => {
      if (!cancelled) {
        void refresh()
      }
    }, 0)
    return () => {
      cancelled = true
      window.clearTimeout(timer)
    }
  }, [refresh])

  const currency = me?.business.currency ?? exceptions?.currency ?? 'INR'
  const value = useMemo<AppData>(
    () => ({ accounts, matches, exceptions, clearing, bankLines, currency, loading, error, refresh }),
    [accounts, matches, exceptions, clearing, bankLines, currency, loading, error, refresh],
  )
  return <DataContext.Provider value={value}>{children}</DataContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useData(): AppData {
  const context = useContext(DataContext)
  if (!context) {
    throw new Error('useData must be used inside DataProvider')
  }
  return context
}
