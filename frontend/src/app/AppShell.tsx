import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { useAuth } from '../lib/auth'
import { initials } from '../lib/format'
import { useEscape } from '../lib/hooks'
import { Link, navigate, usePath } from '../lib/router'
import { useTheme } from '../lib/theme'
import { Icon, Logo } from '../ui/Icon'
import { useData } from './data'

type NavItem = { to: string; label: string; icon: string; hint: string }

const NAV: NavItem[] = [
  { to: '/app', label: 'Overview', icon: 'home', hint: 'Where things stand' },
  { to: '/app/reconcile', label: 'Reconcile', icon: 'link', hint: 'Upload, match and fix' },
  { to: '/app/matches', label: 'Matches', icon: 'check-circle', hint: 'What agreed, and why' },
  { to: '/app/bank', label: 'Bank lines', icon: 'bank', hint: 'Everything imported' },
  { to: '/app/accounts', label: 'Accounts', icon: 'book', hint: 'Your chart of accounts' },
  { to: '/app/settings', label: 'Settings', icon: 'settings', hint: 'Profile, business, security' },
]

type Command = { id: string; label: string; hint: string; icon: string; run: () => void }

function CommandPalette({ commands, onClose }: { commands: Command[]; onClose: () => void }) {
  const [query, setQuery] = useState('')
  const [active, setActive] = useState(0)
  const input = useRef<HTMLInputElement | null>(null)
  useEscape(onClose)
  useEffect(() => input.current?.focus(), [])

  const shown = useMemo(() => {
    const q = query.trim().toLowerCase()
    return q ? commands.filter((c) => (c.label + ' ' + c.hint).toLowerCase().includes(q)) : commands
  }, [commands, query])

  function run(command: Command | undefined) {
    if (command) {
      onClose()
      command.run()
    }
  }

  return (
    <div className="modal-backdrop palette-backdrop" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="palette" role="dialog" aria-modal="true" aria-label="Quick actions">
        <div className="palette-input">
          <Icon name="search" />
          <input
            ref={input}
            value={query}
            placeholder="Jump to a page or run an action"
            aria-label="Search actions"
            onChange={(e) => { setQuery(e.target.value); setActive(0) }}
            onKeyDown={(e) => {
              if (e.key === 'ArrowDown') {
                e.preventDefault()
                setActive((i) => Math.min(i + 1, shown.length - 1))
              } else if (e.key === 'ArrowUp') {
                e.preventDefault()
                setActive((i) => Math.max(i - 1, 0))
              } else if (e.key === 'Enter') {
                run(shown[active])
              }
            }}
          />
          <kbd>Esc</kbd>
        </div>
        <ul>
          {shown.map((command, index) => (
            <li key={command.id} className={index === active ? 'active' : ''}
              onMouseEnter={() => setActive(index)} onClick={() => run(command)}>
              <Icon name={command.icon} />
              <span>{command.label}</span>
              <small>{command.hint}</small>
            </li>
          ))}
          {shown.length === 0 && <li className="palette-none">Nothing matches "{query}"</li>}
        </ul>
      </div>
    </div>
  )
}

