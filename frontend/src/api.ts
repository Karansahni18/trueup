const TOKEN_KEY = 'trueup.token'

export function getToken(): string | null {
  return sessionStorage.getItem(TOKEN_KEY)
}

export function setToken(token: string | null): void {
  if (token) {
    sessionStorage.setItem(TOKEN_KEY, token)
  } else {
    sessionStorage.removeItem(TOKEN_KEY)
  }
}

export class ApiError extends Error {
  readonly status: number
  readonly problems: string[]

  constructor(status: number, message: string, problems: string[] = []) {
    super(message)
    this.status = status
    this.problems = problems
  }
}

/** Calls the backend, adds the login token, and turns error answers into a readable message. */
export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers)
  const token = getToken()
  if (token) {
    headers.set('Authorization', `Bearer ${token}`)
  }
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }

  const response = await fetch(path, { ...options, headers })

  if (response.status === 401) {
    setToken(null) // the token is missing, wrong or expired, so forget it
  }
  if (response.status === 502 || response.status === 504) {
    throw new ApiError(response.status, 'The TrueUp server is not reachable. Is the backend running?')
  }
  if (!response.ok) {
    let message = `Request failed (${response.status})`
    let problems: string[] = []
    try {
      const problem = await response.json()
      if (problem && typeof problem.detail === 'string') {
        message = problem.detail
      }
      if (problem && Array.isArray(problem.problems)) {
        problems = problem.problems.map(String)
      }
    } catch {
      // the error had no JSON body; keep the simple message
    }
    throw new ApiError(response.status, message, problems)
  }
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}