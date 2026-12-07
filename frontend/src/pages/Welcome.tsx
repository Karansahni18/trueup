import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, api, errorMessage, postJson } from '../lib/api'
import { useAuth } from '../lib/auth'
import { checkGstin, normalizeGstin } from '../lib/gstin'
import { navigate } from '../lib/router'
import type { AuthResult, PendingSignup } from '../lib/types'
import { CountrySelect } from '../ui/CountrySelect'
import { Icon } from '../ui/Icon'
import { Button, Field, Notice, Skeleton } from '../ui/controls'
import { AuthLayout } from './AuthLayout'

const METHOD_TEXT: Record<string, string> = {
  PHONE: 'Phone number verified',
  EMAIL: 'Email verified',
  GOOGLE: 'Google account verified',
}

/** The last step for someone new: they have proved who they are, now they name their business. */
export default function Welcome() {
  const { config, completeSignIn } = useAuth()
  const [pending, setPending] = useState<PendingSignup | null>(null)
  const [fullName, setFullName] = useState('')
  const [businessName, setBusinessName] = useState('')
  const [chosenCountry, setCountry] = useState<string | null>(null)
  const country = chosenCountry ?? config?.defaultCountry ?? 'IN'
  const [gstin, setGstin] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    api<PendingSignup>('/api/auth/signup')
      .then((result) => {
        if (!cancelled) {
          setPending(result)
          setFullName(result.fullName ?? '')
        }
      })
      .catch(() => !cancelled && navigate('/sign-up', { replace: true }))
    return () => {
      cancelled = true
    }
  }, [])

  const countries = config?.countries ?? []
  const chosen = countries.find((c) => c.code === country)
  const gst = checkGstin(gstin)
  const gstBlocks = country === 'IN' && (gst.state === 'invalid' || gst.state === 'typing')

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const result = await postJson<AuthResult>('/api/auth/signup', {
        businessName,
        fullName: fullName || undefined,
        country,
        gstin: country === 'IN' && gstin ? normalizeGstin(gstin) : undefined,
      })
      if (result.accessToken) {
        await completeSignIn(result.accessToken)
        navigate('/app', { replace: true })
      }
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        navigate('/sign-up', { replace: true })
        return
      }
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <AuthLayout>
      <div className="auth-card rise">
        {!pending ? (
          <Skeleton lines={5} />
        ) : (
          <>
            <span className="verified-chip">
              <Icon name="check-circle" size={16} />
              {METHOD_TEXT[pending.method] ?? 'Verified'}
              <b>{pending.phone ?? pending.email}</b>
            </span>
            <h1>Tell us about your business</h1>
            <p className="lede">This sets up your books. You can change the name later; the country is fixed.</p>

            {error && <Notice kind="error">{error}</Notice>}

            <form onSubmit={handleSubmit}>
              <Field label="Your name" value={fullName} onChange={(e) => setFullName(e.target.value)}
                autoComplete="name" placeholder="Asha Rao" maxLength={120} autoFocus />
              <Field label="Business name" value={businessName} onChange={(e) => setBusinessName(e.target.value)}
                autoComplete="organization" placeholder="Rao Traders" maxLength={200} required />

              <div className="field">
                <label>Where is the business?</label>
                <CountrySelect countries={countries} value={country} onChange={setCountry} show="name"
                  label="Country" disabled={busy} />
                <p className="field-hint">
                  Your books will be kept in <strong>{chosen?.currency}</strong>
                  {country === 'IN' ? ', and bank statement dates are read as day/month/year.' : '.'}
                </p>
              </div>

              {country === 'IN' && (
                <Field
                  label="GSTIN (optional)"
                  value={gstin}
                  onChange={(e) => setGstin(e.target.value.toUpperCase().replace(/[^0-9A-Z]/g, '').slice(0, 15))}
                  placeholder="27AAPFU0939F1ZV"
                  autoCapitalize="characters"
                  spellCheck={false}
                  className="mono"
                  error={gst.state === 'invalid' ? gst.hint : null}
                  hint={
                    gst.state === 'valid' ? (
                      <span className="ok-text"><Icon name="check" size={14} /> Valid · registered in {gst.region} · PAN {gst.pan}</span>
                    ) : gst.state === 'typing' ? gst.hint : 'Checked instantly, including its check character.'
                  }
                />
              )}

              <Button type="submit" variant="primary" size="lg" block busy={busy}
                disabled={businessName.trim().length === 0 || gstBlocks}>
                Open my books
              </Button>
            </form>
          </>
        )}
      </div>
    </AuthLayout>
  )
}
