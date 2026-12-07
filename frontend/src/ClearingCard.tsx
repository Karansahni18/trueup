import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, api } from './api'
import { formatMoney, parseMoney } from './money'

type Clearing = {
  currency: string
  debitsMinor: number
  creditsMinor: number
  balanceMinor: number
  explanation: string
}
type FeesResult = { journalEntryId: string; remainingClearingMinor: number }
type Message = { kind: 'ok' | 'error'; text: string }

function errorText(err: unknown): string {
  return err instanceof ApiError ? err.message : 'Something went wrong. Is the backend running?'
}

export default function ClearingCard({ refreshKey }: { refreshKey: number }) {
  const [clearing, setClearing] = useState<Clearing | null>(null)
  const [reloads, setReloads] = useState(0)
  const [amount, setAmount] = useState('')
  const [description, setDescription] = useState('Stripe fees')
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<Message | null>(null)

  useEffect(() => {
    let cancelled = false
    api<Clearing>('/api/reconciliation/clearing')
      .then((result) => {
        if (!cancelled) {
          setClearing(result)
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setMessage({ kind: 'error', text: errorText(err) })
        }
      })
    return () => {
      cancelled = true
    }
  }, [refreshKey, reloads])

  async function recordFees(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!clearing) {
      return
    }
    const amountMinor = parseMoney(amount, clearing.currency)
    if (amountMinor === null || amountMinor <= 0) {
      setMessage({ kind: 'error', text: 'Type a plain amount, like 3.20.' })
      return
    }
    setBusy(true)
    setMessage(null)
    try {
      const result = await api<FeesResult>('/api/reconciliation/clearing/fees', {
        method: 'POST',
        body: JSON.stringify({ amountMinor, description }),
      })
      setMessage({
        kind: 'ok',
        text:
          `Recorded ${formatMoney(amountMinor, clearing.currency)} as fees. ` +
          `${formatMoney(result.remainingClearingMinor, clearing.currency)} is left in Clearing.`,
      })
      setAmount('')
      setReloads((count) => count + 1)
    } catch (err) {
      setMessage({ kind: 'error', text: errorText(err) })
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="panel">
      <h2>4. Stripe waiting room (Clearing)</h2>
      {clearing === null ? (
        <p className="muted">Loading...</p>
      ) : (
        <>
          <div className="stats">
            <div>
              <span>Charged to customers</span>
              <strong>{formatMoney(clearing.debitsMinor, clearing.currency)}</strong>
            </div>
            <div>
              <span>Paid out or recorded</span>
              <strong>{formatMoney(clearing.creditsMinor, clearing.currency)}</strong>
            </div>
            <div>
              <span>Still waiting</span>
              <strong>{formatMoney(clearing.balanceMinor, clearing.currency)}</strong>
            </div>
          </div>
          <p className="muted small">{clearing.explanation}</p>
          <form className="exception-actions" onSubmit={recordFees}>
            <input
              inputMode="decimal"
              placeholder="Fee amount, e.g. 3.20"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              disabled={busy}
              aria-label="Fee amount"
            />
            <input
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              maxLength={400}
              disabled={busy}
              aria-label="Description"
            />
            <button className="primary inline" type="submit" disabled={busy || amount.trim() === ''}>
              {busy ? 'Recording...' : 'Record fees'}
            </button>
          </form>
        </>
      )}
      {message && <p className={message.kind === 'ok' ? 'notice' : 'error'}>{message.text}</p>}
    </section>
  )
}