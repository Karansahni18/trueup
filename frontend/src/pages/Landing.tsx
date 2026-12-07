import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { useAuth } from '../lib/auth'
import { checkGstin } from '../lib/gstin'
import { useReveal } from '../lib/hooks'
import { formatMoney, rupeesInWords } from '../lib/money'
import { Link } from '../lib/router'
import { useTheme } from '../lib/theme'
import { Icon, Logo } from '../ui/Icon'

// ---------------------------------------------------------------------------------------------
// The live demo. It runs the same two rules as the real matcher, on six made-up lines.

type DemoBank = { id: string; date: string; text: string; ref: string | null; amount: number }
type DemoLedger = { id: string; date: string; text: string; amount: number }

const BANK: DemoBank[] = [
  { id: 'b1', date: '03 Nov', text: 'STRIPE PAYOUT', ref: 'po_7Hk2', amount: 9680000 },
  { id: 'b2', date: '04 Nov', text: 'NEFT CR-MEHTA TEXTILES', ref: null, amount: 12345678 },
  { id: 'b3', date: '05 Nov', text: 'ACH D-AWS INDIA', ref: null, amount: -324560 },
  { id: 'b4', date: '06 Nov', text: 'UPI-KIRAN ELECTRICALS', ref: null, amount: 826000 },
]
const LEDGER: DemoLedger[] = [
  { id: 'l1', date: '03 Nov', text: 'Stripe payout po_7Hk2', amount: 9680000 },
  { id: 'l2', date: '03 Nov', text: 'Invoice 2291 · Mehta Textiles', amount: 12345678 },
  { id: 'l3', date: '05 Nov', text: 'Counter sale #1181', amount: 826000 },
  { id: 'l4', date: '06 Nov', text: 'Counter sale #1184', amount: 826000 },
]
const PAIRS = [
  { bank: 'b1', ledger: 'l1', rule: 'Reference po_7Hk2 + same amount', stage: 1 },
  { bank: 'b2', ledger: 'l2', rule: 'Same amount, 1 day apart, only candidate', stage: 2 },
]
const CATEGORIES = ['Software & hosting', 'Office rent', 'Bank charges']

type Line = { x1: number; y1: number; x2: number; y2: number; key: string }

