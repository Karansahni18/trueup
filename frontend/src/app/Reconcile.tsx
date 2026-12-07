import { useRef, useState } from 'react'
import type { DragEvent, FormEvent } from 'react'
import { ApiError, api, errorMessage, postJson } from '../lib/api'
import { useAuth } from '../lib/auth'
import { formatDay } from '../lib/format'
import { formatMoney, parseMoney } from '../lib/money'
import { useToast } from '../lib/toast'
import type { Account, BankLine, Suggestion } from '../lib/types'
import { Icon } from '../ui/Icon'
import { Button, Empty, Notice, Skeleton } from '../ui/controls'
import { useData } from './data'
import { sampleStatement } from './sample'

type ImportResult = { importId: string; filename: string; currency: string; rowCount: number }
type RunResult = { matchesCreated: number; unmatchedBankTransactions: number; unmatchedLedgerLines: number }

const GROUP_LABELS: Record<string, string> = {
  EXPENSE: 'Expenses',
  REVENUE: 'Income',
  EQUITY: 'Owner money (put in or taken out)',
}

/** Money out can only go to expense or equity accounts; money in only to revenue or equity. */
function accountsFor(line: BankLine, accounts: Account[]): Account[] {
  const allowed = line.amountMinor < 0 ? ['EXPENSE', 'EQUITY'] : ['REVENUE', 'EQUITY']
  return accounts.filter((account) => allowed.includes(account.type))
}

type CardProps = {
  line: BankLine
  /** A suggestion that arrived from "Suggest for all". Asking on the card itself replaces it. */
  preset?: Suggestion
  onRecorded: () => Promise<void>
}

function ExceptionCard({ line, preset, onRecorded }: CardProps) {
  const { accounts, currency, refresh } = useData()
  const toast = useToast()
  const choices = accountsFor(line, accounts)
  const [asked, setAsked] = useState<Suggestion | null>(null)
  const suggestion = asked ?? preset ?? null
  // Until the person chooses or types, the fields follow the suggestion. Their own input always wins.
  const [picked, setPicked] = useState<string | null>(null)
  const [typed, setTyped] = useState<string | null>(null)
  const accountCode = picked ?? (suggestion?.available ? (suggestion.accountCode ?? '') : '')
  const description = typed ?? (suggestion?.available && suggestion.description ? suggestion.description : line.description)
  const [busy, setBusy] = useState<'ai' | 'record' | 'create' | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [leaving, setLeaving] = useState(false)

  async function askAi() {
    setBusy('ai')
    setError(null)
    try {
      // The answer only pre-fills the fields; a person still presses Record.
      setAsked(await api<Suggestion>(`/api/reconciliation/exceptions/bank/${line.id}/suggestion`))
      setPicked(null)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(null)
    }
  }

  /** The person accepts the idea of a new account: it is created, then chosen for this line. */
  async function createSuggestedAccount() {
    const proposed = suggestion?.newAccount
    if (!proposed) {
      return
    }
    setBusy('create')
    setError(null)
    try {
      await postJson('/api/accounts', { code: proposed.code, name: proposed.name, type: proposed.type })
      await refresh()
      setPicked(proposed.code)
      toast.ok(`Added ${proposed.code} ${proposed.name}. Check it, then press Record.`)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(null)
    }
  }

  async function record() {
    setBusy('record')
    setError(null)
    try {
      await postJson(`/api/reconciliation/exceptions/bank/${line.id}/record`, { accountCode, description })
      setLeaving(true)
      toast.ok('Recorded in your books and matched to the bank line.')
      window.setTimeout(() => void onRecorded(), 260)
    } catch (err) {
      setError(errorMessage(err))
      setBusy(null)
    }
  }

  return (
    <article className={`exception ${leaving ? 'leaving' : ''}`}>
      <div className="exception-head">
        <span className={`flow-chip ${line.amountMinor < 0 ? 'out' : 'in'}`}>
          {line.amountMinor < 0 ? 'Money out' : 'Money in'}
        </span>
        <div className="row-main">
          <strong>{line.description}</strong>
          <small>{formatDay(line.date)}{line.reference ? ` · Ref ${line.reference}` : ''}</small>
        </div>
        <span className={`money big ${line.amountMinor < 0 ? 'neg' : 'pos'}`}>
          {formatMoney(line.amountMinor, currency)}
        </span>
      </div>
      <p className="exception-why"><Icon name="info" size={15} /> {line.explanation}</p>

      {suggestion && (suggestion.available ? (
        <div className={`suggestion ${suggestion.source === 'HISTORY' ? 'from-history' : ''}`}>
          <Icon name={suggestion.source === 'HISTORY' ? 'clock' : 'spark'} />
          <div>
            {suggestion.newAccount ? (
              <strong>No existing account fits. New account: {suggestion.newAccount.code} {suggestion.newAccount.name}</strong>
            ) : (
              <strong>Suggested: {suggestion.accountCode} {suggestion.accountName}</strong>
            )}
            <span className="chip">{suggestion.source === 'HISTORY' ? 'From your history' : 'AI'}</span>
            <span className="chip">{suggestion.confidence?.toLowerCase()} confidence</span>
            <p>{suggestion.reason}</p>
            {suggestion.newAccount && !accounts.some((a) => a.code === suggestion.newAccount?.code) && (
              <Button size="sm" icon="plus" onClick={createSuggestedAccount} busy={busy === 'create'}
                disabled={busy !== null}>
                Create "{suggestion.newAccount.name}" and use it
              </Button>
            )}
            <small>A suggestion only. Nothing is written until you press Record.</small>
          </div>
        </div>
      ) : (
        <Notice kind="info">{suggestion.message}</Notice>
      ))}
      {error && <Notice kind="error">{error}</Notice>}

      <div className="exception-actions">
        <select value={accountCode} onChange={(e) => setPicked(e.target.value)} disabled={busy !== null}
          aria-label="Account to record this under">
          <option value="">Choose an account…</option>
          {['EXPENSE', 'REVENUE', 'EQUITY'].map((type) => {
            const group = choices.filter((account) => account.type === type)
            if (group.length === 0) {
              return null
            }
            return (
              <optgroup key={type} label={GROUP_LABELS[type]}>
                {group.map((account) => (
                  <option key={account.id} value={account.code}>{account.code} {account.name}</option>
                ))}
              </optgroup>
            )
          })}
        </select>
        <input value={description} onChange={(e) => setTyped(e.target.value)} maxLength={400}
          disabled={busy !== null} aria-label="Description for your books" />
        <Button icon="spark" onClick={askAi} busy={busy === 'ai'} disabled={busy !== null}>Suggest</Button>
        <Button variant="primary" icon="check" onClick={record} busy={busy === 'record'}
          disabled={busy !== null || !accountCode || description.trim() === ''}>
          Record
        </Button>
      </div>
    </article>
  )
}

