import { defineStore } from 'pinia'
import { ref } from 'vue'

import { type AuthStatus, fetchAuthStatus, LOGGED_OUT, postLogin, postLogout } from '@/api/auth'
import { ApiError, onUnauthorized } from '@/api/client'
import { csrfToken } from '@/api/csrf'

import { useNotifications } from './notifications'

/**
 * Who is logged in. Anyone may look at the images; only administrators may change
 * anything (upload, edit, delete, favorites), so admin-only UI checks `admin`.
 * `load()` runs once at app start (main.ts).
 */
export const useAuth = defineStore('auth', () => {
  const notifications = useNotifications()

  /** false until the first GET /api/auth/me has finished (successfully or not) */
  const loaded = ref(false)
  const authenticated = ref(false)
  const username = ref<string | null>(null)
  const admin = ref(false)

  function apply(status: AuthStatus) {
    authenticated.value = status.authenticated
    username.value = status.authenticated ? status.username : null
    admin.value = status.authenticated && status.admin
  }

  let loading: Promise<void> | null = null

  function load(): Promise<void> {
    loading = (async () => {
      try {
        apply(await fetchAuthStatus())
      } catch {
        apply(LOGGED_OUT) // server unreachable: browse as a guest
      } finally {
        loaded.value = true
      }
    })()
    return loading
  }

  /** Resolves once we know who is logged in (waits for the start-up check, or starts it). */
  function whenLoaded(): Promise<void> {
    if (loaded.value) return Promise.resolve()
    return loading ?? load()
  }

  /** Logs in; on failure throws an Error with a message that can be shown as is. */
  async function login(name: string, password: string): Promise<void> {
    try {
      // The CSRF cookie is set by GET /api/auth/me; fetch it if the start-up call failed
      if (!csrfToken()) await fetchAuthStatus().catch(() => undefined)
      apply(await postLogin(name, password))
    } catch (e) {
      if (e instanceof ApiError) {
        throw new Error(
          e.status === 401 ? (e.problem.detail ?? 'Invalid username or password.') : e.message,
          { cause: e },
        )
      }
      throw new Error('Logging in failed. Please try again.', { cause: e })
    }
  }

  async function logout() {
    try {
      await postLogout()
    } catch (e) {
      notifications.error(`Logging out failed: ${(e as Error).message}`)
      return
    }
    apply(LOGGED_OUT)
    notifications.success('Logged out')
    // The server may have replaced the CSRF cookie; fetch a fresh one for a next login
    await load()
  }

  /** A write request got a 401: the session is gone. */
  function sessionExpired() {
    if (!authenticated.value) return // already handled (several requests can fail at once)
    apply(LOGGED_OUT)
    notifications.error('Your session has expired. Log in again.')
  }

  onUnauthorized(sessionExpired)

  return {
    loaded,
    authenticated,
    username,
    admin,
    load,
    whenLoaded,
    login,
    logout,
    sessionExpired,
  }
})