function MatchDemo() {
  const [stage, setStage] = useState(0) // 0 idle, 1 references, 2 amount+date, 3 finished
  const [recorded, setRecorded] = useState<string | null>(null)
  const [lines, setLines] = useState<Line[]>([])
  const board = useRef<HTMLDivElement | null>(null)
  const rows = useRef<Record<string, HTMLElement | null>>({})
  const timers = useRef<number[]>([])

  const matchedBank = (id: string) => PAIRS.some((pair) => pair.bank === id && pair.stage <= stage)
  const matchedLedger = (id: string) => PAIRS.some((pair) => pair.ledger === id && pair.stage <= stage)

  const measure = useCallback(() => {
    const frame = board.current?.getBoundingClientRect()
    if (!frame) {
      return
    }
    const next: Line[] = []
    for (const pair of PAIRS) {
      const from = rows.current[pair.bank]?.getBoundingClientRect()
      const to = rows.current[pair.ledger]?.getBoundingClientRect()
      if (pair.stage <= stage && from && to) {
        next.push({
          key: pair.bank,
          x1: from.right - frame.left,
          y1: from.top + from.height / 2 - frame.top,
          x2: to.left - frame.left,
          y2: to.top + to.height / 2 - frame.top,
        })
      }
    }
    setLines(next)
  }, [stage])

  useLayoutEffect(() => {
    measure()
    window.addEventListener('resize', measure)
    return () => window.removeEventListener('resize', measure)
  }, [measure])

  useEffect(() => () => timers.current.forEach((timer) => window.clearTimeout(timer)), [])

  function run() {
    setRecorded(null)
    setStage(0)
    timers.current.forEach((timer) => window.clearTimeout(timer))
    timers.current = [
      window.setTimeout(() => setStage(1), 350),
      window.setTimeout(() => setStage(2), 1300),
      window.setTimeout(() => setStage(3), 2200),
    ]
  }

  const done = stage === 3
  const matchedCount = PAIRS.filter((pair) => pair.stage <= stage).length + (recorded ? 1 : 0)
  const status =
    stage === 0 ? 'Press run to match the bank against the books.'
    : stage === 1 ? 'Pass 1 · the bank reference appears in the books, and the amount is equal.'
    : stage === 2 ? 'Pass 2 · same amount within three days, and only one candidate.'
    : 'Done. Two matched with certainty. Two left for a person, with reasons.'

  return (
    <div className="demo" aria-label="Interactive matching demo">
      <div className="demo-bar">
        <span className="demo-dots"><i /><i /><i /></span>
        <span className="demo-title">Reconcile · November</span>
        <span className="demo-score"><b>{matchedCount}</b> of {BANK.length} explained</span>
      </div>

      <div className="demo-board" ref={board}>
        <svg className="demo-lines" aria-hidden="true">
          {lines.map((line) => {
            const bend = (line.x2 - line.x1) / 2
            return (
              <path key={line.key}
                d={`M${line.x1},${line.y1} C${line.x1 + bend},${line.y1} ${line.x2 - bend},${line.y2} ${line.x2},${line.y2}`} />
            )
          })}
        </svg>

        <div className="demo-col">
          <h4><Icon name="bank" size={15} /> Bank statement</h4>
          {BANK.map((line) => {
            const matched = matchedBank(line.id)
            const isRecorded = recorded !== null && line.id === 'b3'
            const open = done && !matched && !isRecorded
            return (
              <div key={line.id} ref={(element) => { rows.current[line.id] = element }}
                className={`demo-row ${matched || isRecorded ? 'matched' : ''} ${open ? 'open' : ''}`}>
                <div>
                  <strong>{line.text}{line.ref ? <em> {line.ref}</em> : null}</strong>
                  <small>{line.date}</small>
                </div>
                <span className={`money ${line.amount < 0 ? 'neg' : ''}`}>{formatMoney(line.amount, 'INR')}</span>
                {open && line.id === 'b3' && (
                  <div className="demo-fix">
                    <p>Nothing in the books has this amount. Where does it belong?</p>
                    <div>
                      {CATEGORIES.map((category) => (
                        <button key={category} onClick={() => setRecorded(category)}>{category}</button>
                      ))}
                    </div>
                  </div>
                )}
                {open && line.id === 'b4' && (
                  <div className="demo-fix">
                    <p>Two sales of ₹8,260 fit. TrueUp never guesses, so this one waits for you.</p>
                  </div>
                )}
                {isRecorded && <div className="demo-fix good"><p><Icon name="check" size={14} /> Recorded under {recorded}, by you.</p></div>}
              </div>
            )
          })}
        </div>

        <div className="demo-col">
          <h4><Icon name="book" size={15} /> Your books</h4>
          {LEDGER.map((line) => {
            const pair = PAIRS.find((p) => p.ledger === line.id && p.stage <= stage)
            const ambiguous = done && (line.id === 'l3' || line.id === 'l4')
            return (
              <div key={line.id} ref={(element) => { rows.current[line.id] = element }}
                className={`demo-row ${matchedLedger(line.id) ? 'matched' : ''} ${ambiguous ? 'open' : ''}`}>
                <div>
                  <strong>{line.text}</strong>
                  <small>{line.date}{pair ? ` · ${pair.rule}` : ambiguous ? ' · one of two candidates' : ''}</small>
                </div>
                <span className="money">{formatMoney(line.amount, 'INR')}</span>
              </div>
            )
          })}
        </div>
      </div>

      <div className="demo-foot">
        <p aria-live="polite">{status}</p>
        <button className="btn btn-primary btn-md" onClick={run}>
          <Icon name={stage === 0 ? 'play' : 'refresh'} />
          <span>{stage === 0 ? 'Run matching' : 'Run again'}</span>
        </button>
      </div>
    </div>
  )
}

// ---------------------------------------------------------------------------------------------
// Two small tools people can play with, both using the same code the app uses.

function RupeePlayground() {
  const [text, setText] = useState('12345678')
  const rupees = Number(text || '0')
  return (
    <div className="play">
      <label htmlFor="rupee-play">Type any amount</label>
      <div className="play-input">
        <span>₹</span>
        <input id="rupee-play" inputMode="numeric" value={text}
          onChange={(e) => setText(e.target.value.replace(/\D/g, '').slice(0, 12))} />
      </div>
      <output>
        <strong>{formatMoney(rupees * 100, 'INR')}</strong>
        <span>{rupeesInWords(rupees) || 'zero'} rupees</span>
      </output>
    </div>
  )
}

function GstinPlayground() {
  const [text, setText] = useState('27AAPFU0939F1ZV')
  const result = checkGstin(text)
  return (
    <div className="play">
      <label htmlFor="gstin-play">Try a GSTIN (change one character)</label>
      <div className="play-input mono">
        <input id="gstin-play" value={text} spellCheck={false}
          onChange={(e) => setText(e.target.value.toUpperCase().replace(/[^0-9A-Z]/g, '').slice(0, 15))} />
      </div>
      <output className={result.state === 'valid' ? 'good' : result.state === 'invalid' ? 'bad' : ''}>
        {result.state === 'valid' && <><strong><Icon name="check-circle" size={16} /> Valid</strong><span>{result.region} · PAN {result.pan}</span></>}
        {result.state === 'invalid' && <><strong><Icon name="alert" size={16} /> Not valid</strong><span>{result.hint}</span></>}
        {result.state === 'typing' && <span>{result.hint}</span>}
        {result.state === 'empty' && <span>15 characters, checked as you type.</span>}
      </output>
    </div>
  )
}

