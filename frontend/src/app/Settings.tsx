import { useCallback, useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { api, errorMessage, patchJson, postJson } from '../lib/api'
import { useAuth } from '../lib/auth'
import { describeDevice, formatDateTime, timeAgo } from '../lib/format'
import { checkGstin, normalizeGstin } from '../lib/gstin'
import { useCountdown } from '../lib/hooks'
import { navigate, useQueryParam } from '../lib/router'
import { useToast } from '../lib/toast'
import type { ActivityView, CodeSent, Me, SessionView } from '../lib/types'
import { CountrySelect } from '../ui/CountrySelect'
import { Icon } from '../ui/Icon'
import { OtpInput } from '../ui/OtpInput'
import { Button, Field, Modal, Notice, PasswordField, Skeleton } from '../ui/controls'

const METHODS: Record<string, string> = {
  PASSWORD: 'Password', EMAIL_CODE: 'Email code', PHONE_CODE: 'Phone code', GOOGLE: 'Google',
}

const EVENTS: Record<string, { label: string; icon: string; tone: 'good' | 'warn' | 'plain' }> = {
  SIGNED_UP: { label: 'Account created', icon: 'user', tone: 'good' },
  SIGNED_IN: { label: 'Signed in', icon: 'check-circle', tone: 'plain' },
  SIGN_IN_FAILED: { label: 'Wrong password tried', icon: 'alert', tone: 'warn' },
  ACCOUNT_LOCKED: { label: 'Account locked for a while', icon: 'lock', tone: 'warn' },
  SIGNED_OUT: { label: 'Signed out', icon: 'logout', tone: 'plain' },
  SESSION_REVOKED: { label: 'A device was signed out', icon: 'monitor', tone: 'plain' },
  TOKEN_REUSE_DETECTED: { label: 'Suspicious session stopped', icon: 'shield', tone: 'warn' },
  PASSWORD_CHANGED: { label: 'Password changed', icon: 'lock', tone: 'good' },
  PASSWORD_RESET: { label: 'Password reset', icon: 'lock', tone: 'good' },
  GOOGLE_LINKED: { label: 'Google sign-in added', icon: 'link', tone: 'good' },
  CONTACT_VERIFIED: { label: 'Contact confirmed', icon: 'check', tone: 'good' },
}

function ProfileTab() {
  const { me, setMe } = useAuth()
  const toast = useToast()
  const [fullName, setFullName] = useState(me?.fullName ?? '')
  const [busy, setBusy] = useState(false)

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    try {
      setMe(await patchJson<Me>('/api/account/profile', { fullName }))
      toast.ok('Your name was saved.')
    } catch (err) {
      toast.error(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="card narrow">
      <div className="card-head"><h2>Your profile</h2></div>
      <form onSubmit={save}>
        <Field label="Your name" value={fullName} onChange={(e) => setFullName(e.target.value)} maxLength={120}
          autoComplete="name" required />
        <Button type="submit" variant="primary" busy={busy}
          disabled={!fullName.trim() || fullName.trim() === (me?.fullName ?? '')}>
          Save
        </Button>
      </form>
    </section>
  )
}

function BusinessTab() {
  const { me, setMe } = useAuth()
  const toast = useToast()
  const business = me?.business
  const [name, setName] = useState(business?.name ?? '')
  const [gstin, setGstin] = useState(business?.gstin ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const isOwner = me?.role === 'OWNER'
  const indian = business?.country === 'IN'
  const gst = checkGstin(gstin)

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      setMe(await patchJson<Me>('/api/account/business', { name, gstin: indian ? normalizeGstin(gstin) : '' }))
      toast.ok('Business details saved.')
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="card narrow">
      <div className="card-head"><h2>Your business</h2></div>
      {!isOwner && <Notice kind="info">Only the owner can change these details.</Notice>}
      {error && <Notice kind="error">{error}</Notice>}
      <form onSubmit={save}>
        <Field label="Business name" value={name} onChange={(e) => setName(e.target.value)} maxLength={200}
          required disabled={!isOwner} />
        <div className="facts">
          <div><span>Country</span><strong>{business?.country}</strong></div>
          <div><span>Books kept in</span><strong>{business?.currency}</strong></div>
          <div>
            <span>Statement dates read as</span>
            <strong>{business?.country === 'US' ? 'month/day/year' : 'day/month/year'}</strong>
          </div>
        </div>
        <p className="muted small">
          Country and currency are fixed once the books are opened, so past entries never change meaning.
        </p>
        {indian && (
          <Field
            label="GSTIN"
            value={gstin}
            onChange={(e) => setGstin(e.target.value.toUpperCase().replace(/[^0-9A-Z]/g, '').slice(0, 15))}
            placeholder="27AAPFU0939F1ZV"
            spellCheck={false}
            className="mono"
            disabled={!isOwner}
            error={gst.state === 'invalid' ? gst.hint : null}
            hint={gst.state === 'valid'
              ? <span className="ok-text"><Icon name="check" size={14} /> Valid · registered in {gst.region} · PAN {gst.pan}</span>
              : gst.state === 'typing' ? gst.hint : 'Optional. Leave empty if you are not registered for GST.'}
          />
        )}
        <Button type="submit" variant="primary" busy={busy}
          disabled={!isOwner || !name.trim() || gst.state === 'invalid' || gst.state === 'typing'}>
          Save
        </Button>
      </form>
    </section>
  )
}

/** Adds a phone or an email to the account: send a code to it, then type the code. */
function AddContact({ channel, onClose }: { channel: 'sms' | 'email'; onClose: () => void }) {
  const { me, config, setMe } = useAuth()
  const toast = useToast()
  const [country, setCountry] = useState(me?.business.country ?? config?.defaultCountry ?? 'IN')
  const [destination, setDestination] = useState('')
  const [sent, setSent] = useState<CodeSent | null>(null)
  const [code, setCode] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [resendIn, setResendIn] = useCountdown()

  async function send(event?: FormEvent<HTMLFormElement>) {
    event?.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const result = await postJson<CodeSent>('/api/account/contact/code', { channel, destination, country })
      setSent(result)
      setCode('')
      setResendIn(result.resendAfterSeconds)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  async function verify(fullCode: string) {
    if (!sent) {
      return
    }
    setBusy(true)
    setError(null)
    try {
      setMe(await postJson<Me>('/api/account/contact/verify', { challengeId: sent.challengeId, code: fullCode }))
      toast.ok(channel === 'sms' ? 'Phone number confirmed.' : 'Email confirmed.')
      onClose()
    } catch (err) {
      setError(errorMessage(err))
      setCode('')
    } finally {
      setBusy(false)
    }
  }

  return (
    <Modal title={channel === 'sms' ? 'Add a phone number' : 'Add an email'} onClose={onClose}>
      <div className="modal-body">
        {error && <Notice kind="error">{error}</Notice>}
        {!sent ? (
          <form onSubmit={send}>
            {channel === 'sms' ? (
              <div className="field">
                <label htmlFor="add-phone">Mobile number</label>
                <div className="phone-row">
                  <CountrySelect countries={config?.countries ?? []} value={country} onChange={setCountry}
                    show="dial" label="Country code" />
                  <div className="field-box">
                    <input id="add-phone" type="tel" inputMode="tel" value={destination} autoFocus
                      onChange={(e) => setDestination(e.target.value.replace(/[^\d\s()+-]/g, '').slice(0, 20))} />
                  </div>
                </div>
              </div>
            ) : (
              <Field label="Email address" type="email" value={destination} autoFocus
                onChange={(e) => setDestination(e.target.value)} />
            )}
            <Button type="submit" variant="primary" block busy={busy} disabled={destination.trim().length < 5}>
              Send me a code
            </Button>
          </form>
        ) : (
          <>
            <p className="muted">Enter the code sent to <strong>{sent.sentTo}</strong>.</p>
            {sent.devCode && (
              <Notice kind="warn">
                <strong>Development mode.</strong> Nothing was sent. Your code is <code>{sent.devCode}</code>.
              </Notice>
            )}
            <OtpInput value={code} onChange={setCode} onComplete={(full) => void verify(full)}
              length={config?.codeLength ?? 6} disabled={busy} invalid={error !== null} />
            <p className="auth-alt">
              {resendIn > 0
                ? <span className="muted">Send again in {resendIn}s</span>
                : <button className="link" onClick={() => void send()}>Send a new code</button>}
            </p>
          </>
        )}
      </div>
    </Modal>
  )
}

function PasswordCard() {
  const { me, config, reloadMe } = useAuth()
  const toast = useToast()
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const minLength = config?.passwordMinLength ?? 10

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await postJson('/api/account/password', { currentPassword: current || undefined, newPassword: next })
      toast.ok(me?.hasPassword ? 'Password changed. Other devices were signed out.' : 'Password set.')
      setCurrent('')
      setNext('')
      await reloadMe()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="card">
      <div className="card-head"><h2>{me?.hasPassword ? 'Change password' : 'Set a password'}</h2></div>
      <p className="muted">
        {me?.hasPassword
          ? 'Changing it signs every other device out.'
          : 'Optional. You can keep signing in with codes or Google and never have one.'}
      </p>
      {error && <Notice kind="error">{error}</Notice>}
      <form onSubmit={save}>
        {me?.hasPassword && (
          <PasswordField label="Current password" value={current} onChange={(e) => setCurrent(e.target.value)}
            autoComplete="current-password" required />
        )}
        <PasswordField label="New password" value={next} onChange={(e) => setNext(e.target.value)}
          autoComplete="new-password" meter minLength={minLength}
          hint={`At least ${minLength} characters. A phrase works well.`} />
        <Button type="submit" variant="primary" busy={busy}
          disabled={next.length < minLength || (me?.hasPassword === true && !current)}>
          {me?.hasPassword ? 'Change password' : 'Set password'}
        </Button>
      </form>
    </section>
  )
}

function SecurityTab() {
  const { me, config } = useAuth()
  const toast = useToast()
  const [sessions, setSessions] = useState<SessionView[] | null>(null)
  const [activity, setActivity] = useState<ActivityView[] | null>(null)
  const [adding, setAdding] = useState<'sms' | 'email' | null>(null)
  const [busyId, setBusyId] = useState<string | null>(null)

  const load = useCallback(async () => {
    try {
      const [s, a] = await Promise.all([
        api<SessionView[]>('/api/account/sessions'),
        api<ActivityView[]>('/api/account/activity'),
      ])
      setSessions(s)
      setActivity(a)
    } catch (err) {
      toast.error(errorMessage(err))
    }
  }, [toast])

  useEffect(() => {
    const timer = window.setTimeout(() => void load(), 0)
    return () => window.clearTimeout(timer)
  }, [load])

  async function revoke(id: string) {
    setBusyId(id)
    try {
      await api(`/api/account/sessions/${id}`, { method: 'DELETE' })
      toast.ok('That device was signed out.')
      await load()
    } catch (err) {
      toast.error(errorMessage(err))
    } finally {
      setBusyId(null)
    }
  }

  async function revokeOthers() {
    setBusyId('others')
    try {
      const result = await postJson<{ revoked: number }>('/api/account/sessions/revoke-others')
      toast.ok(result.revoked === 0
        ? 'No other devices were signed in.'
        : `Signed out ${result.revoked} other device(s).`)
      await load()
    } catch (err) {
      toast.error(errorMessage(err))
    } finally {
      setBusyId(null)
    }
  }

  const waysIn = [me?.phone, me?.email, me?.googleLinked ? 'google' : null].filter(Boolean).length

  return (
    <div className="stack">
      <section className="card">
        <div className="card-head">
          <h2>Ways to sign in</h2>
          <span className={`chip ${waysIn >= 2 ? 'chip-good' : 'chip-warn'}`}>
            {waysIn >= 2 ? 'Good: you have a backup way in' : 'Add a second way in, so you are never locked out'}
          </span>
        </div>
        <ul className="rows methods">
          <li>
            <span className="row-mark plain"><Icon name="phone" /></span>
            <div className="row-main">
              <strong>Phone code</strong>
              <small>{me?.phone ?? 'No phone number yet'}</small>
            </div>
            {me?.phone ? <span className="chip chip-good">Verified</span> : null}
            <Button size="sm" onClick={() => setAdding('sms')}>{me?.phone ? 'Change' : 'Add'}</Button>
          </li>
          <li>
            <span className="row-mark plain"><Icon name="mail" /></span>
            <div className="row-main">
              <strong>Email code{me?.hasPassword ? ' or password' : ''}</strong>
              <small>{me?.email ?? 'No email yet'}</small>
            </div>
            {me?.email ? (
              <span className={`chip ${me.emailVerified ? 'chip-good' : 'chip-warn'}`}>
                {me.emailVerified ? 'Verified' : 'Not confirmed'}
              </span>
            ) : null}
            <Button size="sm" onClick={() => setAdding('email')}>{me?.email ? 'Change' : 'Add'}</Button>
          </li>
          <li>
            <span className="row-mark plain"><Icon name="link" /></span>
            <div className="row-main">
              <strong>Google</strong>
              <small>
                {me?.googleLinked
                  ? 'Linked to your Google account'
                  : config?.google
                    ? 'Sign in with Google once, using the same email, to link it'
                    : 'Not set up on this server'}
              </small>
            </div>
            {me?.googleLinked ? <span className="chip chip-good">Linked</span> : null}
          </li>
        </ul>
      </section>

      <div className="grid-2">
        <PasswordCard />

        <section className="card">
          <div className="card-head">
            <h2>Where you're signed in</h2>
            <Button size="sm" variant="ghost" busy={busyId === 'others'} onClick={revokeOthers}
              disabled={!sessions || sessions.length < 2}>
              Sign out all others
            </Button>
          </div>
          {!sessions ? <Skeleton /> : (
            <ul className="rows">
              {sessions.map((session) => {
                const device = describeDevice(session.userAgent)
                return (
                  <li key={session.id}>
                    <span className="row-mark plain">
                      <Icon name={device.kind === 'phone' ? 'phone' : 'monitor'} />
                    </span>
                    <div className="row-main">
                      <strong>
                        {device.name} {session.current && <span className="chip chip-good">This device</span>}
                      </strong>
                      <small>
                        {METHODS[session.method] ?? session.method} · {session.ipAddress ?? 'unknown address'} ·
                        active {timeAgo(session.lastUsedAt)}
                      </small>
                    </div>
                    {!session.current && (
                      <Button size="sm" variant="danger" busy={busyId === session.id}
                        onClick={() => void revoke(session.id)}>
                        Sign out
                      </Button>
                    )}
                  </li>
                )
              })}
            </ul>
          )}
        </section>
      </div>

      <section className="card">
        <div className="card-head"><h2>Recent security activity</h2></div>
        {!activity ? <Skeleton /> : activity.length === 0 ? <p className="muted pad">Nothing yet.</p> : (
          <ol className="timeline">
            {activity.map((event, index) => {
              const info = EVENTS[event.type] ?? { label: event.type, icon: 'info', tone: 'plain' as const }
              return (
                <li key={index} className={`tone-${info.tone}`}>
                  <span className="timeline-dot"><Icon name={info.icon} size={14} /></span>
                  <div>
                    <strong>{info.label}</strong>
                    <small>
                      {formatDateTime(event.at)} · {describeDevice(event.userAgent).name}
                      {event.ipAddress ? ` · ${event.ipAddress}` : ''}
                    </small>
                    {event.detail && !METHODS[event.detail] && <p>{event.detail}</p>}
                  </div>
                </li>
              )
            })}
          </ol>
        )}
      </section>

      {adding && <AddContact channel={adding} onClose={() => { setAdding(null); void load() }} />}
    </div>
  )
}

export default function Settings() {
  const requested = useQueryParam('tab')
  const tab = requested === 'security' || requested === 'business' ? requested : 'profile'
  const tabs = [
    { id: 'profile', label: 'Profile', icon: 'user' },
    { id: 'business', label: 'Business', icon: 'building' },
    { id: 'security', label: 'Security', icon: 'shield' },
  ]
  return (
    <div className="stack">
      <header className="page-head">
        <div>
          <h1>Settings</h1>
          <p className="muted">Your details, your business, and who can get in.</p>
        </div>
      </header>
      <div className="subtabs" role="tablist">
        {tabs.map((item) => (
          <button key={item.id} role="tab" aria-selected={tab === item.id} className={tab === item.id ? 'active' : ''}
            onClick={() => navigate(item.id === 'profile' ? '/app/settings' : `/app/settings?tab=${item.id}`)}>
            <Icon name={item.icon} size={16} /> {item.label}
          </button>
        ))}
      </div>
      {tab === 'profile' && <ProfileTab />}
      {tab === 'business' && <BusinessTab />}
      {tab === 'security' && <SecurityTab />}
    </div>
  )
}
