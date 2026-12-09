import {
  api,
  ApiError,
  type BulkJob,
  type BulkLimits,
  type Image,
  notifyUnauthorized,
  unwrap,
} from './client'
import { csrfHeaders } from './csrf'

export interface BulkUploadOptions {
  /** Characters shown in the image(s) */
  characterIds?: string[]
  tags?: string[]
  artist?: string
  allowDuplicate?: boolean
  /** Progress of sending the file, 0..1 (processing on the server follows afterwards) */
  onProgress?: (fraction: number) => void
  signal?: AbortSignal
}

/** POSTs a multipart form with XMLHttpRequest, because fetch does not report upload progress. */
function postForm<T>(
  url: string,
  form: FormData,
  options: Pick<BulkUploadOptions, 'onProgress' | 'signal'>,
): Promise<T> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    xhr.open('POST', url)
    xhr.responseType = 'json'
    for (const [name, value] of Object.entries(csrfHeaders('POST'))) {
      xhr.setRequestHeader(name, value)
    }

    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable) options.onProgress?.(event.loaded / event.total)
    }
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) {
        resolve(xhr.response as T)
      } else {
        if (xhr.status === 401) notifyUnauthorized()
        reject(new ApiError(xhr.response, xhr.status))
      }
    }
    // No response at all: the server is down, or it closed the connection while the file was
    // still being sent (e.g. a zip above its limit, which the upload dialog normally catches first)
    xhr.onerror = () =>
      reject(
        new ApiError(
          {
            detail:
              'The upload was interrupted: the server is unreachable or closed the connection',
          },
          0,
        ),
      )
    xhr.onabort = () => reject(new DOMException('Upload cancelled', 'AbortError'))

    options.signal?.addEventListener('abort', () => xhr.abort(), { once: true })
    xhr.send(form)
  })
}

function appendShared(form: FormData, options: BulkUploadOptions) {
  for (const id of options.characterIds ?? []) form.append('characterIds', id)
  if (options.artist?.trim()) form.append('artist', options.artist.trim())
  for (const tag of options.tags ?? []) form.append('tags', tag)
}

const duplicateParam = (options: BulkUploadOptions) =>
  options.allowDuplicate ? '?allowDuplicate=true' : ''

/**
 * Sends a zip file to POST /api/images/bulk. The server validates the zip and
 * starts processing in the background; the response is the job (202 Accepted).
 */
export function startBulkUpload(file: File, options: BulkUploadOptions = {}): Promise<BulkJob> {
  const form = new FormData()
  form.append('file', file)
  appendShared(form, options)
  return postForm(`/api/images/bulk${duplicateParam(options)}`, form, options)
}

export interface ImageUploadOptions extends BulkUploadOptions {
  name: string
  description?: string
}

/** Uploads a single image to POST /api/images (201 with the new image). */
export function uploadImage(file: File, options: ImageUploadOptions): Promise<Image> {
  const form = new FormData()
  form.append('file', file)
  form.append('name', options.name)
  if (options.description?.trim()) form.append('description', options.description.trim())
  appendShared(form, options)
  return postForm(`/api/images${duplicateParam(options)}`, form, options)
}

/** Image name from a file name, the same way the server does it for zips: "IMG_2024_summer.jpg" → "IMG 2024 summer". */
export function nameFromFilename(filename: string): string {
  const dot = filename.lastIndexOf('.')
  const base = dot > 0 ? filename.slice(0, dot) : filename
  const name = base.replaceAll('_', ' ').replace(/\s+/g, ' ').trim() || 'Image'
  return name.slice(0, 200)
}

/** The server's upload limits (in bytes), so a file can be refused before it is sent. */
export async function fetchBulkLimits(): Promise<BulkLimits> {
  return unwrap(await api.GET('/api/images/bulk/limits'))
}

export async function getBulkJob(id: string): Promise<BulkJob> {
  return unwrap(await api.GET('/api/images/bulk/{id}', { params: { path: { id } } }))
}

export async function cancelBulkJob(id: string): Promise<BulkJob> {
  return unwrap(await api.DELETE('/api/images/bulk/{id}', { params: { path: { id } } }))
}

export const isFinished = (job: BulkJob) =>
  job.status === 'COMPLETED' || job.status === 'CANCELLED' || job.status === 'FAILED'
