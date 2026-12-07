const DAY = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })
const DAY_SHORT = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short' })
const DATE_TIME = new Intl.DateTimeFormat('en-IN', {
  day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit',
})

/** "2026-11-24" becomes "24 Nov 2026". Plain dates are not shifted by time zone. */
export function formatDay(isoDate: string): string {
  const [year, month, day] = isoDate.split('-').map(Number)
  return DAY.format(new Date(year, month - 1, day))
}

export function formatDayShort(isoDate: string): string {
  const [year, month, day] = isoDate.split('-').map(Number)
  return DAY_SHORT.format(new Date(year, month - 1, day))
}

export function formatDateTime(iso: string): string {
  return DATE_TIME.format(new Date(iso))
}

export function timeAgo(iso: string): string {
  const seconds = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 1000))
  if (seconds < 60) {
    return 'just now'
  }
  const minutes = Math.round(seconds / 60)
  if (minutes < 60) {
    return `${minutes} min ago`
  }
  const hours = Math.round(minutes / 60)
  if (hours < 24) {
    return `${hours} hr ago`
  }
  const days = Math.round(hours / 24)
  return days === 1 ? 'yesterday' : `${days} days ago`
}

/** Turns a browser's user-agent string into something a person recognises: "Chrome on Windows". */
export function describeDevice(userAgent: string | null): { name: string; kind: 'phone' | 'computer' } {
  if (!userAgent) {
    return { name: 'Unknown device', kind: 'computer' }
  }
  const ua = userAgent
  const browser = /Edg\//.test(ua) ? 'Edge'
    : /OPR\//.test(ua) ? 'Opera'
    : /Firefox\//.test(ua) ? 'Firefox'
    : /Chrome\//.test(ua) ? 'Chrome'
    : /Safari\//.test(ua) ? 'Safari'
    : /curl|Java|okhttp|python/i.test(ua) ? 'A script or app'
    : 'A browser'
  const system = /Android/.test(ua) ? 'Android'
    : /iPhone|iPad|iPod/.test(ua) ? 'iOS'
    : /Windows/.test(ua) ? 'Windows'
    : /Mac OS X/.test(ua) ? 'macOS'
    : /Linux/.test(ua) ? 'Linux'
    : ''
  const kind = /Android|iPhone|iPad|iPod|Mobile/.test(ua) ? 'phone' : 'computer'
  return { name: system ? `${browser} on ${system}` : browser, kind }
}

export function greeting(): string {
  const hour = new Date().getHours()
  return hour < 12 ? 'Good morning' : hour < 17 ? 'Good afternoon' : 'Good evening'
}

export function initials(name: string | null | undefined, fallback: string): string {
  const source = (name ?? '').trim() || fallback
  const parts = source.split(/\s+/).filter(Boolean)
  const letters = parts.length > 1 ? parts[0][0] + parts[parts.length - 1][0] : source.slice(0, 2)
  return letters.toUpperCase()
}
