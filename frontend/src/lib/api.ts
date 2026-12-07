/**
 * Talks to the backend.
 *
 * Where the secrets live:
 * - The access token is kept in this module's memory only. It is never written to localStorage or
 *   sessionStorage, so a script that somehow got into the page could not find it there, and it is gone
 *   when the tab closes.
 * - The refresh token is an HttpOnly cookie. JavaScript (ours included) cannot read it at all.
 *   On page load, and whenever the access token runs out, we ask the server to swap that cookie
 *   for a fresh access token.
 */

let accessToken: string | null = null
let refreshInFlight: Promise<boolean> | null = null
let onSignedOut: (() => void) | null = null

export function setAccessToken(token: string | null): void {
  accessToken = token
}

export function hasAccessToken(): boolean {
  return accessToken !== null
}

/** The app registers one listener, called when the server says the session is over. */
export function setSignedOutListener(listener: (() => void) | null): void {
  onSignedOut = listener
}

export class ApiError extends Error {
  readonly status: number
  readonly code: string | null
  readonly problems: string[]
  readonly retryAfterSeconds: number | null

  constructor(
    status: number,
    message: string,
    options: { code?: string | null; problems?: string[]; retryAfterSeconds?: number | null } = {},
  ) {
    super(message)
    this.status = status
    this.code = options.code ?? null
    this.problems = options.problems ?? []
    this.retryAfterSeconds = options.retryAfterSeconds ?? null
  }
}

export function errorMessage(err: unknown): string {
  if (err instanceof ApiError) {
    return err.message
  }
  return 'Something went wrong. Please check your connection and try again.'
}

async function swapRefreshCookie(): Promise<boolean> {
  try {
    const response = await fetch('/api/auth/refresh', { method: 'POST', credentials: 'same-origin' })
    if (!response.ok) {
      accessToken = null
      return false
    }
    const body = (await response.json()) as { accessToken: string }
    accessToken = body.accessToken
    return true
  } catch {
    return false
  }
}

/**
 * Gets a fresh access token using the refresh cookie. Safe to call from many places at once:
 * this tab makes one request, and other tabs wait their turn. That matters because the cookie
 * is single-use, and two tabs spending the same one would look like theft to the server.
 */
export function refreshSession(): Promise<boolean> {
  if (!refreshInFlight) {
    const run = () => swapRefreshCookie()
    const locked =
      'locks' in navigator
        ? (navigator.locks.request('trueup-session-refresh', run) as Promise<boolean>)
        : run()
    refreshInFlight = locked.finally(() => {
      refreshInFlight = null
    })
  }
  return refreshInFlight
}

async function toError(response: Response): Promise<ApiError> {
  if (response.status === 502 || response.status === 504) {
    return new ApiError(response.status, 'The TrueUp server is not reachable right now.')
  }
  let message = `Request failed (${response.status})`
  let code: string | null = null
  let problems: string[] = []
  let retryAfterSeconds: number | null = null
  try {
    const problem = await response.json()
    if (problem && typeof problem.detail === 'string') {
      message = problem.detail
    }
    if (problem && typeof problem.code === 'string') {
      code = problem.code
    }
    if (problem && Array.isArray(problem.problems)) {
      problems = problem.problems.map(String)
    }
    if (problem && problem.errors && typeof problem.errors === 'object') {
      problems = Object.entries(problem.errors).map(([field, text]) => `${field}: ${String(text)}`)
    }
    if (problem && typeof problem.retryAfterSeconds === 'number') {
      retryAfterSeconds = problem.retryAfterSeconds
    }
  } catch {
    // no JSON body; keep the simple message
  }
  const header = response.headers.get('Retry-After')
  if (retryAfterSeconds === null && header && /^\d+$/.test(header)) {
    retryAfterSeconds = Number(header)
  }
  return new ApiError(response.status, message, { code, problems, retryAfterSeconds })
}

/** Calls the backend, adds the access token, renews it once if it has run out, and makes errors readable. */
export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const send = () => {
    const headers = new Headers(options.headers)
    if (accessToken) {
      headers.set('Authorization', `Bearer ${accessToken}`)
    }
    if (options.body && !headers.has('Content-Type')) {
      headers.set('Content-Type', 'application/json')
    }
    return fetch(path, { ...options, headers, credentials: 'same-origin' })
  }

  let response: Response
  try {
    response = await send()
    // The sign-in endpoints answer 401 for wrong credentials; only renew for the signed-in API.
    if (response.status === 401 && !path.startsWith('/api/auth/')) {
      if (await refreshSession()) {
        response = await send()
      }
      if (response.status === 401) {
        accessToken = null
        onSignedOut?.()
      }
    }
  } catch {
    throw new ApiError(0, 'You seem to be offline. Please check your connection and try again.')
  }

  if (!response.ok) {
    throw await toError(response)
  }
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}

export function postJson<T>(path: string, body?: unknown): Promise<T> {
  return api<T>(path, { method: 'POST', body: body === undefined ? undefined : JSON.stringify(body) })
}

export function patchJson<T>(path: string, body: unknown): Promise<T> {
  return api<T>(path, { method: 'PATCH', body: JSON.stringify(body) })
}
