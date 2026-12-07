import { useEffect, useMemo, useState } from 'react'
import { api, errorMessage } from '../lib/api'
import { useAuth } from '../lib/auth'
import { formatDay, formatDayShort, greeting } from '../lib/format'
import { useCountUp } from '../lib/hooks'
import { formatMoney, formatMoneyCompact } from '../lib/money'
import { Link } from '../lib/router'
import type { BankTransaction, Briefing } from '../lib/types'
import { Icon } from '../ui/Icon'
import { Button, Notice, Skeleton } from '../ui/controls'
import { useData } from './data'

function Donut({ percent }: { percent: number }) {
  const shown = useCountUp(percent)
  const radius = 34
  const around = 2 * Math.PI * radius
  return (
    <div className="donut">
      <svg viewBox="0 0 84 84" aria-hidden="true">
        <circle cx="42" cy="42" r={radius} className="donut-track" />
        <circle cx="42" cy="42" r={radius} className="donut-value"
          strokeDasharray={around} strokeDashoffset={around * (1 - shown / 100)} />
      </svg>
      <strong>{shown}%</strong>
    </div>
  )
}

type DayFlow = { date: string; inMinor: number; outMinor: number }

function cashFlow(lines: BankTransaction[]): DayFlow[] {
  const byDay = new Map<string, DayFlow>()
  for (const line of lines) {
    const day = byDay.get(line.date) ?? { date: line.date, inMinor: 0, outMinor: 0 }
    if (line.amountMinor >= 0) {
      day.inMinor += line.amountMinor
    } else {
      day.outMinor -= line.amountMinor
    }
    byDay.set(line.date, day)
  }
  return [...byDay.values()].sort((a, b) => a.date.localeCompare(b.date)).slice(-14)
}

function CashFlowChart({ days, currency }: { days: DayFlow[]; currency: string }) {
  const [hover, setHover] = useState<number | null>(null)
  const peak = Math.max(1, ...days.map((d) => Math.max(d.inMinor, d.outMinor)))
  const focus = hover === null ? null : days[hover]
  return (
    <div className="flow">
      <div className="flow-legend">
        <span><i className="dot dot-in" /> Money in</span>
        <span><i className="dot dot-out" /> Money out</span>
        <span className="flow-readout" aria-live="polite">
          {focus
            ? `${formatDay(focus.date)} · in ${formatMoney(focus.inMinor, currency)} · out ${formatMoney(focus.outMinor, currency)}`
            : 'Hover or tap a day for its totals'}
        </span>
      </div>
      <div className="flow-bars" onMouseLeave={() => setHover(null)}>
        {days.map((day, index) => (
          <button key={day.date} className={`flow-day ${hover === index ? 'active' : ''}`}
            onMouseEnter={() => setHover(index)} onFocus={() => setHover(index)} onClick={() => setHover(index)}
            aria-label={`${formatDay(day.date)}: in ${formatMoney(day.inMinor, currency)}, out ${formatMoney(day.outMinor, currency)}`}>
            <span className="flow-pair">
              <i className="bar bar-in" style={{ height: `${(day.inMinor / peak) * 100}%` }} />
              <i className="bar bar-out" style={{ height: `${(day.outMinor / peak) * 100}%` }} />
            </span>
            <small>{formatDayShort(day.date)}</small>
          </button>
        ))}
      </div>
    </div>
  )
}

/** A few sentences on the last 30 days. The facts come first; an AI may reword them on request. */
function BriefingCard({ version }: { version: number }) {
  const [briefing, setBriefing] = useState<Briefing | null>(null)
  const [wording, setWording] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    const timer = window.setTimeout(() => {
      api<Briefing>('/api/insights/briefing')
        .then((result) => !cancelled && setBriefing(result))
        .catch((err) => !cancelled && setError(errorMessage(err)))
    }, 0)
    return () => {
      cancelled = true
      window.clearTimeout(timer)
    }
  }, [version])

  async function askAi() {
    setWording(true)
    setError(null)
    try {
      setBriefing(await api<Briefing>('/api/insights/briefing?ai=true'))
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setWording(false)
    }
  }

  return (
    <section className="card briefing">
      <div className="card-head">
        <h2>
          <Icon name={briefing?.source === 'AI' ? 'spark' : 'file'} /> Your last 30 days
          {briefing?.source === 'AI' && <span className="chip">Worded by AI</span>}
        </h2>
        {briefing?.period && <span className="muted small">{briefing.period}</span>}
      </div>
      {error && <Notice kind="error">{error}</Notice>}
      {!briefing ? <Skeleton lines={3} /> : (
        <>
          <ul className="briefing-list" key={briefing.source}>
            {briefing.bullets.map((bullet, index) => (
              <li key={index} style={{ animationDelay: `${index * 70}ms` }}>{bullet}</li>
            ))}
          </ul>
          {briefing.note && <p className="muted small">{briefing.note}</p>}
          <div className="briefing-foot">
            {briefing.source === 'AI' ? (
              <small>Every figure above was checked against your books. A sentence with any other number is removed.</small>
            ) : (
              <small>These sentences are worked out from your books by fixed rules.</small>
            )}
            {briefing.aiAvailable && briefing.period && (
              <Button size="sm" icon="spark" onClick={askAi} busy={wording}>
                {briefing.source === 'AI' ? 'Reword again' : 'Have AI reword this'}
              </Button>
            )}
          </div>
        </>
      )}
    </section>
  )
}

