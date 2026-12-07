import { useMemo, useState } from 'react'
import type { FormEvent } from 'react'
import { errorMessage, postJson } from '../lib/api'
import { formatDay } from '../lib/format'
import { formatMoney } from '../lib/money'
import { Link } from '../lib/router'
import { useToast } from '../lib/toast'
import type { Account } from '../lib/types'
import { Icon } from '../ui/Icon'
import { Button, Empty, Field, Notice, Skeleton } from '../ui/controls'
import { useData } from './data'

const RULES: Record<string, { label: string; text: string }> = {
  REFERENCE: { label: 'Reference', text: 'The bank reference appears in your books and the amount is equal.' },
  AMOUNT_AND_DATE: { label: 'Amount + date', text: 'Same amount within three days, and the only candidate.' },
  MANUAL: { label: 'Recorded by a person', text: 'Someone chose the account and recorded it.' },
}

function SearchBox({ value, onChange, placeholder }: { value: string; onChange: (v: string) => void; placeholder: string }) {
  return (
    <label className="search-box">
      <Icon name="search" size={16} />
      <input value={value} onChange={(e) => onChange(e.target.value)} placeholder={placeholder} aria-label={placeholder} />
      {value && (
        <button className="icon-button" onClick={() => onChange('')} aria-label="Clear search" type="button">
          <Icon name="x" size={14} />
        </button>
      )}
    </label>
  )
}

function Pills<T extends string>({ value, onChange, options }: {
  value: T; onChange: (v: T) => void; options: { value: T; label: string; count?: number }[]
}) {
  return (
    <div className="pills" role="group">
      {options.map((option) => (
        <button key={option.value} type="button" className={option.value === value ? 'active' : ''}
          aria-pressed={option.value === value} onClick={() => onChange(option.value)}>
          {option.label}
          {option.count !== undefined && <b>{option.count}</b>}
        </button>
      ))}
    </div>
  )
}