function Reveal({ children, className = '' }: { children: ReactNode; className?: string }) {
  const ref = useReveal<HTMLDivElement>()
  return <div ref={ref} className={`reveal ${className}`}>{children}</div>
}

const STEPS = [
  { icon: 'upload', title: 'Bring in the bank', text: 'Drop the CSV your bank gives you. Account details on top, Narration columns, 24/11/2026 dates and 1,23,456.78 amounts are all read as they are.' },
  { icon: 'link', title: 'Match without guessing', text: 'First by reference and amount, then by amount and date, and only when there is exactly one candidate.' },
  { icon: 'spark', title: 'Explain the rest', text: 'Every leftover line says why it did not match. An AI can suggest the account; it never writes to your books.' },
  { icon: 'check-circle', title: 'Trued up', text: 'You confirm, the entry is posted, and clearing returns to zero. The books now agree with the bank.' },
]

const FEATURES = [
  { icon: 'book', title: 'A real double-entry ledger', text: 'Debits must equal credits, and the database itself refuses an entry that does not balance. Posted entries cannot be edited.' },
  { icon: 'rupee', title: 'Whole paise, never decimals', text: 'Money is stored as whole minor units, so 0.1 + 0.2 problems cannot happen. Rupees are shown with lakh and crore grouping.' },
  { icon: 'link', title: 'Payment events, counted once', text: 'Signed Stripe webhooks are verified on the raw bytes and stored once, even if ten copies arrive in the same instant.' },
  { icon: 'spark', title: 'AI that only suggests', text: 'Bank text is treated as untrusted input. The model must pick from your own accounts, and a person always presses Record.' },
  { icon: 'building', title: 'Each business sealed off', text: 'Every row belongs to one business, checked from the verified token and again by the database. Other businesses simply do not exist.' },
  { icon: 'file', title: 'Honest about what is left', text: 'Ambiguous lines are never forced into a match. They wait, with a plain-English reason, for someone to decide.' },
]

const SECURITY = [
  ['One-time codes done properly', 'Six digits, minutes to live, five guesses, stored only as a keyed hash, a handful per hour.'],
  ['Google sign-in with PKCE', 'The OAuth 2.0 authorization-code flow with state, nonce and a fully verified ID token.'],
  ['Sessions you can end', 'Short access tokens in memory, a rotating refresh cookie scripts cannot read, and reuse detection.'],
  ['Lock-out and rate limits', 'Wrong passwords lock the account for a while. Unknown emails behave exactly the same.'],
  ['Cross-site requests refused', 'SameSite cookies plus an origin check on every state-changing request.'],
  ['A security log for you', 'Every sign-in, new device and password change, visible in your settings.'],
]

