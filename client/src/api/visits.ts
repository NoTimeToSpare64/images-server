import { useAuth } from '@/stores/auth'

import { api } from './client'

/**
 * Visitor statistics: tells the server about a page view or an image opened in the viewer
 * (POST /api/visits). Fire and forget: a failure is never shown to the visitor.
 *
 * Administrators are not counted (the server checks this too). The server also ignores bots
 * and visitors with Do Not Track / Global Privacy Control, and stores no IP address or cookie.
 */

let firstPageView = true

/** Where the visitor came from: only on the first page view, and only another site. */
function externalReferrer(): string | undefined {
  if (!document.referrer) return undefined
  try {
    return new URL(document.referrer).host === location.host ? undefined : document.referrer
  } catch {
    return undefined
  }
}

async function send(body: {
  type: 'PAGE' | 'IMAGE'
  path: string
  imageId?: string
  referrer?: string
}) {
  const auth = useAuth()
  // also makes sure the CSRF cookie is there (set by GET /api/auth/me at startup)
  await auth.whenLoaded()
  if (auth.admin) return
  try {
    await api.POST('/api/visits', { body })
  } catch {
    // statistics are not worth bothering anyone about
  }
}

export function trackPageView(path: string) {
  const referrer = firstPageView ? externalReferrer() : undefined
  firstPageView = false
  void send({ type: 'PAGE', path, referrer })
}

export function trackImageView(imageId: string, path: string) {
  void send({ type: 'IMAGE', path, imageId })
}
