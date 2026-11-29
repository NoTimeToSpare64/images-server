import { useQueryClient } from '@tanstack/vue-query'
import { defineStore } from 'pinia'
import { computed, ref, watch } from 'vue'

import {
  type BulkUploadOptions,
  cancelBulkJob,
  getBulkJob,
  isFinished,
  nameFromFilename,
  startBulkUpload,
  uploadImage,
} from '@/api/bulkUpload'
import { ApiError, type BulkJob, notifyUnauthorized } from '@/api/client'
import { queryKeys } from '@/api/queries'

import { useAuth } from './auth'
import { useNotifications } from './notifications'

/** 'idle' = nothing running, 'uploading' = sending the zip, 'processing' = server is processing, 'done' = finished */
export type UploadPhase = 'idle' | 'uploading' | 'processing' | 'done'

const STORAGE_KEY = 'image-server:bulk-job'
const POLL_INTERVAL = 1000
const REFRESH_GALLERY_EVERY = 4000
const MAX_IMAGE_SIZE = 10 * 1024 * 1024

/** Shared settings for an upload (zip or images). */
export type UploadOptions = Omit<BulkUploadOptions, 'onProgress' | 'signal'>

/**
 * Tracks the running upload, independently of the upload dialog: you can close the
 * dialog and keep working while it runs in the background.
 *
 * - A zip is processed by the server (bulk job); the client polls its progress.
 *   After a page refresh, a running zip upload is picked up again (sessionStorage).
 * - Separate images are sent one by one from the browser. Their progress is kept in a
 *   job object of the same shape, so the dialog and the top bar show both the same way.

 * Uploading is for administrators only: nothing here runs for guests.
 */
