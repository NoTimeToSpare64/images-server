<script setup lang="ts">
import {
  mdiAlertCircleOutline,
  mdiCheckCircleOutline,
  mdiContentDuplicate,
  mdiImagePlusOutline,
  mdiSkipNextCircleOutline,
} from '@mdi/js'
import { useQuery } from '@tanstack/vue-query'
import { storeToRefs } from 'pinia'
import { computed, ref, watch } from 'vue'

import { fetchBulkLimits, nameFromFilename } from '@/api/bulkUpload'
import type { BulkFileResult } from '@/api/client'
import { fetchTags } from '@/api/queries'
import { useBulkUpload } from '@/stores/bulkUpload'

import CharacterSelect from './CharacterSelect.vue'

/**
 * Upload: one or more images (JPEG, PNG, GIF, WebP), or one zip file with images.
 * - Images are sent one by one; with a single image you can also set its name and description.
 * - A zip is processed by the server in the background.
 * This dialog may be closed while the upload runs (progress is then shown in the app bar).
 */
const upload = useBulkUpload()
const { phase, uploadProgress, job, error, busy, percent, dialogOpen } = storeToRefs(upload)

// ---------- form ----------
const files = ref<File | File[] | undefined>(undefined)
const selected = computed<File[]>(() =>
  Array.isArray(files.value) ? files.value : files.value ? [files.value] : [],
)

const IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/gif', 'image/webp']
const isZip = (f: File) => /\.zip$/i.test(f.name) || f.type.includes('zip')
const isImage = (f: File) => IMAGE_TYPES.includes(f.type) || /\.(jpe?g|png|gif|webp)$/i.test(f.name)

/** 'zip' = one zip file, 'images' = only images, null = nothing (valid) chosen */
const mode = computed<'zip' | 'images' | null>(() => {
  const all = selected.value
  if (all.length === 1 && all[0] && isZip(all[0])) return 'zip'
  if (all.length > 0 && all.every(isImage)) return 'images'
  return null
})
const selectionError = computed(() => {
  const all = selected.value
  if (all.length === 0 || mode.value) return null
  if (all.some(isZip)) return 'Choose one zip file, or images — not both.'
  const other = all.find((f) => !isImage(f))
  return `${other?.name ?? 'This file'} is not a supported image (JPEG, PNG, GIF or WebP) or zip file.`
})
const singleImage = computed(() =>
  mode.value === 'images' && selected.value.length === 1 ? selected.value[0] : null,
)
// The server's limits: a zip above its limit is refused here, before gigabytes are sent
// (a server that stops reading halfway only shows up as "unreachable" in the browser)
const { data: limits } = useQuery({
  queryKey: ['bulk', 'limits'],
  queryFn: fetchBulkLimits,
  staleTime: Infinity,
})
const maxImageSize = computed(() => limits.value?.maxImageSize ?? 10 * 1024 * 1024)
const tooLarge = computed(() =>
  mode.value === 'images' ? selected.value.filter((f) => f.size > maxImageSize.value) : [],
)
const zipTooLarge = computed(() => {
  const zip = selected.value[0]
  const max = limits.value?.maxZipSize
  return mode.value === 'zip' && zip && max !== undefined && zip.size > max
})

// a single image gets its own name and description (prefilled from the file name)
const name = ref('')
const description = ref('')
watch(singleImage, (file) => {
  name.value = file ? nameFromFilename(file.name) : ''
  description.value = ''
})

const characterIds = ref<string[]>([])
const tags = ref<string[]>([])
const artist = ref('')
const allowDuplicate = ref(false)

const tagSearch = ref('')
const tagSuggestions = ref<string[]>([])
watch(tagSearch, async (query) => {
  try {
    tagSuggestions.value = (await fetchTags(query ?? '')).map((t) => t.name)
  } catch {
    tagSuggestions.value = []
  }
})

const zipLimitText = computed(() =>
  limits.value ? ` (max ${formatSize(limits.value.maxZipSize)})` : '',
)

const canStart = computed(
  () => mode.value !== null && !zipTooLarge.value && !(singleImage.value && !name.value.trim()),
)

function start() {
  if (!canStart.value) return
  const options = {
    characterIds: characterIds.value,
    tags: tags.value,
    artist: artist.value,
    allowDuplicate: allowDuplicate.value,
  }
  const zip = selected.value[0]
  if (mode.value === 'zip' && zip) {
    upload.start(zip, options)
  } else {
    upload.startImages(selected.value, {
      ...options,
      name: name.value,
      description: description.value,
    })
  }
}

