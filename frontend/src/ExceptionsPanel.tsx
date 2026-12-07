import { useEffect, useState } from 'react'
import { ApiError, api } from './api'
import { formatMoney } from './money'

export type Account = { id: string; code: string; name: string; type: string; currency: string }

type BankLine = {
  id: string
  date: string
  description: string
  reference: string | null
  amountMinor: number
  reason: string
  explanation: string
}
type LedgerLine = { id: string; date: string; description: string; amountMinor: number; reason: string; explanation: string }
type Exceptions = { currency: string; bankTransactions: BankLine[]; ledgerLines: LedgerLine[] }
type Suggestion = {
  available: boolean
  accountCode: string | null
  accountName: string | null
  confidence: string | null
  reason: string | null
  message: string | null
}

function errorText(err: unknown): string {
  return err instanceof ApiError ? err.message : 'Something went wrong. Is the backend running?'
}

/** Money out can only go to expense or equity accounts; money in only to revenue or equity. */
function accountsFor(line: BankLine, accounts: Account[]): Account[] {
  const allowed = line.amountMinor < 0 ? ['EXPENSE', 'EQUITY'] : ['REVENUE', 'EQUITY']
  return accounts.filter((account) => allowed.includes(account.type))
}

const GROUP_LABELS: Record<string, string> = {
  EXPENSE: 'Expenses',
  REVENUE: 'Income',
  EQUITY: 'Owner money (put in or taken out)',
}

type RowProps = { line: BankLine; currency: string; accounts: Account[]; onRecorded: () => void }

function BankExceptionRow({ line, currency, accounts, onRecorded }: RowProps) {
  const choices = accountsFor(line, accounts)
  const [accountCode, setAccountCode] = useState('')
  const [description, setDescription] = useState(line.description)
  const [suggestion, setSuggestion] = useState<Suggestion | null>(null)
  const [busy, setBusy] = useState<'ai' | 'record' | null>(null)
  const [error, setError] = useState<string | null>(null)

  async function askAi() {
    setBusy('ai')
    setError(null)
    try {
      const result = await api<Suggestion>(`/api/reconciliation/exceptions/bank/${line.id}/suggestion`)
      setSuggestion(result)
      if (result.available && result.accountCode) {
        setAccountCode(result.accountCode) // pre-fill only; a person still presses Record
      }
    } catch (err) {
      setError(errorText(err))
    } finally {
      setBusy(null)
    }
  }

  async function record() {
    if (!accountCode) {
      setError('Choose an account first.')
      return
    }
    setBusy('record')
    setError(null)
    try {
      await api(`/api/reconciliation/exceptions/bank/${line.id}/record`, {
        method: 'POST',
        body: JSON.stringify({ accountCode, description }),
      })
      onRecorded() // the list reloads and this card disappears
    } catch (err) {
      setError(errorText(err))
      setBusy(null)
    }
  }

  return (
    <div className="exception">
      <div className="exception-head">
        <div>
          <strong>{line.description}</strong>
          <span className="muted-inline"> · {line.date}</span>
        </div>
        <span className={line.amountMinor < 0 ? 'amount negative' : 'amount'}>
          {formatMoney(line.amountMinor, currency)}
        </span>
      </div>
      <p className="muted small">{line.explanation}</p>

      {suggestion &&
        (suggestion.available ? (
          <p className="suggestion">
            AI suggests{' '}
            <strong>
              {suggestion.accountCode} {suggestion.accountName}
            </strong>{' '}
            ({suggestion.confidence?.toLowerCase()} confidence): {suggestion.reason}
          </p>
        ) : (
          <p className="muted small">{suggestion.message}</p>
        ))}
      {error && <p className="error">{error}</p>}

      <div className="exception-actions">
        <select value={accountCode} onChange={(e) => setAccountCode(e.target.value)} disabled={busy !== null}>
          <option value="">Choose an account...</option>
            {['EXPENSE', 'REVENUE', 'EQUITY'].map((type) => {
            const group = choices.filter((account) => account.type === type)
            if (group.length === 0) {
              return null
            }
            return (
              <optgroup key={type} label={GROUP_LABELS[type]}>
                {group.map((account) => (
                  <option key={account.id} value={account.code}>
                    {account.code} {account.name}
                  </option>
                ))}
              </optgroup>
            )
          })}
        </select>
        <input
          value={description}
          onChange={(e) => setDescription(e.target.value)}
          maxLength={400}
          disabled={busy !== null}
          aria-label="Description for your books"
        />
        <button onClick={askAi} disabled={busy !== null}>
          {busy === 'ai' ? 'Asking...' : 'Ask AI'}
        </button>
        <button className="primary inline" onClick={record} disabled={busy !== null || !accountCode}>
          {busy === 'record' ? 'Recording...' : 'Record'}
        </button>
      </div>
    </div>
  )
}

type Props = { refreshKey: number; accounts: Account[]; onRecorded: () => void }

export default function ExceptionsPanel({ refreshKey, accounts, onRecorded }: Props) {
  const [data, setData] = useState<Exceptions | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [reloads, setReloads] = useState(0)

  // Load the exceptions when the page opens, and again whenever something changes them.
  useEffect(() => {
    let cancelled = false
    api<Exceptions>('/api/reconciliation/exceptions')
      .then((result) => {
        if (!cancelled) {
          setData(result)
          setError(null)
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(errorText(err))
        }
      })
    return () => {
      cancelled = true
    }
  }, [refreshKey, reloads])

  function handleRecorded() {
    setReloads((count) => count + 1)
    onRecorded()
  }

  if (error) {
    return (
      <section className="panel">
        <h2>3. Fix what doesn't match</h2>
        <p className="error">{error}</p>
      </section>
    )
  }
  if (!data) {
    return (
      <section className="panel">
        <h2>3. Fix what doesn't match</h2>
        <p className="muted">Loading...</p>
      </section>
    )
  }

  const total = data.bankTransactions.length + data.ledgerLines.length
  return (
    <section className="panel">
      <h2>
        3. Fix what doesn't match <span className="muted-inline">({total})</span>
      </h2>
      {total === 0 && <p className="muted">Nothing left to explain. Your books agree with your bank.</p>}

      {data.bankTransactions.length > 0 && (
        <p className="muted">
          In the bank but not in your books. Choose an account (or ask the AI), check it, then press Record.
        </p>
      )}
      {data.bankTransactions.map((line) => (
        <BankExceptionRow
          key={line.id}
          line={line}
          currency={data.currency}
          accounts={accounts}
          onRecorded={handleRecorded}
        />
      ))}

      {data.ledgerLines.length > 0 && (
        <>
          <h3>In your books but not in the bank yet</h3>
          {data.ledgerLines.map((line) => (
            <div className="exception" key={line.id}>
              <div className="exception-head">
                <div>
                  <strong>{line.description}</strong>
                  <span className="muted-inline"> · {line.date}</span>
                </div>
                <span className={line.amountMinor < 0 ? 'amount negative' : 'amount'}>
                  {formatMoney(line.amountMinor, data.currency)}
                </span>
              </div>
              <p className="muted small">{line.explanation}</p>
            </div>
          ))}
        </>
      )}
    </section>
  )
}