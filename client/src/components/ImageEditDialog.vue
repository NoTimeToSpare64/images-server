<script setup lang="ts">
import { computed, ref, useTemplateRef, watch } from 'vue'

import { ApiError, type Image, type ImageRequest } from '@/api/client'
import { fetchTags, useUpdateImage } from '@/api/queries'
import { useNotifications } from '@/stores/notifications'

import CharacterSelect from './CharacterSelect.vue'

/** Edit an image's metadata (administrators only). */
const props = defineProps<{
  image: Image | null
  /** z-index, so the dialog can be shown above the full-screen viewer */
  zIndex?: number
}>()
const open = defineModel<boolean>({ required: true })

const notifications = useNotifications()
const update = useUpdateImage()

const form = useTemplateRef<{ validate: () => Promise<{ valid: boolean }> }>('form')

const name = ref('')
const description = ref('')
const artist = ref('')
const characterIds = ref<string[]>([])
const tags = ref<string[]>([])

/** Validation errors from the server, per field */
const fieldErrors = ref<Record<string, string>>({})
const error = ref<string | null>(null)

// Fill the form with the image each time the dialog opens
watch(
  open,
  (isOpen) => {
    const image = props.image
    if (!isOpen || !image) return
    name.value = image.name
    description.value = image.description ?? ''
    artist.value = image.artist ?? ''
    characterIds.value = image.characters.map((c) => c.id)
    tags.value = [...image.tags]
    fieldErrors.value = {}
    error.value = null
  },
  { immediate: true },
)

// A changed field no longer shows its server error
watch(name, () => clearFieldError('name'))
watch(description, () => clearFieldError('description'))
watch(artist, () => clearFieldError('artist'))
watch(characterIds, () => clearFieldErrors('characterIds'))
watch(tags, () => clearFieldErrors('tags'))
function clearFieldError(field: string) {
  if (field in fieldErrors.value) {
    const rest = { ...fieldErrors.value }
    delete rest[field]
    fieldErrors.value = rest
  }
}
/** Clears a list field's errors, including those for single entries ("tags[0]") */
function clearFieldErrors(field: string) {
  const rest = Object.fromEntries(
    Object.entries(fieldErrors.value).filter(([f]) => !isListFieldError(f, field)),
  )
  if (Object.keys(rest).length !== Object.keys(fieldErrors.value).length) fieldErrors.value = rest
}
const isListFieldError = (error: string, field: string) =>
  error === field || error.startsWith(`${field}[`)

/** Server errors for a list field, including those for single entries ("tags[0]") */
const listErrors = (field: string) =>
  Object.entries(fieldErrors.value)
    .filter(([f]) => isListFieldError(f, field))
    .map(([, message]) => message)
const tagErrors = computed(() => listErrors('tags'))
const characterErrors = computed(() => listErrors('characterIds'))

const tagSearch = ref('')
const tagSuggestions = ref<string[]>([])
watch(tagSearch, async (query) => {
  if (!open.value) return
  try {
    tagSuggestions.value = (await fetchTags(query ?? '')).map((t) => t.name)
  } catch {
    tagSuggestions.value = []
  }
})

const rules = {
  name: [
    (v: string) => !!v?.trim() || 'Name is required',
    (v: string) => (v ?? '').length <= 200 || 'At most 200 characters',
  ],
  description: [(v: string) => (v ?? '').length <= 2000 || 'At most 2000 characters'],
  artist: [(v: string) => (v ?? '').length <= 200 || 'At most 200 characters'],
}

async function save() {
  const image = props.image
  if (!image || update.isPending.value) return
  const result = await form.value?.validate()
  if (result && !result.valid) return

  error.value = null
  fieldErrors.value = {}
  const body: ImageRequest = {
    name: name.value.trim(),
    description: description.value.trim() || undefined,
    artist: artist.value.trim() || undefined,
    characterIds: characterIds.value,
    tags: tags.value.map((t) => t.trim()).filter(Boolean),
  }
  try {
    await update.mutateAsync({ id: image.id, body })
    open.value = false
    notifications.success('Changes saved')
  } catch (e) {
    const errors = e instanceof ApiError ? e.problem.errors : undefined
    if (errors && Object.keys(errors).length) {
      fieldErrors.value = errors
      // Errors for fields that are not in this form still need to be shown somewhere
      const known = ['name', 'description', 'artist']
      const other = Object.entries(errors).filter(
        ([field]) =>
          !known.includes(field) &&
          !isListFieldError(field, 'tags') &&
          !isListFieldError(field, 'characterIds'),
      )
      error.value = other.length ? other.map(([f, m]) => `${f}: ${m}`).join('\n') : null
    } else {
      error.value = (e as Error).message
    }
  }
}
</script>

<template>
  <v-dialog
    v-model="open"
    max-width="600"
    scrollable
    :persistent="update.isPending.value"
    :z-index="zIndex"
  >
    <v-card title="Edit image">
      <v-form ref="form" @submit.prevent="save">
        <v-card-text class="fields">
          <v-text-field
            v-model="name"
            class="full"
            label="Name"
            :rules="rules.name"
            :counter="200"
            :error-messages="fieldErrors.name"
            hide-details="auto"
            autofocus
          />
          <v-textarea
            v-model="description"
            class="full"
            label="Description"
            variant="outlined"
            density="comfortable"
            rows="3"
            auto-grow
            :rules="rules.description"
            :counter="2000"
            :error-messages="fieldErrors.description"
            hide-details="auto"
          />
          <v-text-field
            v-model="artist"
            class="full"
            label="Artist"
            :rules="rules.artist"
            :error-messages="fieldErrors.artist"
            hide-details="auto"
          />
          <CharacterSelect
            v-model="characterIds"
            class="full"
            :known="image?.characters"
            :error-messages="characterErrors"
          />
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
            :error-messages="tagErrors"
            hide-details="auto"
          />
          <v-alert
            v-if="error"
            class="full message"
            type="error"
            variant="tonal"
            density="compact"
            :text="error"
          />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" :disabled="update.isPending.value" @click="open = false">
            Cancel
          </v-btn>
          <v-btn type="submit" color="primary" variant="flat" :loading="update.isPending.value">
            Save
          </v-btn>
        </v-card-actions>
      </v-form>
    </v-card>
  </v-dialog>
</template>

<style scoped>
.fields {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0.75rem;
}

.fields .full {
  grid-column: 1 / -1;
}

.message {
  white-space: pre-line;
}

@media (max-width: 560px) {
  .fields {
    grid-template-columns: 1fr;
  }
}
</style>