const sectionTitle = computed(() => {
  if (singleImage.value) return 'Details'
  if (mode.value === 'zip') return 'For all images in the zip (optional)'
  return 'For all images (optional)'
})

function another() {
  files.value = undefined
  upload.reset()
}

function close() {
  dialogOpen.value = false
  // Done and closed: start with an empty form next time (settings are kept)
  if (phase.value === 'done') setTimeout(another, 300)
}

// ---------- result ----------
const summary = computed(() => {
  const j = job.value
  if (!j) return []
  return [
    { label: 'added', count: j.created, color: 'success', icon: mdiCheckCircleOutline },
    { label: 'already existed', count: j.duplicates, color: 'info', icon: mdiContentDuplicate },
    { label: 'skipped', count: j.skipped, color: 'warning', icon: mdiSkipNextCircleOutline },
    { label: 'failed', count: j.failed, color: 'error', icon: mdiAlertCircleOutline },
  ].filter((s) => s.count > 0)
})

const title = computed(() => {
  if (phase.value !== 'done') return 'Upload images'
  switch (job.value?.status) {
    case 'CANCELLED':
      return 'Upload cancelled'
    case 'FAILED':
      return 'Upload failed'
    default:
      return 'Upload complete'
  }
})

const resultText = computed(() => {
  const j = job.value
  if (!j) return ''
  const files = j.total === 1 ? 'file' : 'files'
  const rest = j.status === 'CANCELLED' ? '; the rest was not processed' : ''
  return `${j.processed} of ${j.total} ${files} processed${rest}.`
})

const statusText: Record<BulkFileResult['status'], string> = {
  CREATED: 'Added',
  DUPLICATE: 'Already exists',
  SKIPPED: 'Skipped',
  FAILED: 'Failed',
}
const statusColor: Record<BulkFileResult['status'], string> = {
  CREATED: 'success',
  DUPLICATE: 'info',
  SKIPPED: 'warning',
  FAILED: 'error',
}

