import createClient from 'openapi-fetch'

import { csrfHeaders, isWriteMethod } from './csrf'
import type { components, paths } from './schema'

/**
 * Typed API client, generated from the server's OpenAPI spec.
 * After an API change: `npm run generate:api` (the server must be running).
 *
 * The baseUrl is empty: requests go to /api/... on the same host and the
 * Vite dev server forwards them to Spring Boot (see vite.config.ts).
 */
export const api = createClient<paths>({ baseUrl: '' })

// ---------- unauthorized writes (session expired / logged out elsewhere) ----------
let unauthorizedHandler: (() => void) | null = null

/** Registers what happens when a write request gets a 401 (the auth store does this). */
export function onUnauthorized(handler: () => void) {
  unauthorizedHandler = handler
}

/** Called by every write path (this client and the XHR upload) on a 401. */
export function notifyUnauthorized() {
  unauthorizedHandler?.()
}

api.use({
  // Every write request carries the CSRF token from the cookie
  onRequest({ request }) {
    for (const [name, value] of Object.entries(csrfHeaders(request.method))) {
      request.headers.set(name, value)
    }
    return request
  },
  onResponse({ request, response }) {
    if (response.status === 401 && isWriteMethod(request.method)) notifyUnauthorized()
  },
})

export type Image = components['schemas']['ImageResponse']
export type Character = components['schemas']['CharacterResponse']
export type CharacterRequest = components['schemas']['CharacterRequest']
export type CharacterSummary = components['schemas']['CharacterSummary']
export type CharacterPage = components['schemas']['PageResponseCharacterResponse']
export type ImageSummary = components['schemas']['ImageSummary']
export type HomeResponse = components['schemas']['HomeResponse']
export type HomeSlot = keyof components['schemas']['HomeSlots']
export type Tag = components['schemas']['TagResponse']
export type ImageRequest = components['schemas']['ImageRequest']
export type ImagePage = components['schemas']['PageResponseImageResponse']
export type Analytics = components['schemas']['AnalyticsResponse']
export type Comment = components['schemas']['CommentResponse']
export type ImageNeighbors = components['schemas']['ImageNeighbors']
export type CommentRequest = components['schemas']['CommentRequest']
export type NamedCount = components['schemas']['NamedCount']

/** Error format of the server (RFC 9457 Problem Details). */
export interface Problem {
  status?: number
  title?: string
  detail?: string
  errors?: Record<string, string>
  existingImageId?: string
}

/** Messages for when the server sends no problem detail. */
const FALLBACK_MESSAGES: Record<number, string> = {
  401: 'Log in as an administrator to do this.',
  403: 'Only administrators can do this.',
}

export class ApiError extends Error {
  readonly problem: Problem

  constructor(
    problem: unknown,
    readonly status: number,
  ) {
    // The body may be missing or not JSON (e.g. a proxy error page)
    const p: Problem = typeof problem === 'object' && problem !== null ? (problem as Problem) : {}
    super(p.detail || FALLBACK_MESSAGES[status] || p.title || `Error ${status}`)
    this.problem = p
  }
}

/** Extracts `data` from an openapi-fetch result, or throws an ApiError. */
export function unwrap<T>(result: { data?: T; error?: unknown; response: Response }): T {
  if (result.error !== undefined || result.data === undefined) {
    throw new ApiError(result.error, result.response.status)
  }
  return result.data
}

/** For responses without a body (e.g. DELETE): throws an ApiError unless the request succeeded. */
export function ensureOk(result: { error?: unknown; response: Response }): void {
  if (result.error !== undefined || !result.response.ok) {
    throw new ApiError(result.error, result.response.status)
  }
}

export type BulkJob = components['schemas']['BulkJobResponse']
export type BulkLimits = components['schemas']['BulkLimitsResponse']
export type BulkFileResult = components['schemas']['FileResult']
