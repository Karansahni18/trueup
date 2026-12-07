import { useEffect } from 'react'
import type { ReactNode } from 'react'
import { AppShell } from './app/AppShell'
import Overview from './app/Overview'
import Reconcile from './app/Reconcile'
import Settings from './app/Settings'
import { Accounts, BankLines, Matches } from './app/Tables'
import { DataProvider } from './app/data'
import { AuthProvider, useAuth } from './lib/auth'
import { Link, navigate, usePath } from './lib/router'
import { ToastProvider } from './lib/toast'
import Landing from './pages/Landing'
import SignIn from './pages/SignIn'
import Welcome from './pages/Welcome'
import { Logo } from './ui/Icon'

function Splash() {
  return (
    <div className="splash" role="status" aria-label="Loading">
      <Logo size={44} />
      <span className="spinner" />
    </div>
  )
}

/** Sends the browser somewhere else once rendering is done (navigating during render is not allowed). */
function Redirect({ to }: { to: string }) {
  useEffect(() => {
    navigate(to, { replace: true })
  }, [to])
  return <Splash />
}

function NotFound() {
  return (
    <div className="splash">
      <Logo size={44} />
      <h1>That page doesn't exist</h1>
      <Link to="/" className="btn btn-primary btn-md"><span>Back to the start</span></Link>
    </div>
  )
}

const APP_PAGES: Record<string, () => ReactNode> = {
  '/app': () => <Overview />,
  '/app/reconcile': () => <Reconcile />,
  '/app/matches': () => <Matches />,
  '/app/bank': () => <BankLines />,
  '/app/accounts': () => <Accounts />,
  '/app/settings': () => <Settings />,
}

function Routes() {
  const { status } = useAuth()
  const path = usePath().replace(/\/+$/, '') || '/'

  if (path === '/') {
    return <Landing />
  }
  if (status === 'loading') {
    return <Splash />
  }
  if (path === '/sign-in' || path === '/sign-up') {
    return status === 'signedIn' ? <Redirect to="/app" /> : <SignIn mode={path === '/sign-up' ? 'sign-up' : 'sign-in'} />
  }
  if (path === '/welcome') {
    return status === 'signedIn' ? <Redirect to="/app" /> : <Welcome />
  }
  if (path === '/app' || path.startsWith('/app/')) {
    if (status !== 'signedIn') {
      return <Redirect to="/sign-in" />
    }
    const page = APP_PAGES[path]
    return (
      <DataProvider>
        <AppShell>{page ? page() : <NotFound />}</AppShell>
      </DataProvider>
    )
  }
  return <NotFound />
}

export default function App() {
  return (
    <ToastProvider>
      <AuthProvider>
        <Routes />
      </AuthProvider>
    </ToastProvider>
  )
}
