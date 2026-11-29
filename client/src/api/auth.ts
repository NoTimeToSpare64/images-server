import { ApiError } from './client'
import { csrfHeaders } from './csrf'

/**
 * Login endpoints. These are not in schema.d.ts (yet), so they use plain fetch.
 * Session cookie login: the browser keeps the session cookie, we only send the CSRF header.
 */

export interface AuthStatus {
  authenticated: boolean
  username: string | null
  admin: boolean
}

export const LOGGED_OUT: AuthStatus = { authenticated: false, username: null, admin: false }

async function request(method: 'GET' | 'POST', url: string, body?: unknown): Promise<Response> {
  const init: RequestInit = {
    method,
    credentials: 'same-origin',
    headers: { Accept: 'application/json', ...csrfHeaders(method) },
  }
  if (body !== undefined) {
    init.headers = { ...init.headers, 'Content-Type': 'application/json' }
    init.body = JSON.stringify(body)
  }
  let response: Response
  try {
    response = await fetch(url, init)
  } catch {
    throw new ApiError({ detail: 'The server is unreachable' }, 0)
  }
  if (!response.ok) {
    const problem: unknown = await response.json().catch(() => null)
    throw new ApiError(problem, response.status)
  }
  return response
}

/** GET /api/auth/me: who is logged in. Also makes the server set the XSRF-TOKEN cookie. */
export async function fetchAuthStatus(): Promise<AuthStatus> {
  return (await (await request('GET', '/api/auth/me')).json()) as AuthStatus
}

/** POST /api/auth/login; wrong credentials → ApiError 401 ("Invalid username or password."). */
export async function postLogin(username: string, password: string): Promise<AuthStatus> {
  return (await (
    await request('POST', '/api/auth/login', { username, password })
  ).json()) as AuthStatus
}

/** POST /api/auth/logout (204). */
export async function postLogout(): Promise<void> {
  await request('POST', '/api/auth/logout')
}
