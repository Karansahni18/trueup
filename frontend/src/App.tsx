import { useEffect, useState } from 'react'
import { api, getToken, setToken } from './api'
import LoginPage from './LoginPage'

type Me = { userId: string; tenantId: string; role: string }

export default function App() {
  const [me, setMe] = useState<Me | null>(null)
  const [checking, setChecking] = useState(getToken() !== null)

  // On page load: if a token is already saved, ask the backend who we are.
  useEffect(() => {
    if (getToken() === null) {
      return
    }
    api<Me>('/api/me')
      .then(setMe)
      .catch(() => setToken(null))
      .finally(() => setChecking(false))
  }, [])

  async function handleLoggedIn() {
    setMe(await api<Me>('/api/me'))
  }

  function logOut() {
    setToken(null)
    setMe(null)
  }

  if (checking) {
    return <p className="center">Loading...</p>
  }
  if (!me) {
    return <LoginPage onLoggedIn={handleLoggedIn} />
  }
  return (
    <div>
      <header className="topbar">
        <strong>TrueUp</strong>
        <span className="muted-inline">
          Signed in as {me.role.toLowerCase()} · business {me.tenantId.slice(0, 8)}
        </span>
        <span className="spacer" />
        <button onClick={logOut}>Log out</button>
      </header>
      <main>
        <h1>Dashboard</h1>
        <p>You're signed in. The reconciliation screens come next.</p>
      </main>
    </div>
  )
}