export function Matches() {
  const { matches, currency, loading } = useData()
  const [query, setQuery] = useState('')
  const [rule, setRule] = useState<'ALL' | 'REFERENCE' | 'AMOUNT_AND_DATE' | 'MANUAL'>('ALL')

  const shown = useMemo(() => {
    const q = query.trim().toLowerCase()
    return matches.filter(
      (match) =>
        (rule === 'ALL' || match.rule === rule) &&
        (!q || (match.bankDescription + ' ' + match.ledgerDescription).toLowerCase().includes(q)),
    )
  }, [matches, query, rule])
  const count = (key: string) => matches.filter((match) => match.rule === key).length

  return (
    <div className="stack">
      <header className="page-head">
        <div>
          <h1>Matches</h1>
          <p className="muted">Every bank line that agrees with your books, and the rule that paired them.</p>
        </div>
      </header>
      <section className="card">
        <div className="toolbar">
          <SearchBox value={query} onChange={setQuery} placeholder="Search matches" />
          <Pills value={rule} onChange={setRule} options={[
            { value: 'ALL', label: 'All', count: matches.length },
            { value: 'REFERENCE', label: 'Reference', count: count('REFERENCE') },
            { value: 'AMOUNT_AND_DATE', label: 'Amount + date', count: count('AMOUNT_AND_DATE') },
            { value: 'MANUAL', label: 'By a person', count: count('MANUAL') },
          ]} />
        </div>
        {loading ? <Skeleton lines={5} /> : matches.length === 0 ? (
          <Empty icon="link" title="No matches yet">
            Upload a statement and run matching on the <Link to="/app/reconcile" className="link">Reconcile</Link> page.
          </Empty>
        ) : shown.length === 0 ? (
          <Empty icon="search" title="Nothing matches that search" />
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Bank line</th>
                  <th>In your books</th>
                  <th>How</th>
                  <th className="num">Confidence</th>
                  <th className="num">Amount</th>
                </tr>
              </thead>
              <tbody>
                {shown.map((match) => (
                  <tr key={match.id}>
                    <td><strong>{match.bankDescription}</strong><small>{formatDay(match.bankDate)}</small></td>
                    <td>{match.ledgerDescription}<small>{formatDay(match.ledgerDate)}</small></td>
                    <td>
                      <span className={`chip rule-${match.rule.toLowerCase()}`} title={RULES[match.rule]?.text}>
                        {RULES[match.rule]?.label ?? match.rule}
                      </span>
                    </td>
                    <td className="num">
                      <span className="confidence" title={`${match.confidence}%`}>
                        <i style={{ width: `${match.confidence}%` }} />
                      </span>
                      {match.confidence}%
                    </td>
                    <td className={`num money ${match.amountMinor < 0 ? 'neg' : 'pos'}`}>
                      {formatMoney(match.amountMinor, currency)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  )
}

export function BankLines() {
  const { bankLines, exceptions, loading } = useData()
  const [query, setQuery] = useState('')
  const [direction, setDirection] = useState<'ALL' | 'IN' | 'OUT' | 'OPEN'>('ALL')
  const open = useMemo(() => new Set(exceptions?.bankTransactions.map((line) => line.id)), [exceptions])

  const shown = useMemo(() => {
    const q = query.trim().toLowerCase()
    return bankLines.filter(
      (line) =>
        (direction === 'ALL' ||
          (direction === 'IN' && line.amountMinor > 0) ||
          (direction === 'OUT' && line.amountMinor < 0) ||
          (direction === 'OPEN' && open.has(line.id))) &&
        (!q || (line.description + ' ' + (line.reference ?? '')).toLowerCase().includes(q)),
    )
  }, [bankLines, query, direction, open])

  return (
    <div className="stack">
      <header className="page-head">
        <div>
          <h1>Bank lines</h1>
          <p className="muted">The latest 200 lines imported from your statements, exactly as the bank wrote them.</p>
        </div>
      </header>
      <section className="card">
        <div className="toolbar">
          <SearchBox value={query} onChange={setQuery} placeholder="Search description or reference" />
          <Pills value={direction} onChange={setDirection} options={[
            { value: 'ALL', label: 'All', count: bankLines.length },
            { value: 'IN', label: 'Money in' },
            { value: 'OUT', label: 'Money out' },
            { value: 'OPEN', label: 'Needs attention', count: open.size },
          ]} />
        </div>
        {loading ? <Skeleton lines={5} /> : bankLines.length === 0 ? (
          <Empty icon="bank" title="Nothing imported yet">
            Upload your first statement on the <Link to="/app/reconcile" className="link">Reconcile</Link> page.
          </Empty>
        ) : shown.length === 0 ? (
          <Empty icon="search" title="Nothing matches that filter" />
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>Date</th><th>Description</th><th>Reference</th><th>Status</th><th className="num">Amount</th></tr>
              </thead>
              <tbody>
                {shown.map((line) => (
                  <tr key={line.id}>
                    <td className="nowrap">{formatDay(line.date)}</td>
                    <td><strong>{line.description}</strong></td>
                    <td className="mono-cell">{line.reference ?? '-'}</td>
                    <td>
                      {open.has(line.id)
                        ? <span className="chip chip-warn">Needs attention</span>
                        : <span className="chip">Imported</span>}
                    </td>
                    <td className={`num money ${line.amountMinor < 0 ? 'neg' : 'pos'}`}>
                      {formatMoney(line.amountMinor, line.currency)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  )
}

const TYPE_INFO: Record<string, { label: string; text: string }> = {
  ASSET: { label: 'Assets', text: 'What the business has: money in the bank, money on its way.' },
  LIABILITY: { label: 'Liabilities', text: 'What the business owes.' },
  EQUITY: { label: 'Equity', text: "The owner's stake: money put in or taken out." },
  REVENUE: { label: 'Income', text: 'What the business earns.' },
  EXPENSE: { label: 'Expenses', text: 'What the business spends to run.' },
}

export function Accounts() {
  const { accounts, loading, refresh } = useData()
  const toast = useToast()
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [type, setType] = useState<'EXPENSE' | 'REVENUE'>('EXPENSE')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function add(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const created = await postJson<Account>('/api/accounts', { code, name, type })
      toast.ok(`Added ${created.code} ${created.name}.`)
      setCode('')
      setName('')
      await refresh()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="stack">
      <header className="page-head">
        <div>
          <h1>Accounts</h1>
          <p className="muted">Your chart of accounts: the labelled boxes every rupee is recorded in.</p>
        </div>
      </header>
      <div className="grid-2 grid-wide-left">
        <section className="card">
          {loading ? <Skeleton lines={6} /> : ['ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'EXPENSE'].map((group) => {
            const list = accounts.filter((account) => account.type === group)
            if (list.length === 0) {
              return null
            }
            return (
              <div className="account-group" key={group}>
                <h3>{TYPE_INFO[group].label} <span className="muted small">{TYPE_INFO[group].text}</span></h3>
                <ul className="rows">
                  {list.map((account) => (
                    <li key={account.id}>
                      <span className="account-code">{account.code}</span>
                      <div className="row-main"><strong>{account.name}</strong></div>
                      <span className="chip">{account.currency}</span>
                    </li>
                  ))}
                </ul>
              </div>
            )
          })}
        </section>
        <section className="card">
          <div className="card-head"><h2>Add an account</h2></div>
          <p className="muted">Add the categories you actually use, like Rent, Salaries or Software.</p>
          {error && <Notice kind="error">{error}</Notice>}
          <form onSubmit={add}>
            <div className="field">
              <label>Kind</label>
              <Pills value={type} onChange={setType} options={[
                { value: 'EXPENSE', label: 'Expense' }, { value: 'REVENUE', label: 'Income' },
              ]} />
            </div>
            <Field label="Code" value={code} onChange={(e) => setCode(e.target.value)} maxLength={30}
              placeholder={type === 'EXPENSE' ? '5200' : '4100'} required className="mono"
              hint="A short number you pick. Expenses usually start with 5, income with 4." />
            <Field label="Name" value={name} onChange={(e) => setName(e.target.value)} maxLength={200}
              placeholder={type === 'EXPENSE' ? 'Office rent' : 'Service income'} required />
            <Button type="submit" variant="primary" icon="plus" busy={busy} disabled={!code.trim() || !name.trim()}>
              Add account
            </Button>
          </form>
        </section>
      </div>
    </div>
  )
}