export default function Overview() {
  const { me } = useAuth()
  const { matches, exceptions, clearing, bankLines, currency, loading, error } = useData()

  const unmatchedBank = exceptions?.bankTransactions.length ?? 0
  const unmatchedLedger = exceptions?.ledgerLines.length ?? 0
  const attention = unmatchedBank + unmatchedLedger
  const total = matches.length + unmatchedBank
  const matchRate = total === 0 ? 0 : Math.round((matches.length / total) * 100)
  const days = useMemo(() => cashFlow(bankLines), [bankLines])
  const moneyIn = bankLines.filter((l) => l.amountMinor > 0).reduce((sum, l) => sum + l.amountMinor, 0)
  const moneyOut = bankLines.filter((l) => l.amountMinor < 0).reduce((sum, l) => sum - l.amountMinor, 0)
  const linesShown = useCountUp(bankLines.length)
  const attentionShown = useCountUp(attention)

  const steps = [
    { done: bankLines.length > 0, title: 'Upload a bank statement', text: 'A CSV export straight from your bank works.' },
    { done: matches.length > 0, title: 'Run matching', text: 'Bank lines are paired with your books, never guessed.' },
    { done: bankLines.length > 0 && unmatchedBank === 0, title: 'Explain what is left', text: 'Pick an account for each unmatched bank line.' },
    {
      done: bankLines.length > 0 && attention === 0 && (clearing?.balanceMinor ?? 0) === 0,
      title: 'Trued up',
      text: 'Nothing unexplained on either side, and nothing waiting with the payment processor.',
    },
  ]
  const nextStep = steps.findIndex((step) => !step.done)
  const firstName = me?.fullName?.split(' ')[0]

  if (loading) {
    return (
      <div className="stack">
        <div className="card"><Skeleton lines={2} /></div>
        <div className="card"><Skeleton lines={5} /></div>
      </div>
    )
  }

  return (
    <div className="stack">
      <header className="page-head">
        <div>
          <h1>{greeting()}{firstName ? `, ${firstName}` : ''}</h1>
          <p className="muted">
            {bankLines.length === 0
              ? `${me?.business.name} is set up in ${currency}. Bring in a bank statement to begin.`
              : attention === 0
                ? 'Everything imported so far is explained. Your books agree with the bank.'
                : `${attention} ${attention === 1 ? 'line needs' : 'lines need'} your attention.`}
          </p>
        </div>
        <Link to="/app/reconcile" className="btn btn-primary btn-md">
          <Icon name={bankLines.length === 0 ? 'upload' : 'link'} />
          <span>{bankLines.length === 0 ? 'Upload a statement' : 'Reconcile'}</span>
        </Link>
      </header>

      {error && <Notice kind="error">{error}</Notice>}

      <section className="kpis">
        <article className="kpi kpi-feature">
          <Donut percent={matchRate} />
          <div>
            <span className="kpi-label">Match rate</span>
            <p>{matches.length} of {total} bank lines agree with your books</p>
          </div>
        </article>
        <article className="kpi">
          <span className="kpi-label"><Icon name="bank" size={15} /> Bank lines</span>
          <strong>{linesShown}</strong>
          <p>imported and kept safe</p>
        </article>
        <article className={`kpi ${attention > 0 ? 'kpi-warn' : 'kpi-good'}`}>
          <span className="kpi-label"><Icon name={attention > 0 ? 'alert' : 'check-circle'} size={15} /> Needs attention</span>
          <strong>{attentionShown}</strong>
          <p>{attention > 0 ? `${unmatchedBank} in the bank, ${unmatchedLedger} in the books` : 'nothing left to explain'}</p>
        </article>
        <article className="kpi">
          <span className="kpi-label"><Icon name="clock" size={15} /> Waiting in clearing</span>
          <strong className="money">{clearing ? formatMoneyCompact(clearing.balanceMinor, clearing.currency) : '-'}</strong>
          <p>held by the payment processor</p>
        </article>
      </section>

      <BriefingCard version={bankLines.length + matches.length} />

      <div className="grid-2">
        <section className="card">
          <div className="card-head">
            <h2>Cash in and out</h2>
            <span className="muted small">
              In {formatMoneyCompact(moneyIn, currency)} · Out {formatMoneyCompact(moneyOut, currency)}
            </span>
          </div>
          {days.length === 0 ? (
            <p className="muted pad">Your daily money in and out will be drawn here after the first import.</p>
          ) : (
            <CashFlowChart days={days} currency={currency} />
          )}
        </section>

        <section className="card">
          <div className="card-head">
            <h2>Getting to "trued up"</h2>
            <span className="muted small">{steps.filter((s) => s.done).length} of {steps.length}</span>
          </div>
          <ol className="steps">
            {steps.map((step, index) => (
              <li key={step.title} className={step.done ? 'done' : index === nextStep ? 'next' : ''}>
                <span className="step-mark">{step.done ? <Icon name="check" size={14} /> : index + 1}</span>
                <div>
                  <strong>{step.title}</strong>
                  <p>{step.text}</p>
                </div>
              </li>
            ))}
          </ol>
        </section>
      </div>

      <section className="card">
        <div className="card-head">
          <h2>Latest matches</h2>
          <Link to="/app/matches" className="link">See all <Icon name="arrow" size={14} /></Link>
        </div>
        {matches.length === 0 ? (
          <p className="muted pad">No matches yet. They appear here as soon as a bank line agrees with your books.</p>
        ) : (
          <ul className="rows">
            {matches.slice(0, 5).map((match) => (
              <li key={match.id}>
                <span className="row-mark"><Icon name="check" size={14} /></span>
                <div className="row-main">
                  <strong>{match.bankDescription}</strong>
                  <small>{formatDay(match.bankDate)} · {match.ledgerDescription}</small>
                </div>
                <span className={`money ${match.amountMinor < 0 ? 'neg' : 'pos'}`}>
                  {formatMoney(match.amountMinor, currency)}
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  )
}
