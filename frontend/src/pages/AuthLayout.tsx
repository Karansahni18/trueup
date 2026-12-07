import type { ReactNode } from 'react'
import { Link } from '../lib/router'
import { useTheme } from '../lib/theme'
import { Icon, Logo } from '../ui/Icon'

const POINTS = [
  { icon: 'lock', title: 'No password needed', text: 'Sign in with a one-time code or Google. Add a password later only if you want one.' },
  { icon: 'shield', title: 'Your session stays yours', text: 'Sign-in tokens live in a cookie scripts cannot read, and are replaced every time they are used.' },
  { icon: 'monitor', title: 'See every device', text: 'Check where you are signed in and sign any device out with one tap.' },
]

/** The frame around sign-in, sign-up and onboarding: the form on one side, reassurance on the other. */
export function AuthLayout({ children }: { children: ReactNode }) {
  const [theme, toggleTheme] = useTheme()
  return (
    <div className="auth">
      <div className="auth-main">
        <header className="auth-top">
          <Link to="/" className="brand" aria-label="TrueUp home">
            <Logo />
            <span>TrueUp</span>
          </Link>
          <button className="icon-button" onClick={toggleTheme} aria-label="Switch between light and dark">
            <Icon name={theme === 'dark' ? 'sun' : 'moon'} />
          </button>
        </header>
        <main className="auth-card-wrap">{children}</main>
        <footer className="auth-foot">
          <Icon name="lock" size={14} />
          Protected by one-time codes, rate limits and device sign-out.
        </footer>
      </div>

      <aside className="auth-side" aria-hidden="true">
        <div className="auth-side-glow" />
        <div className="ledger-art">
          <div className="ledger-art-row matched">
            <span>UPI · Settlement</span>
            <b>₹1,23,456.78</b>
            <i><Icon name="check" size={14} /></i>
          </div>
          <div className="ledger-art-row matched delay-1">
            <span>NEFT · Office rent</span>
            <b>−₹45,000.00</b>
            <i><Icon name="check" size={14} /></i>
          </div>
          <div className="ledger-art-row pending delay-2">
            <span>ACH · GST payment</span>
            <b>−₹1,800.50</b>
            <i><Icon name="spark" size={14} /></i>
          </div>
        </div>
        <h2>Books that agree with the bank. Every rupee explained.</h2>
        <ul className="auth-points">
          {POINTS.map((point) => (
            <li key={point.title}>
              <span><Icon name={point.icon} /></span>
              <div>
                <strong>{point.title}</strong>
                <p>{point.text}</p>
              </div>
            </li>
          ))}
        </ul>
      </aside>
    </div>
  )
}
