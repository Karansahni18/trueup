import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { api, postJson, refreshSession, setAccessToken, setSignedOutListener } from './api'
import type { AuthConfig, Me } from './types'

type AuthState = {
  /** 'loading' until we know whether this browser already has a session. */
  status: 'loading' | 'signedOut' | 'signedIn'
  me: Me | null
  config: AuthConfig | null
  /** Call after the server handed back an access token. */
  completeSignIn: (accessToken: string) => Promise<void>
  reloadMe: () => Promise<void>
  setMe: (me: Me) => void
  signOut: () => Promise<void>
}

const AuthContext = createContext<AuthState | null>(null)

const FALLBACK_CONFIG: AuthConfig = {
  google: false,
  developmentCodes: false,
  defaultCountry: 'IN',
  passwordMinLength: 10,
  codeLength: 6,
  countries: [{ code: 'IN', name: 'India', dialCode: '+91', currency: 'INR' }],
}

/**
 * A note to ourselves that this browser has signed in before. It is not a secret and grants nothing:
 * it only saves first-time visitors a pointless "do I have a session?" request. The session itself
 * lives in the HttpOnly cookie, which this code cannot see.
 */
const HINT_KEY = 'trueup.returning'

function mightHaveSession(): boolean {
  // Coming back from Google lands on /app with a fresh cookie and no hint yet, so always check there.
  return localStorage.getItem(HINT_KEY) === '1' || window.location.pathname.startsWith('/app')
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<AuthState['status']>(() => (mightHaveSession() ? 'loading' : 'signedOut'))
  const [me, setMe] = useState<Me | null>(null)
  const [config, setConfig] = useState<AuthConfig | null>(null)

  // On page load: is there a refresh cookie that still works? If so we are signed in, with no login screen.
  useEffect(() => {
    let cancelled = false
    api<AuthConfig>('/api/auth/config')
      .then((result) => !cancelled && setConfig(result))
      .catch(() => !cancelled && setConfig(FALLBACK_CONFIG))

    if (mightHaveSession()) {
      refreshSession()
        .then(async (ok) => {
          if (!ok) {
            localStorage.removeItem(HINT_KEY)
            return null
          }
          localStorage.setItem(HINT_KEY, '1')
          return api<Me>('/api/me')
        })
        .then((profile) => {
          if (cancelled) {
            return
          }
          setMe(profile)
          setStatus(profile ? 'signedIn' : 'signedOut')
        })
        .catch(() => !cancelled && setStatus('signedOut'))
    }
    return () => {
      cancelled = true
    }
  }, [])

  // If the server ends the session (signed out elsewhere, expired), drop back to the sign-in page.
  useEffect(() => {
    setSignedOutListener(() => {
      localStorage.removeItem(HINT_KEY)
      setMe(null)
      setStatus('signedOut')
    })
    return () => setSignedOutListener(null)
  }, [])

  const completeSignIn = useCallback(async (accessToken: string) => {
    setAccessToken(accessToken)
    const profile = await api<Me>('/api/me')
    localStorage.setItem(HINT_KEY, '1')
    setMe(profile)
    setStatus('signedIn')
  }, [])

  const reloadMe = useCallback(async () => {
    setMe(await api<Me>('/api/me'))
  }, [])

  const signOut = useCallback(async () => {
    try {
      await postJson('/api/auth/logout')
    } catch {
      // Even if the server can't be reached, forget everything on this side.
    }
    setAccessToken(null)
    localStorage.removeItem(HINT_KEY)
    setMe(null)
    setStatus('signedOut')
  }, [])

  const value = useMemo<AuthState>(
    () => ({ status, me, config, completeSignIn, reloadMe, setMe, signOut }),
    [status, me, config, completeSignIn, reloadMe, signOut],
  )
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthState {
  const context = useContext(AuthContext)
  if (!context) {
    throw new Error('useAuth must be used inside AuthProvider')
  }
  return context
}