export default function Landing() {
  const { status } = useAuth()
  const [theme, toggleTheme] = useTheme()
  const signedIn = status === 'signedIn'

  return (
    <div className="landing">
      <header className="landing-nav">
        <Link to="/" className="brand"><Logo /><span>TrueUp</span></Link>
        <nav aria-label="Sections">
          <a href="#how">How it works</a>
          <a href="#features">What's inside</a>
          <a href="#india">Made for India</a>
          <a href="#security">Security</a>
        </nav>
        <span className="spacer" />
        <button className="icon-button" onClick={toggleTheme} aria-label="Switch between light and dark">
          <Icon name={theme === 'dark' ? 'sun' : 'moon'} />
        </button>
        {signedIn ? (
          <Link to="/app" className="btn btn-primary btn-md"><span>Open dashboard</span><Icon name="arrow" /></Link>
        ) : (
          <>
            <Link to="/sign-in" className="btn btn-ghost btn-md hide-small"><span>Sign in</span></Link>
            <Link to="/sign-up" className="btn btn-primary btn-md"><span>Get started</span></Link>
          </>
        )}
      </header>

      <section className="hero">
        <div className="hero-glow" aria-hidden="true" />
        <div className="hero-copy">
          <span className="eyebrow"><i /> Reconciliation and ledger for small businesses</span>
          <h1>Your bank and your books, <em>trued up.</em></h1>
          <p>
            TrueUp matches every bank line to your ledger, explains anything that doesn't fit in plain English,
            and lets you fix it in one tap. Built in India, in rupees, for the way Indian banks actually export.
          </p>
          <div className="hero-actions">
            <Link to={signedIn ? '/app' : '/sign-up'} className="btn btn-primary btn-lg">
              <span>{signedIn ? 'Open dashboard' : 'Start with your phone number'}</span><Icon name="arrow" />
            </Link>
            <a href="#how" className="btn btn-secondary btn-lg"><span>See how it works</span></a>
          </div>
          <ul className="hero-proof">
            <li><Icon name="check" size={15} /> No password to remember</li>
            <li><Icon name="check" size={15} /> ₹, lakh and crore</li>
            <li><Icon name="check" size={15} /> GSTIN checked instantly</li>
          </ul>
        </div>
        <MatchDemo />
      </section>

      <section className="band" id="how">
        <Reveal className="section-head">
          <h2>From statement to settled in four steps</h2>
          <p>No spreadsheets, no ticking lines off by hand.</p>
        </Reveal>
        <div className="how">
          {STEPS.map((step, index) => (
            <Reveal key={step.title} className={`how-step d${index}`}>
              <span className="how-no">{index + 1}</span>
              <span className="how-icon"><Icon name={step.icon} size={22} /></span>
              <h3>{step.title}</h3>
              <p>{step.text}</p>
            </Reveal>
          ))}
        </div>
      </section>

      <section className="band" id="features">
        <Reveal className="section-head">
          <h2>Careful where it counts</h2>
          <p>Accounting software should be boring in the right places.</p>
        </Reveal>
        <div className="bento">
          {FEATURES.map((feature, index) => (
            <Reveal key={feature.title} className={`bento-card d${index % 3}`}>
              <span className="bento-icon"><Icon name={feature.icon} size={20} /></span>
              <h3>{feature.title}</h3>
              <p>{feature.text}</p>
            </Reveal>
          ))}
        </div>
      </section>

      <section className="band india" id="india">
        <Reveal className="section-head">
          <h2>Made for how India does business</h2>
          <p>Try both of these. They run the same code the app uses.</p>
        </Reveal>
        <div className="india-grid">
          <Reveal className="india-card">
            <h3>Rupees, the way you say them</h3>
            <p>Lakh and crore grouping everywhere, stored as whole paise underneath.</p>
            <RupeePlayground />
          </Reveal>
          <Reveal className="india-card d1">
            <h3>GSTIN, checked as you type</h3>
            <p>The 15th character is a checksum of the other 14, so a typo is caught on the spot.</p>
            <GstinPlayground />
          </Reveal>
          <Reveal className="india-card d2 india-list">
            <h3>And the everyday details</h3>
            <ul>
              <li><Icon name="phone" size={16} /> Sign in with your mobile number and an SMS code, +91 first</li>
              <li><Icon name="file" size={16} /> Statement exports with Narration, Chq./Ref.No., Withdrawal Amt. and Deposit Amt.</li>
              <li><Icon name="clock" size={16} /> 03/04/2026 read as 3 April, not 4 March</li>
              <li><Icon name="bank" size={16} /> UPI, NEFT, IMPS and ACH narrations kept exactly as the bank wrote them</li>
              <li><Icon name="building" size={16} /> Works for businesses in 35 other countries too, each in its own currency</li>
            </ul>
          </Reveal>
        </div>
      </section>

      <section className="band" id="security">
        <Reveal className="section-head">
          <h2>Security you can check for yourself</h2>
          <p>Nothing here is a promise about the future. It is what the code does today.</p>
        </Reveal>
        <div className="security-grid">
          {SECURITY.map(([title, text], index) => (
            <Reveal key={title} className={`security-item d${index % 3}`}>
              <span><Icon name="shield" size={18} /></span>
              <div>
                <h3>{title}</h3>
                <p>{text}</p>
              </div>
            </Reveal>
          ))}
        </div>
      </section>

      <section className="cta">
        <Reveal>
          <h2>Close the books with a clear head.</h2>
          <p>Create an account with your phone number. It takes under a minute.</p>
          <Link to={signedIn ? '/app' : '/sign-up'} className="btn btn-primary btn-lg">
            <span>{signedIn ? 'Open dashboard' : 'Get started free'}</span><Icon name="arrow" />
          </Link>
        </Reveal>
      </section>

      <footer className="landing-foot">
        <span className="brand"><Logo size={22} /><span>TrueUp</span></span>
        <span className="muted">Payment reconciliation and double-entry ledger. Made in India.</span>
        <span className="spacer" />
        <Link to="/sign-in">Sign in</Link>
        <a href="https://github.com/Karansahni18/trueup" rel="noreferrer">Source</a>
      </footer>
    </div>
  )
}
