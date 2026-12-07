import { useEffect, useState } from 'react'
import type { ChangeEvent } from 'react'
import { ApiError, api } from './api'
import { formatMoney } from './money'

type Account = { id: string; code: string; name: string; type: string; currency: string }
type ImportResult = { importId: string; filename: string; currency: string; rowCount: number }
type RunResult = { matchesCreated: number; unmatchedBankTransactions: number; unmatchedLedgerLines: number }
type Match = {
  id: string
  bankDate: string
  bankDescription: string
  amountMinor: number
  ledgerDate: string
  ledgerDescription: string
  rule: string
  confidence: number
}
type Message = { kind: 'ok' | 'error'; text: string; details?: string[] }

const RULE_LABELS: Record<string, string> = {
  REFERENCE: 'Reference',
  AMOUNT_AND_DATE: 'Amount + date',
  MANUAL: 'Recorded by a person',
}

function toMessage(err: unknown): Message {
  if (err instanceof ApiError) {
    return { kind: 'error', text: err.message, details: err.problems }
  }
  return { kind: 'error', text: 'Something went wrong. Is the backend running?' }
}

export default function Dashboard() {
  const [currency, setCurrency] = useState('USD')
  const [matches, setMatches] = useState<Match[] | null>(null)
  const [message, setMessage] = useState<Message | null>(null)
  const [busy, setBusy] = useState(false)

  async function loadMatches() {
    try {
      setMatches(await api<Match[]>('/api/reconciliation/matches'))
    } catch (err) {
      setMessage(toMessage(err))
    }
  }

  // When the page opens: find the business currency and load the matches.
  useEffect(() => {
    let cancelled = false
    api<Account[]>('/api/accounts')
      .then((accounts) => {
        const bank = accounts.find((account) => account.code === '1000')
        if (bank && !cancelled) {
          setCurrency(bank.currency)
        }
      })
      .catch(() => {
        // keep the default currency
      })
    api<Match[]>('/api/reconciliation/matches')
      .then((list) => {
        if (!cancelled) {
          setMatches(list)
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setMessage(toMessage(err))
        }
      })
    return () => {
      cancelled = true
    }
  }, [])

  async function handleFile(event: ChangeEvent<HTMLInputElement>) {
    const input = event.target
    const file = input.files?.[0]
    if (!file) {
      return
    }
    setBusy(true)
    setMessage(null)
    try {
      const result = await api<ImportResult>(`/api/bank-imports?filename=${encodeURIComponent(file.name)}`, {
        method: 'POST',
        headers: { 'Content-Type': 'text/csv' },
        body: await file.text(),
      })
      setMessage({
        kind: 'ok',
        text: `Imported ${result.rowCount} bank lines from ${result.filename}. Now run matching.`,
      })
    } catch (err) {
      setMessage(toMessage(err))
    } finally {
      setBusy(false)
      input.value = '' // so the same file can be chosen again
    }
  }

  async function runMatching() {
    setBusy(true)
    setMessage(null)
    try {
      const result = await api<RunResult>('/api/reconciliation/run', { method: 'POST' })
      setMessage({
        kind: 'ok',
        text:
          `Matched ${result.matchesCreated} new. Still unmatched: ` +
          `${result.unmatchedBankTransactions} bank lines and ${result.unmatchedLedgerLines} ledger lines.`,
      })
      await loadMatches()
    } catch (err) {
      setMessage(toMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <section className="panel">
        <h2>1. Upload a bank statement</h2>
        <p className="muted">A CSV file with the columns date, description, amount, reference.</p>
        <input type="file" accept=".csv,text/csv" onChange={handleFile} disabled={busy} />
      </section>

      <section className="panel">
        <h2>2. Match</h2>
        <button className="primary inline" onClick={runMatching} disabled={busy}>
          {busy ? 'Working...' : 'Run matching'}
        </button>
      </section>

      {message && (
        <div className={message.kind === 'ok' ? 'notice' : 'error'}>
          <p>{message.text}</p>
          {message.details && message.details.length > 0 && (
            <ul>
              {message.details.map((detail, index) => (
                <li key={index}>{detail}</li>
              ))}
            </ul>
          )}
        </div>
      )}

      <section className="panel">
        <h2>
          Matches {matches && <span className="muted-inline">({matches.length})</span>}
        </h2>
        {matches === null ? (
          <p className="muted">Loading...</p>
        ) : matches.length === 0 ? (
          <p className="muted">No matches yet.</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Bank date</th>
                <th>Bank line</th>
                <th className="number">Amount</th>
                <th>Ledger line</th>
                <th>How</th>
                <th className="number">Confidence</th>
              </tr>
            </thead>
            <tbody>
              {matches.map((match) => (
                <tr key={match.id}>
                  <td>{match.bankDate}</td>
                  <td>{match.bankDescription}</td>
                  <td className={match.amountMinor < 0 ? 'number negative' : 'number'}>
                    {formatMoney(match.amountMinor, currency)}
                  </td>
                  <td>{match.ledgerDescription}</td>
                  <td>{RULE_LABELS[match.rule] ?? match.rule}</td>
                  <td className="number">{match.confidence}%</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </>
  )
}