function ClearingCard() {
  const { clearing, refresh } = useData()
  const toast = useToast()
  const [amount, setAmount] = useState('')
  const [description, setDescription] = useState('Payment processor fees')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  if (!clearing) {
    return <section className="card"><Skeleton /></section>
  }
  const currency = clearing.currency
  const share = clearing.debitsMinor === 0 ? 0 : Math.min(100, (clearing.creditsMinor / clearing.debitsMinor) * 100)

  async function recordFees(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const amountMinor = parseMoney(amount, currency)
    if (amountMinor === null || amountMinor <= 0) {
      setError('Type a plain amount, like 3.20.')
      return
    }
    setBusy(true)
    setError(null)
    try {
      const result = await postJson<{ remainingClearingMinor: number }>('/api/reconciliation/clearing/fees', {
        amountMinor,
        description,
      })
      toast.ok(`Recorded ${formatMoney(amountMinor, currency)} as fees. ` +
        `${formatMoney(result.remainingClearingMinor, currency)} is left in clearing.`)
      setAmount('')
      await refresh()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="card">
      <div className="card-head">
        <h2>Clearing: the processor's waiting room</h2>
        {clearing.balanceMinor === 0 && clearing.debitsMinor > 0 && <span className="chip chip-good">Back to zero</span>}
      </div>
      <div className="clearing-stats">
        <div><span>Charged to customers</span><strong className="money">{formatMoney(clearing.debitsMinor, currency)}</strong></div>
        <div><span>Paid out or recorded</span><strong className="money">{formatMoney(clearing.creditsMinor, currency)}</strong></div>
        <div className="emph"><span>Still waiting</span><strong className="money">{formatMoney(clearing.balanceMinor, currency)}</strong></div>
      </div>
      <div className="meter" role="img" aria-label={`${Math.round(share)}% of charges are accounted for`}>
        <i style={{ width: `${share}%` }} />
      </div>
      <p className="muted small">{clearing.explanation}</p>
      {error && <Notice kind="error">{error}</Notice>}
      <form className="inline-form" onSubmit={recordFees}>
        <input inputMode="decimal" placeholder="Fee amount, e.g. 3.20" value={amount}
          onChange={(e) => setAmount(e.target.value)} disabled={busy} aria-label="Fee amount" />
        <input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={400}
          disabled={busy} aria-label="Description" />
        <Button type="submit" variant="primary" busy={busy} disabled={amount.trim() === ''}>Record fees</Button>
      </form>
    </section>
  )
}

export default function Reconcile() {
  const { me } = useAuth()
  const { exceptions, bankLines, loading, refresh, currency } = useData()
  const toast = useToast()
  const fileInput = useRef<HTMLInputElement | null>(null)
  const [dragging, setDragging] = useState(false)
  const [uploading, setUploading] = useState(false)
  const [matching, setMatching] = useState(false)
  const [problems, setProblems] = useState<{ text: string; details: string[] } | null>(null)
  const [lastRun, setLastRun] = useState<RunResult | null>(null)
  const [presets, setPresets] = useState<Record<string, Suggestion>>({})
  const [suggesting, setSuggesting] = useState(false)

  async function upload(filename: string, text: string) {
    setUploading(true)
    setProblems(null)
    try {
      const result = await api<ImportResult>(`/api/bank-imports?filename=${encodeURIComponent(filename)}`, {
        method: 'POST',
        headers: { 'Content-Type': 'text/csv' },
        body: text,
      })
      toast.ok(`Imported ${result.rowCount} bank lines from ${result.filename}.`)
      await refresh()
    } catch (err) {
      setProblems({ text: errorMessage(err), details: err instanceof ApiError ? err.problems : [] })
    } finally {
      setUploading(false)
    }
  }

  async function handleFiles(files: FileList | null) {
    const file = files?.[0]
    if (!file) {
      return
    }
    if (file.size > 2_000_000) {
      setProblems({ text: 'That file is larger than 2 MB. Please split it into smaller files.', details: [] })
      return
    }
    await upload(file.name, await file.text())
    if (fileInput.current) {
      fileInput.current.value = '' // so the same file can be chosen again
    }
  }

  function handleDrop(event: DragEvent<HTMLDivElement>) {
    event.preventDefault()
    setDragging(false)
    void handleFiles(event.dataTransfer.files)
  }

  async function runMatching() {
    setMatching(true)
    try {
      const result = await postJson<RunResult>('/api/reconciliation/run')
      setLastRun(result)
      await refresh()
    } catch (err) {
      toast.error(errorMessage(err))
    } finally {
      setMatching(false)
    }
  }

  const bank = exceptions?.bankTransactions ?? []
  const ledger = exceptions?.ledgerLines ?? []

  /** Asks for a suggestion for every open bank line at once. They only pre-fill; each is still recorded by hand. */
  async function suggestAll() {
    setSuggesting(true)
    try {
      const result = await postJson<Record<string, Suggestion>>('/api/reconciliation/exceptions/suggestions', {
        bankTransactionIds: bank.slice(0, 25).map((line) => line.id),
      })
      setPresets(result)
      const useful = Object.values(result).filter((s) => s.available)
      const remembered = useful.filter((s) => s.source === 'HISTORY').length
      if (useful.length === 0) {
        toast.info(Object.values(result)[0]?.message ?? 'No suggestions this time. You can still choose accounts yourself.')
      } else {
        toast.ok(`${useful.length} ${useful.length === 1 ? 'suggestion' : 'suggestions'} ready` +
          (remembered > 0 ? `, ${remembered} from your own history.` : '.') + ' Check each, then record.')
      }
    } catch (err) {
      toast.error(errorMessage(err))
    } finally {
      setSuggesting(false)
    }
  }

  return (
    <div className="stack">
      <header className="page-head">
        <div>
          <h1>Reconcile</h1>
          <p className="muted">Bring in the bank's view, match it to your books, and explain whatever is left.</p>
        </div>
      </header>

      <div className="grid-2">
        <section className="card">
          <div className="card-head"><h2><span className="step-no">1</span> Upload a bank statement</h2></div>
          <div
            className={`dropzone ${dragging ? 'dragging' : ''} ${uploading ? 'busy' : ''}`}
            onDragOver={(e) => { e.preventDefault(); setDragging(true) }}
            onDragLeave={() => setDragging(false)}
            onDrop={handleDrop}
            onClick={() => fileInput.current?.click()}
            onKeyDown={(e) => (e.key === 'Enter' || e.key === ' ') && fileInput.current?.click()}
            role="button"
            tabIndex={0}
            aria-label="Upload a bank statement CSV"
          >
            <span className="dropzone-icon">
              {uploading ? <span className="spinner" /> : <Icon name="upload" size={22} />}
            </span>
            <strong>{uploading ? 'Reading your statement…' : dragging ? 'Drop it here' : 'Drop a CSV here, or click to choose'}</strong>
            <small>
              Exports from Indian banks work as they are: Narration, Withdrawal/Deposit columns,
              dates like 24/11/2026 and amounts like 1,23,456.78. Up to 2 MB.
            </small>
            <input ref={fileInput} type="file" accept=".csv,text/csv" hidden
              onChange={(e) => void handleFiles(e.target.files)} />
          </div>
          {problems && (
            <Notice kind="error">
              <p>{problems.text}</p>
              {problems.details.length > 0 && (
                <ul>{problems.details.map((detail, index) => <li key={index}>{detail}</li>)}</ul>
              )}
            </Notice>
          )}
          {bankLines.length === 0 && !loading && (
            <p className="muted small">
              No file handy?{' '}
              <button className="link" disabled={uploading}
                onClick={() => {
                  const sample = sampleStatement(me?.business.country ?? 'IN')
                  void upload(sample.filename, sample.csv)
                }}>
                Try it with a made-up sample statement
              </button>
            </p>
          )}
        </section>

        <section className="card">
          <div className="card-head"><h2><span className="step-no">2</span> Match</h2></div>
          <p className="muted">
            Two careful passes: the bank reference with the same amount, then the same amount within three days,
            and only when there is exactly one candidate. Anything unclear is left for you.
          </p>
          <Button variant="primary" size="lg" icon="play" onClick={runMatching} busy={matching}
            disabled={bankLines.length === 0}>
            Run matching
          </Button>
          {lastRun && (
            <div className="run-result rise">
              <div><strong>{lastRun.matchesCreated}</strong><span>new matches</span></div>
              <div><strong>{lastRun.unmatchedBankTransactions}</strong><span>bank lines left</span></div>
              <div><strong>{lastRun.unmatchedLedgerLines}</strong><span>ledger lines left</span></div>
            </div>
          )}
        </section>
      </div>

      <section className="card">
        <div className="card-head">
          <h2><span className="step-no">3</span> Explain what doesn't match</h2>
          <span className="muted small">{bank.length + ledger.length} open</span>
          <span className="spacer" />
          {bank.length > 1 && (
            <Button icon="spark" onClick={suggestAll} busy={suggesting}>
              Suggest for {bank.length > 25 ? 'the first 25' : `all ${bank.length}`}
            </Button>
          )}
        </div>
        {loading ? (
          <Skeleton lines={4} />
        ) : bank.length + ledger.length === 0 ? (
          <Empty icon="check-circle" title="Nothing left to explain">
            {bankLines.length === 0
              ? 'Upload a statement and run matching. Anything that needs a decision will be listed here.'
              : 'Your books agree with your bank.'}
          </Empty>
        ) : (
          <>
            {bank.length > 0 && (
              <p className="muted">
                In the bank but not in your books. Choose an account (or ask for a suggestion), check it, then record.
              </p>
            )}
            {bank.map((line) => (
              <ExceptionCard key={line.id} line={line} preset={presets[line.id]} onRecorded={refresh} />
            ))}
            {ledger.length > 0 && (
              <>
                <h3>In your books but not in the bank yet</h3>
                {ledger.map((line) => (
                  <article className="exception" key={line.id}>
                    <div className="exception-head">
                      <span className="flow-chip wait">Waiting</span>
                      <div className="row-main">
                        <strong>{line.description}</strong>
                        <small>{formatDay(line.date)}</small>
                      </div>
                      <span className={`money big ${line.amountMinor < 0 ? 'neg' : 'pos'}`}>
                        {formatMoney(line.amountMinor, currency)}
                      </span>
                    </div>
                    <p className="exception-why"><Icon name="info" size={15} /> {line.explanation}</p>
                  </article>
                ))}
              </>
            )}
          </>
        )}
      </section>

      <ClearingCard />
    </div>
  )
}