export function AppShell({ children }: { children: ReactNode }) {
  const { me, signOut } = useAuth()
  const { exceptions } = useData()
  const path = usePath()
  const [theme, toggleTheme] = useTheme()
  const [paletteOpen, setPaletteOpen] = useState(false)
  const [menuOpen, setMenuOpen] = useState(false)
  const menu = useRef<HTMLDivElement | null>(null)

  const attention = exceptions ? exceptions.bankTransactions.length + exceptions.ledgerLines.length : 0

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault()
        setPaletteOpen((open) => !open)
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  useEffect(() => {
    if (!menuOpen) {
      return
    }
    const close = (event: MouseEvent) => {
      if (menu.current && !menu.current.contains(event.target as Node)) {
        setMenuOpen(false)
      }
    }
    document.addEventListener('mousedown', close)
    return () => document.removeEventListener('mousedown', close)
  }, [menuOpen])

  const handleSignOut = useCallback(async () => {
    await signOut()
    navigate('/', { replace: true })
  }, [signOut])

  const commands = useMemo<Command[]>(
    () => [
      ...NAV.map((item) => ({
        id: item.to, label: `Go to ${item.label}`, hint: item.hint, icon: item.icon, run: () => navigate(item.to),
      })),
      { id: 'theme', label: `Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`, hint: 'Appearance: dark or light',
        icon: theme === 'dark' ? 'sun' : 'moon', run: toggleTheme },
      { id: 'security', label: 'Review signed-in devices', hint: 'Security', icon: 'shield',
        run: () => navigate('/app/settings?tab=security') },
      { id: 'signout', label: 'Sign out', hint: 'End this session', icon: 'logout', run: () => void handleSignOut() },
    ],
    [theme, toggleTheme, handleSignOut],
  )

  const isActive = (to: string) => (to === '/app' ? path === '/app' : path.startsWith(to))
  const displayName = me?.fullName ?? me?.email ?? me?.phone ?? 'You'

  return (
    <div className="shell">
      <aside className="sidebar">
        <Link to="/app" className="brand">
          <Logo />
          <span>TrueUp</span>
        </Link>
        <nav aria-label="Main">
          {NAV.map((item) => (
            <Link key={item.to} to={item.to} className={isActive(item.to) ? 'nav-item active' : 'nav-item'}
              aria-current={isActive(item.to) ? 'page' : undefined}>
              <Icon name={item.icon} />
              <span>{item.label}</span>
              {item.to === '/app/reconcile' && attention > 0 && <b className="nav-badge">{attention}</b>}
            </Link>
          ))}
        </nav>
        <div className="sidebar-foot">
          <div className="business-chip">
            <span className="business-mark">{initials(me?.business.name, 'B')}</span>
            <div>
              <strong>{me?.business.name}</strong>
              <small>{me?.business.country} · {me?.business.currency}</small>
            </div>
          </div>
        </div>
      </aside>

      <div className="shell-main">
        <header className="topbar">
          <button className="search-trigger" onClick={() => setPaletteOpen(true)}>
            <Icon name="search" size={16} />
            <span>Search or jump to…</span>
            <kbd>Ctrl K</kbd>
          </button>
          <span className="spacer" />
          <button className="icon-button" onClick={toggleTheme} aria-label="Switch between light and dark">
            <Icon name={theme === 'dark' ? 'sun' : 'moon'} />
          </button>
          <div className="user-menu" ref={menu}>
            <button className="avatar" onClick={() => setMenuOpen((open) => !open)}
              aria-haspopup="menu" aria-expanded={menuOpen} aria-label="Account menu">
              {initials(me?.fullName, me?.email ?? me?.phone?.slice(-2) ?? 'U')}
            </button>
            {menuOpen && (
              <div className="menu" role="menu">
                <div className="menu-head">
                  <strong>{displayName}</strong>
                  <small>{me?.role === 'OWNER' ? 'Owner' : 'Member'} · {me?.business.name}</small>
                </div>
                <button role="menuitem" onClick={() => { setMenuOpen(false); navigate('/app/settings') }}>
                  <Icon name="user" /> Profile and business
                </button>
                <button role="menuitem" onClick={() => { setMenuOpen(false); navigate('/app/settings?tab=security') }}>
                  <Icon name="shield" /> Security and devices
                </button>
                <button role="menuitem" className="danger" onClick={() => void handleSignOut()}>
                  <Icon name="logout" /> Sign out
                </button>
              </div>
            )}
          </div>
        </header>
        <main className="page" key={path}>{children}</main>
      </div>

      <nav className="bottom-nav" aria-label="Main">
        {NAV.slice(0, 5).map((item) => (
          <Link key={item.to} to={item.to} className={isActive(item.to) ? 'active' : ''}>
            <Icon name={item.icon} size={20} />
            <span>{item.label}</span>
          </Link>
        ))}
      </nav>

      {paletteOpen && <CommandPalette commands={commands} onClose={() => setPaletteOpen(false)} />}
    </div>
  )
}
