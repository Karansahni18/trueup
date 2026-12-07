import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, errorMessage, postJson } from '../lib/api'
import { useAuth } from '../lib/auth'
import { useCountdown } from '../lib/hooks'
import { Link, navigate } from '../lib/router'
import type { AuthResult, CodeSent, LoginResponse } from '../lib/types'
import { CountrySelect } from '../ui/CountrySelect'
import { GoogleMark, Icon } from '../ui/Icon'
import { OtpInput } from '../ui/OtpInput'
import { Button, Field, Notice, PasswordField } from '../ui/controls'
import { AuthLayout } from './AuthLayout'

type Channel = 'sms' | 'email'
type Purpose = 'login' | 'reset'
type CodeStep = { sent: CodeSent; channel: Channel; destination: string; country: string; purpose: Purpose }

const GOOGLE_ERRORS: Record<string, string> = {
  google_failed: 'Google sign-in did not complete. Please try again.',
  google_cancelled: 'Google sign-in was cancelled.',
  google_unavailable: 'Google sign-in is not set up on this server yet.',
}

export default function SignIn({ mode }: { mode: 'sign-in' | 'sign-up' }) {
  const { config, completeSignIn } = useAuth()
  const countries = config?.countries ?? []

  const [channel, setChannel] = useState<Channel>('sms')
  // Until the person picks one, the country follows the server's default (India).
  const [chosenCountry, setCountry] = useState<string | null>(null)
  const country = chosenCountry ?? config?.defaultCountry ?? 'IN'
  const [phone, setPhone] = useState('')
  const [email, setEmail] = useState('')
  const [usePassword, setUsePassword] = useState(false)
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(() => {
    const code = new URLSearchParams(window.location.search).get('error')
    return code ? (GOOGLE_ERRORS[code] ?? null) : null
  })
  const [notice, setNotice] = useState<string | null>(null)

  const [step, setStep] = useState<CodeStep | null>(null)
  const [code, setCode] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [resendIn, setResendIn] = useCountdown()

  // Tidy the address bar once a Google error has been shown, so a reload does not show it again.
  useEffect(() => {
    if (window.location.search) {
      window.history.replaceState(null, '', window.location.pathname)
    }
  }, [])

  function fail(err: unknown) {
    if (err instanceof ApiError && err.status === 429 && err.retryAfterSeconds) {
      const wait = err.retryAfterSeconds
      setError(`${err.message} (${wait > 90 ? `${Math.ceil(wait / 60)} min` : `${wait}s`})`)
    } else {
      setError(errorMessage(err))
    }
  }

  async function sendCode(toChannel: Channel, destination: string, purpose: Purpose, info?: string) {
    setBusy(true)
    setError(null)
    try {
      const sent = await postJson<CodeSent>('/api/auth/code/request', {
        channel: toChannel,
        destination,
        country,
        purpose,
      })
      setStep({ sent, channel: toChannel, destination, country, purpose })
      setCode('')
      setNewPassword('')
      setResendIn(sent.resendAfterSeconds)
      setNotice(info ?? null)
    } catch (err) {
      fail(err)
    } finally {
      setBusy(false)
    }
  }

  async function finish(result: AuthResult) {
    if (result.status === 'AUTHENTICATED' && result.accessToken) {
      await completeSignIn(result.accessToken)
      navigate('/app', { replace: true })
    } else {
      navigate('/welcome')
    }
  }

  async function handleStart(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (channel === 'sms') {
      await sendCode('sms', phone, 'login')
      return
    }
    if (!usePassword) {
      await sendCode('email', email, 'login')
      return
    }
    setBusy(true)
    setError(null)
    try {
      const result = await postJson<LoginResponse>('/api/auth/login', { email, password })
      await completeSignIn(result.accessToken)
      navigate('/app', { replace: true })
    } catch (err) {
      if (err instanceof ApiError && err.code === 'EMAIL_NOT_VERIFIED') {
        setBusy(false)
        await sendCode('email', email, 'login', 'One last step: confirm this email with the code we just sent.')
        return
      }
      fail(err)
    } finally {
      setBusy(false)
    }
  }

  async function verify(fullCode: string) {
    if (!step || busy) {
      return
    }
    setBusy(true)
    setError(null)
    try {
      if (step.purpose === 'reset') {
        const result = await postJson<AuthResult>('/api/auth/password/reset', {
          challengeId: step.sent.challengeId,
          code: fullCode,
          newPassword,
        })
        await finish(result)
      } else {
        const result = await postJson<AuthResult>('/api/auth/code/verify', {
          challengeId: step.sent.challengeId,
          code: fullCode,
        })
        await finish(result)
      }
    } catch (err) {
      fail(err)
      setCode('')
    } finally {
      setBusy(false)
    }
  }

  // ------------------------------------------------------------------ the code screen

  if (step) {
    const resetting = step.purpose === 'reset'
    const minLength = config?.passwordMinLength ?? 10
    return (
      <AuthLayout>
        <div className="auth-card rise" key="code">
          <button className="link-back" onClick={() => { setStep(null); setError(null); setNotice(null) }}>
            <Icon name="back" size={16} /> Back
          </button>
          <span className="auth-badge">
            <Icon name={step.channel === 'sms' ? 'phone' : 'mail'} size={20} />
          </span>
          <h1>{resetting ? 'Reset your password' : 'Enter your code'}</h1>
          <p className="lede">
            {resetting ? 'If that email has an account, a' : 'A'} {config?.codeLength ?? 6}-digit code is on its way to{' '}
            <strong>{step.sent.sentTo}</strong>. It works once and expires in{' '}
            {Math.round(step.sent.expiresInSeconds / 60)} minutes.
          </p>

          {notice && <Notice kind="info">{notice}</Notice>}
          {step.sent.devCode && (
            <Notice kind="warn">
              <strong>Development mode.</strong> No {step.channel === 'sms' ? 'SMS' : 'email'} provider is set up, so
              nothing was sent. Your code is <code>{step.sent.devCode}</code>.{' '}
              <button className="link" onClick={() => { setCode(step.sent.devCode ?? ''); if (!resetting) { void verify(step.sent.devCode ?? '') } }}>
                Use it
              </button>
            </Notice>
          )}
          {error && <Notice kind="error">{error}</Notice>}

          <form
            onSubmit={(event) => {
              event.preventDefault()
              void verify(code)
            }}
          >
            <OtpInput
              value={code}
              onChange={setCode}
              onComplete={(full) => { if (!resetting) { void verify(full) } }}
              length={config?.codeLength ?? 6}
              disabled={busy}
              invalid={error !== null}
            />
            {resetting && (
              <PasswordField
                label="New password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                autoComplete="new-password"
                meter
                minLength={minLength}
                hint={`At least ${minLength} characters. A phrase works well.`}
              />
            )}
            <Button
              type="submit"
              variant="primary"
              size="lg"
              block
              busy={busy}
              disabled={code.length < (config?.codeLength ?? 6) || (resetting && newPassword.length < minLength)}
            >
              {resetting ? 'Set password and sign in' : 'Verify and continue'}
            </Button>
          </form>

          <p className="auth-alt">
            Didn't get it?{' '}
            {resendIn > 0 ? (
              <span className="muted">Send again in {resendIn}s</span>
            ) : (
              <button className="link" disabled={busy}
                onClick={() => void sendCode(step.channel, step.destination, step.purpose)}>
                Send a new code
              </button>
            )}
          </p>
        </div>
      </AuthLayout>
    )
  }

  // ------------------------------------------------------------------ the first screen

  const signingUp = mode === 'sign-up'
  return (
    <AuthLayout>
      <div className="auth-card rise" key="start">
        <h1>{signingUp ? 'Create your TrueUp account' : 'Welcome back'}</h1>
        <p className="lede">
          {signingUp
            ? 'Start with your phone number or email. It takes under a minute.'
            : 'Sign in to pick up where your books left off.'}
        </p>

        {config?.google && (
          <>
            <a className="btn btn-secondary btn-lg btn-block google" href="/api/auth/google/start">
              <GoogleMark />
              <span>Continue with Google</span>
            </a>
            <div className="divider"><span>or</span></div>
          </>
        )}

        <div className="tabs" role="tablist" aria-label="How to sign in">
          <button role="tab" aria-selected={channel === 'sms'} className={channel === 'sms' ? 'active' : ''}
            onClick={() => { setChannel('sms'); setError(null) }}>
            <Icon name="phone" size={16} /> Phone
          </button>
          <button role="tab" aria-selected={channel === 'email'} className={channel === 'email' ? 'active' : ''}
            onClick={() => { setChannel('email'); setError(null) }}>
            <Icon name="mail" size={16} /> Email
          </button>
          <span className="tabs-thumb" style={{ transform: `translateX(${channel === 'sms' ? 0 : 100}%)` }} />
        </div>

        {error && <Notice kind="error">{error}</Notice>}

        <form onSubmit={handleStart} noValidate>
          {channel === 'sms' ? (
            <div className="field">
              <label htmlFor="phone">Mobile number</label>
              <div className="phone-row">
                <CountrySelect countries={countries} value={country} onChange={setCountry} show="dial"
                  label="Country code" disabled={busy} />
                <div className="field-box">
                  <input
                    id="phone"
                    type="tel"
                    inputMode="tel"
                    autoComplete="tel-national"
                    placeholder={country === 'IN' ? '98765 43210' : 'Mobile number'}
                    value={phone}
                    onChange={(e) => setPhone(e.target.value.replace(/[^\d\s()+-]/g, '').slice(0, 20))}
                    autoFocus
                    required
                  />
                </div>
              </div>
              <p className="field-hint">We'll text a one-time code. Standard SMS rates may apply.</p>
            </div>
          ) : (
            <>
              <Field label="Email address" type="email" autoComplete="email" inputMode="email"
                placeholder="you@business.in" value={email} onChange={(e) => setEmail(e.target.value)}
                autoFocus required />
              {usePassword && (
                <PasswordField label="Password" value={password} onChange={(e) => setPassword(e.target.value)}
                  autoComplete="current-password" required />
              )}
            </>
          )}

          <Button type="submit" variant="primary" size="lg" block busy={busy}
            disabled={channel === 'sms' ? phone.replace(/\D/g, '').length < 6 : !email.includes('@') || (usePassword && !password)}>
            {channel === 'email' && usePassword ? 'Sign in' : 'Send me a code'}
          </Button>
        </form>

        {channel === 'email' && (
          <p className="auth-alt split">
            <button className="link" onClick={() => { setUsePassword((v) => !v); setError(null) }}>
              {usePassword ? 'Use a one-time code instead' : 'Use my password instead'}
            </button>
            {usePassword && (
              <button className="link" disabled={busy || !email.includes('@')}
                title={email.includes('@') ? undefined : 'Type your email first'}
                onClick={() => void sendCode('email', email, 'reset')}>
                Forgot password?
              </button>
            )}
          </p>
        )}

        <p className="auth-switch">
          {signingUp ? (
            <>Already have an account? <Link to="/sign-in">Sign in</Link></>
          ) : (
            <>New to TrueUp? <Link to="/sign-up">Create an account</Link></>
          )}
        </p>
        <p className="fineprint">
          The same steps work for new and returning people: if we don't know your number or email yet,
          we'll set up your business next.
        </p>
      </div>
    </AuthLayout>
  )
}
