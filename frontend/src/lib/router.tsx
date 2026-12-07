import { useSyncExternalStore } from 'react'
import type { AnchorHTMLAttributes, MouseEvent } from 'react'

/** A very small router: the address bar is the state, and the History API changes it without a reload. */

function subscribe(onChange: () => void): () => void {
  window.addEventListener('popstate', onChange)
  return () => window.removeEventListener('popstate', onChange)
}

function useLocationKey(): string {
  return useSyncExternalStore(subscribe, () => window.location.pathname + window.location.search)
}

// eslint-disable-next-line react-refresh/only-export-components
export function usePath(): string {
  return useLocationKey().split('?')[0]
}

/** One value from the query string, for example the open tab in /app/settings?tab=security. */
// eslint-disable-next-line react-refresh/only-export-components
export function useQueryParam(name: string): string | null {
  const key = useLocationKey()
  return new URLSearchParams(key.includes('?') ? key.slice(key.indexOf('?')) : '').get(name)
}

// eslint-disable-next-line react-refresh/only-export-components
export function navigate(to: string, options: { replace?: boolean } = {}): void {
  if (to === window.location.pathname + window.location.search) {
    return
  }
  if (options.replace) {
    window.history.replaceState(null, '', to)
  } else {
    window.history.pushState(null, '', to)
  }
  window.dispatchEvent(new PopStateEvent('popstate'))
  window.scrollTo({ top: 0 })
}

type LinkProps = AnchorHTMLAttributes<HTMLAnchorElement> & { to: string }

/** A real link (so it can be opened in a new tab or copied) that navigates in place on a plain click. */
export function Link({ to, onClick, children, ...rest }: LinkProps) {
  function handleClick(event: MouseEvent<HTMLAnchorElement>) {
    onClick?.(event)
    if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey) {
      return
    }
    event.preventDefault()
    navigate(to)
  }
  return (
    <a href={to} onClick={handleClick} {...rest}>
      {children}
    </a>
  )
}