export const useBulkUpload = defineStore('bulkUpload', () => {
  const queryClient = useQueryClient()
  const notifications = useNotifications()
  const auth = useAuth()

  const phase = ref<UploadPhase>('idle')
  const uploadProgress = ref(0)
  const job = ref<BulkJob | null>(null)
  const error = ref<string | null>(null)
  const dialogOpen = ref(false)

  let uploadAbort: AbortController | null = null
  let pollTimer: ReturnType<typeof setTimeout> | undefined
  let lastGalleryRefresh = 0
  let lastCreated = 0
  /** Separate images are being uploaded from the browser (no server job to poll) */
  let localUpload = false
  let localCancelled = false
  let currentFraction = 0

  const busy = computed(() => phase.value === 'uploading' || phase.value === 'processing')
  const percent = computed(() => {
    if (phase.value === 'uploading') return uploadProgress.value
    const j = job.value
    if (!j || j.total === 0) return 0
    // separate images: also count the part of the current file that has been sent
    const done = j.processed + (localUpload && j.status === 'RUNNING' ? currentFraction : 0)
    return Math.round((done / j.total) * 100)
  })

  async function start(file: File, options: UploadOptions) {
    localUpload = false
    error.value = null
    job.value = null
    uploadProgress.value = 0
    phase.value = 'uploading'
    uploadAbort = new AbortController()
    try {
      const started = await startBulkUpload(file, {
        ...options,
        signal: uploadAbort.signal,
        onProgress: (fraction) => (uploadProgress.value = Math.round(fraction * 100)),
      })
      track(started)
    } catch (e) {
      phase.value = 'idle'
      if ((e as Error).name !== 'AbortError') error.value = (e as Error).message
    } finally {
      uploadAbort = null
    }
  }

  /**
   * Uploads separate images one by one (POST /api/images). With one image, `name` and
   * `description` are used; otherwise each image is named after its file name.
   */
  async function startImages(
    files: File[],
    options: UploadOptions & { name?: string; description?: string },
  ) {
    localUpload = true
    localCancelled = false
    error.value = null
    uploadProgress.value = 0
    const now = new Date().toISOString()
    const current: BulkJob = {
      id: 'local',
      status: 'RUNNING',
      filename: files.length === 1 ? files[0]?.name : `${files.length} images`,
      total: files.length,
      processed: 0,
      created: 0,
      duplicates: 0,
      skipped: 0,
      failed: 0,
      problems: [],
      createdAt: now,
      startedAt: now,
    }
    job.value = current
    phase.value = 'processing'
    lastGalleryRefresh = Date.now()

    for (const file of files) {
      if (localCancelled) break
      const j = job.value
      if (!j) return
      j.currentFile = file.name
      currentFraction = 0
      const result = await uploadOne(
        file,
        files.length === 1 ? options : { ...options, name: undefined, description: undefined },
      )
      if (result === 'unauthorized') {
        j.status = 'FAILED'
        j.error = 'You are no longer logged in.'
        break
      }
      if (result === 'cancelled') break
      j.processed++
      if (result.status === 'CREATED') j.created++
      else {
        if (result.status === 'DUPLICATE') j.duplicates++
        else if (result.status === 'SKIPPED') j.skipped++
        else j.failed++
        j.problems.push(result)
      }
      if (j.created > 0 && Date.now() - lastGalleryRefresh > REFRESH_GALLERY_EVERY) {
        lastGalleryRefresh = Date.now()
        queryClient.invalidateQueries({ queryKey: queryKeys.images })
      }
    }

    const j = job.value
    if (!j) return
    j.currentFile = undefined
    if (j.status === 'RUNNING') j.status = localCancelled ? 'CANCELLED' : 'COMPLETED'
    j.finishedAt = new Date().toISOString()
    uploadAbort = null
    finished(j)
  }

  type FileResult = BulkJob['problems'][number]

  async function uploadOne(
    file: File,
    options: UploadOptions & { name?: string; description?: string },
  ): Promise<FileResult | 'cancelled' | 'unauthorized'> {
    const filename = file.name
    if (file.size > MAX_IMAGE_SIZE) {
      return { filename, status: 'SKIPPED', message: 'Larger than 10 MB' }
    }
    uploadAbort = new AbortController()
    try {
      const image = await uploadImage(file, {
        ...options,
        name: options.name?.trim() || nameFromFilename(filename),
        signal: uploadAbort.signal,
        onProgress: (fraction) => (currentFraction = fraction),
      })
      return { filename, status: 'CREATED', imageId: image.id }
    } catch (e) {
      if ((e as Error).name === 'AbortError') return 'cancelled'
      if (!(e instanceof ApiError))
        return { filename, status: 'FAILED', message: (e as Error).message }
      if (e.status === 401 || e.status === 403) return 'unauthorized'
      if (e.status === 409) {
        return {
          filename,
          status: 'DUPLICATE',
          existingImageId: e.problem.existingImageId,
          message: 'Already exists',
        }
      }
      if (e.status === 413) return { filename, status: 'SKIPPED', message: 'Larger than 10 MB' }
      return { filename, status: 'FAILED', message: e.message }
    }
  }

  function track(started: BulkJob) {
    job.value = started
    phase.value = 'processing'
    lastCreated = 0
    remember(started.id)
    poll()
  }

  async function poll() {
    clearTimeout(pollTimer)
    const current = job.value
    if (!current) return
    try {
      const latest = await getBulkJob(current.id)
      job.value = latest
      // Refresh the gallery along the way, so new images already show up
      const now = Date.now()
      if (latest.created > lastCreated && now - lastGalleryRefresh > REFRESH_GALLERY_EVERY) {
        lastCreated = latest.created
        lastGalleryRefresh = now
        queryClient.invalidateQueries({ queryKey: queryKeys.images })
      }
      if (isFinished(latest)) {
        finished(latest)
        return
      }
    } catch (e) {
      if (e instanceof ApiError && (e.status === 401 || e.status === 403)) {
        // No longer logged in as an administrator: stop following the job (it is picked up
        // again after logging back in, because it stays in sessionStorage)
        if (e.status === 401) notifyUnauthorized()
        stopTracking()
        return
      }
      if (e instanceof ApiError && e.status === 404) {
        // Server restarted or job expired: progress can no longer be retrieved
        phase.value = 'idle'
        job.value = null
        forget()
        notifications.error('Upload progress is no longer available (server restarted?).')
        return
      }
      // temporary error: just try again
    }
    pollTimer = setTimeout(poll, POLL_INTERVAL)
  }

  async function finished(latest: BulkJob) {
    phase.value = 'done'
    forget()
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: queryKeys.images }),
      queryClient.invalidateQueries({ queryKey: queryKeys.characters }),
      queryClient.invalidateQueries({ queryKey: ['tags'] }),
    ])
    // Notify if the dialog is closed (otherwise the result is already on screen)
    if (!dialogOpen.value) {
      if (latest.status === 'FAILED') {
        notifications.error(`Upload ${latest.filename ?? ''} failed: ${latest.error ?? ''}`)
      } else {
        notifications.success(
          `Upload done: ${latest.created} added` +
            (latest.total - latest.created > 0
              ? `, ${latest.total - latest.created} not added`
              : ''),
        )
      }
    }
  }

  async function cancel() {
    if (localUpload) {
      // separate images: stop after aborting the file that is being sent
      localCancelled = true
      uploadAbort?.abort()
      return
    }
    if (phase.value === 'uploading') {
      uploadAbort?.abort()
      return
    }
    if (job.value && phase.value === 'processing') {
      try {
        job.value = await cancelBulkJob(job.value.id)
      } catch (e) {
        notifications.error(`Cancelling failed: ${(e as Error).message}`)
      }
    }
  }

  /** Stops polling without forgetting the job (used when the administrator logs out). */
  function stopTracking() {
    clearTimeout(pollTimer)
    if (localUpload) {
      // logged out halfway: stop sending the rest
      localCancelled = true
      uploadAbort?.abort()
    }
    if (phase.value === 'processing') {
      phase.value = 'idle'
      job.value = null
    }
  }

  /** Dismiss the result and go back to the form. */
  function reset() {
    if (busy.value) return
    phase.value = 'idle'
    job.value = null
    error.value = null
    uploadProgress.value = 0
  }

  // ---------- resume after refresh ----------
  function remember(id: string) {
    try {
      sessionStorage.setItem(STORAGE_KEY, id)
    } catch {
      // no storage available: just no resuming after a refresh
    }
  }
  function forget() {
    try {
      sessionStorage.removeItem(STORAGE_KEY)
    } catch {
      // same as above
    }
  }
  async function resume() {
    let id: string | null = null
    try {
      id = sessionStorage.getItem(STORAGE_KEY)
    } catch {
      return
    }
    if (!id || job.value) return
    try {
      const existing = await getBulkJob(id)
      if (isFinished(existing)) forget()
      else track(existing)
    } catch {
      forget()
    }
  }

  // Only for administrators, so wait until we know who is logged in. Logging out stops the
  // polling and closes the dialog; logging back in picks a running upload up again.
  watch(
    () => auth.loaded && auth.admin,
    (isAdmin) => {
      if (isAdmin) {
        resume()
      } else {
        stopTracking()
        dialogOpen.value = false
      }
    },
    { immediate: true },
  )

  return {
    phase,
    uploadProgress,
    job,
    error,
    dialogOpen,
    busy,
    percent,
    start,
    startImages,
    cancel,
    reset,
  }
})
