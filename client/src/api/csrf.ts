/**
 * CSRF protection (Spring Security's cookie-based token): the server sets the cookie
 * `XSRF-TOKEN` (readable by JavaScript, set by GET /api/auth/me) and every request that
 * changes something must echo its value in the `X-XSRF-TOKEN` header.
 */

export const CSRF_HEADER = 'X-XSRF-TOKEN'
const CSRF_COOKIE = 'XSRF-TOKEN'

/** Current CSRF token from the cookie, or null when the server has not set one yet. */
export function csrfToken(): string | null {
  for (const part of document.cookie.split(';')) {
    const [name, ...value] = part.trim().split('=')
    if (name === CSRF_COOKIE) {
      try {
        return decodeURIComponent(value.join('='))
      } catch {
        return value.join('=')
      }
    }
  }
  return null
}

/** GET and HEAD are safe; every other method needs the CSRF header (and an administrator). */
export const isWriteMethod = (method: string) => !['GET', 'HEAD'].includes(method.toUpperCase())

/** Headers to add to a request with this method: the CSRF token for writes, nothing otherwise. */
export function csrfHeaders(method: string): Record<string, string> {
  const token = isWriteMethod(method) ? csrfToken() : null
  return token ? { [CSRF_HEADER]: token } : {}
}