function formatSize(bytes: number) {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`
  return `${(bytes / 1024 / 1024 / 1024).toFixed(2)} GB`
}
</script>

<template>
  <v-dialog
    :model-value="dialogOpen"
    max-width="640"
    scrollable
    @update:model-value="(open: boolean) => (open ? (dialogOpen = true) : close())"
  >
    <v-card :title="title">
      <v-card-text>
        <!-- ---------- form ---------- -->
        <template v-if="phase === 'idle'">
          <v-file-upload
            v-model="files"
            accept="image/jpeg,image/png,image/gif,image/webp,.zip,application/zip,application/x-zip-compressed"
            title="Drop images or a zip file here"
            :icon="mdiImagePlusOutline"
            density="comfortable"
            multiple
            clearable
          />
          <p v-if="selectionError" class="hint error">{{ selectionError }}</p>
          <template v-else-if="mode">
            <p class="hint">
              <template v-if="mode === 'zip'">
                Zip file · {{ formatSize(selected[0]?.size ?? 0) }}. Folders inside are fine; other
                files are skipped. Each image is named after its file name.
              </template>
              <template v-else-if="selected.length > 1">
                {{ selected.length }} images. Each image is named after its file name.
              </template>
            </p>
            <p v-if="zipTooLarge" class="hint error">
              This zip is larger than the server accepts ({{
                formatSize(limits?.maxZipSize ?? 0)
              }}). Split it into smaller zips, or raise
              <code>spring.servlet.multipart.max-file-size</code>
              on the server.
            </p>
            <p v-if="tooLarge.length" class="hint warning">
              Larger than {{ formatSize(maxImageSize) }}, will be skipped:
              {{ tooLarge.map((f) => f.name).join(', ') }}
            </p>
          </template>
          <p v-else class="hint">
            One or more images (JPEG, PNG, GIF or WebP, max {{ formatSize(maxImageSize) }} each), or
            one zip file with images{{ zipLimitText }}.
          </p>

          <p class="section">{{ sectionTitle }}</p>
          <div class="fields">
            <template v-if="singleImage">
              <v-text-field
                v-model="name"
                class="full"
                label="Name"
                maxlength="200"
                :error-messages="name.trim() ? [] : ['Name is required']"
                hide-details="auto"
              />
              <v-textarea
                v-model="description"
                class="full"
                label="Description"
                maxlength="2000"
                rows="2"
                auto-grow
              />
            </template>
            <CharacterSelect v-model="characterIds" class="full" />
            <v-text-field v-model="artist" class="full" label="Artist" maxlength="200" />
            <v-combobox
              v-model="tags"
              v-model:search="tagSearch"
              class="full"
              :items="tagSuggestions"
              label="Tags"
              multiple
              chips
              closable-chips
              hint="Type a tag and press Enter"
              hide-details="auto"
            />
          </div>
          <v-checkbox
            v-model="allowDuplicate"
            label="Also save images that already exist"
            color="primary"
            density="compact"
            hide-details
          />

          <v-alert v-if="error" type="error" variant="tonal" class="mt-3" :text="error" />
        </template>

        <!-- ---------- sending ---------- -->
        <div v-else-if="phase === 'uploading'" class="busy" aria-live="polite">
          <p>Sending… {{ uploadProgress }}%</p>
          <v-progress-linear :model-value="uploadProgress" color="primary" height="8" rounded />
        </div>

        <!-- ---------- processing on the server ---------- -->
        <div v-else-if="phase === 'processing' && job" class="busy" aria-live="polite">
          <p>
            <template v-if="job.status === 'QUEUED'">Queued, waiting for the server…</template>
            <template v-else
              >Processing: {{ job.processed }} of {{ job.total }} ({{ percent }}%)</template
            >
          </p>
          <v-progress-linear
            :model-value="percent"
            :indeterminate="job.status === 'QUEUED'"
            color="primary"
            height="8"
            rounded
          />
          <p v-if="job.currentFile" class="hint current">{{ job.currentFile }}</p>
          <div class="summary">
            <v-chip
              v-for="s in summary"
              :key="s.label"
              :color="s.color"
              :prepend-icon="s.icon"
              size="small"
              variant="tonal"
            >
              {{ s.count }} {{ s.label }}
            </v-chip>
          </div>
          <p class="hint">
            You can close this dialog; the upload continues in the background and its progress is
            shown in the app bar.
          </p>
        </div>

        <!-- ---------- result ---------- -->
        <template v-else-if="phase === 'done' && job">
          <v-alert
            v-if="job.status === 'FAILED'"
            type="error"
            variant="tonal"
            :text="job.error ?? ''"
          />
          <p aria-live="polite">{{ resultText }}</p>
          <div class="summary">
            <v-chip
              v-for="s in summary"
              :key="s.label"
              :color="s.color"
              :prepend-icon="s.icon"
              variant="tonal"
            >
              {{ s.count }} {{ s.label }}
            </v-chip>
          </div>

          <v-list v-if="job.problems.length" density="compact" class="problems" lines="two">
            <v-list-item v-for="p in job.problems" :key="p.filename" :title="p.filename">
              <template #subtitle>{{ p.message }}</template>
              <template #append>
                <v-chip size="x-small" :color="statusColor[p.status]" variant="tonal">
                  {{ statusText[p.status] }}
                </v-chip>
              </template>
            </v-list-item>
          </v-list>
        </template>
      </v-card-text>

      <v-card-actions>
        <v-spacer />
        <template v-if="phase === 'idle'">
          <v-btn variant="text" @click="close">Cancel</v-btn>
          <v-btn color="primary" variant="flat" :disabled="!canStart" @click="start">
            Upload
          </v-btn>
        </template>
        <template v-else-if="busy">
          <v-btn variant="text" color="error" @click="upload.cancel()">Stop upload</v-btn>
          <v-btn variant="flat" @click="close">Continue in background</v-btn>
        </template>
        <template v-else-if="phase === 'done'">
          <v-btn variant="text" @click="another">Upload more</v-btn>
          <v-btn color="primary" variant="flat" @click="close">Done</v-btn>
        </template>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<style scoped>
.hint {
  margin: 0.5rem 0 0;
  font-size: 0.85rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.hint.error {
  color: rgb(var(--v-theme-error));
}

.hint.warning {
  color: rgb(var(--v-theme-warning));
}

.hint.current {
  margin: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.section {
  margin: 1.25rem 0 0.5rem;
  font-size: 0.9rem;
}

.fields {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0.75rem;
}

.fields .full {
  grid-column: 1 / -1;
}

.busy {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: 1rem 0;
}

.busy p {
  margin: 0;
}

.summary {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin: 0.25rem 0;
}

.problems {
  max-height: 16rem;
  overflow-y: auto;
  border: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
  border-radius: 8px;
}

@media (max-width: 560px) {
  .fields {
    grid-template-columns: 1fr;
  }
}
</style>
