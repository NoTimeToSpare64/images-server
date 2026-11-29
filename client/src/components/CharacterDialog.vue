<script setup lang="ts">
import { mdiImageOutline } from '@mdi/js'
import { computed, ref, useTemplateRef, watch } from 'vue'

import { ApiError, type Character, type CharacterRequest, type ImageSummary } from '@/api/client'
import { useCreateCharacter, useUpdateCharacter } from '@/api/queries'
import { useNotifications } from '@/stores/notifications'
import { initials, nameColor } from '@/utils/characters'

import BlurhashImage from './BlurhashImage.vue'
import ImagePickerDialog from './ImagePickerDialog.vue'

/** Create or edit a character (administrators only). `character` null = new character. */
const props = defineProps<{ character: Character | null }>()
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [character: Character] }>()

const notifications = useNotifications()
const create = useCreateCharacter()
const update = useUpdateCharacter()
const saving = computed(() => create.isPending.value || update.isPending.value)
const isNew = computed(() => !props.character)

const form = useTemplateRef<{ validate: () => Promise<{ valid: boolean }> }>('form')

const name = ref('')
const aliases = ref<string[]>([])
const description = ref('')
const profileImage = ref<ImageSummary | null>(null)
const pickerOpen = ref(false)

/** Validation errors from the server, per field */
const fieldErrors = ref<Record<string, string>>({})
const error = ref<string | null>(null)

// Fill the form each time the dialog opens
watch(
  open,
  (isOpen) => {
    if (!isOpen) return
    const c = props.character
    name.value = c?.name ?? ''
    aliases.value = [...(c?.aliases ?? [])]
    description.value = c?.description ?? ''
    profileImage.value = c?.profileImage ?? null
    fieldErrors.value = {}
    error.value = null
  },
  { immediate: true },
)

const isFieldError = (error: string, field: string) =>
  error === field || error.startsWith(`${field}[`)
function clearErrors(field: string) {
  const rest = Object.fromEntries(
    Object.entries(fieldErrors.value).filter(([f]) => !isFieldError(f, field)),
  )
  if (Object.keys(rest).length !== Object.keys(fieldErrors.value).length) fieldErrors.value = rest
}
const errorsFor = (field: string) =>
  Object.entries(fieldErrors.value)
    .filter(([f]) => isFieldError(f, field))
    .map(([, message]) => message)

watch(name, () => clearErrors('name'))
watch(aliases, () => clearErrors('aliases'))
watch(description, () => clearErrors('description'))
watch(profileImage, () => clearErrors('profileImageId'))

const rules = {
  name: [
    (v: string) => !!v?.trim() || 'Name is required',
    (v: string) => (v ?? '').length <= 100 || 'At most 100 characters',
  ],
  aliases: [
    (v: string[]) => (v ?? []).length <= 20 || 'At most 20 aliases',
    (v: string[]) =>
      (v ?? []).every((a) => a.length <= 100) || 'Each alias: at most 100 characters',
  ],
  description: [(v: string) => (v ?? '').length <= 2000 || 'At most 2000 characters'],
}

async function save() {
  if (saving.value) return
  const result = await form.value?.validate()
  if (result && !result.valid) return

  error.value = null
  fieldErrors.value = {}
  // PUT replaces everything: aliases and profile image are always sent
  const body: CharacterRequest = {
    name: name.value.trim(),
    description: description.value.trim() || undefined,
    aliases: aliases.value.map((a) => a.trim()).filter(Boolean),
    profileImageId: profileImage.value?.id,
  }
  try {
    const character = props.character
      ? await update.mutateAsync({ id: props.character.id, body })
      : await create.mutateAsync(body)
    open.value = false
    notifications.success(isNew.value ? `“${character.name}” created` : 'Changes saved')
    emit('saved', character)
  } catch (e) {
    if (!(e instanceof ApiError)) {
      error.value = (e as Error).message
      return
    }
    // 409: a character with this name already exists
    if (e.status === 409) {
      fieldErrors.value = { name: e.message }
      return
    }
    const errors = e.problem.errors
    if (errors && Object.keys(errors).length) {
      fieldErrors.value = errors
      // Errors for fields that are not in this form still need to be shown somewhere
      const known = ['name', 'aliases', 'description', 'profileImageId']
      const other = Object.entries(errors).filter(
        ([field]) => !known.some((k) => isFieldError(field, k)),
      )
      error.value = other.length ? other.map(([f, m]) => `${f}: ${m}`).join('\n') : null
    } else {
      error.value = e.message
    }
  }
}
</script>

<template>
  <v-dialog v-model="open" max-width="600" scrollable :persistent="saving">
    <v-card :title="isNew ? 'New character' : 'Edit character'">
      <v-form ref="form" @submit.prevent="save">
        <v-card-text class="fields">
          <v-text-field
            v-model="name"
            label="Name"
            :rules="rules.name"
            :counter="100"
            :error-messages="errorsFor('name')"
            hide-details="auto"
            autofocus
          />
          <v-combobox
            v-model="aliases"
            label="Aliases"
            multiple
            chips
            closable-chips
            :items="[]"
            :rules="rules.aliases"
            hint="Other names; type one and press Enter"
            persistent-hint
            :error-messages="errorsFor('aliases')"
            hide-details="auto"
          />
          <v-textarea
            v-model="description"
            label="Description"
            variant="outlined"
            density="comfortable"
            rows="3"
            auto-grow
            :rules="rules.description"
            :counter="2000"
            :error-messages="errorsFor('description')"
            hide-details="auto"
          />

          <div class="profile">
            <div class="preview" aria-hidden="true">
              <BlurhashImage
                v-if="profileImage"
                :src="profileImage.thumbnailUrl"
                alt=""
                :blurhash="profileImage.blurhash"
                :color="profileImage.dominantColor"
              />
              <div
                v-else
                class="initials"
                :style="{ backgroundColor: nameColor(name.trim() || '?') }"
              >
                {{ initials(name) }}
              </div>
            </div>
            <div class="profile-text">
              <p class="profile-label">Profile image</p>
              <p class="profile-name">
                {{ profileImage ? profileImage.name : 'None: the initials are shown instead' }}
              </p>
              <div class="profile-actions">
                <v-btn
                  :prepend-icon="mdiImageOutline"
                  variant="tonal"
                  size="small"
                  @click="pickerOpen = true"
                >
                  Choose image
                </v-btn>
                <v-btn
                  v-if="profileImage"
                  variant="text"
                  size="small"
                  color="error"
                  @click="profileImage = null"
                >
                  Remove
                </v-btn>
              </div>
              <p v-for="message in errorsFor('profileImageId')" :key="message" class="field-error">
                {{ message }}
              </p>
            </div>
          </div>

          <v-alert
            v-if="error"
            class="message"
            type="error"
            variant="tonal"
            density="compact"
            :text="error"
          />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" :disabled="saving" @click="open = false">Cancel</v-btn>
          <v-btn type="submit" color="primary" variant="flat" :loading="saving">
            {{ isNew ? 'Create' : 'Save' }}
          </v-btn>
        </v-card-actions>
      </v-form>
    </v-card>
  </v-dialog>

  <!-- A new character has no images yet, so the picker then shows all images -->
  <ImagePickerDialog
    v-model="pickerOpen"
    title="Choose a profile image"
    :current-id="profileImage?.id ?? null"
    removable
    :character-id="character?.id ?? null"
    :character-name="character?.name"
    @select="profileImage = $event"
    @remove="profileImage = null"
  />
</template>

<style scoped>
.fields {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.profile {
  display: flex;
  gap: 1rem;
  align-items: center;
}

.preview {
  flex: none;
  width: 5.5rem;
  aspect-ratio: 1;
  border-radius: 12px;
  overflow: hidden;
}

.initials {
  display: grid;
  place-items: center;
  width: 100%;
  height: 100%;
  color: #fff;
  font-size: 1.75rem;
  font-weight: 600;
}

.profile-text {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
}

.profile-text p {
  margin: 0;
}

.profile-label {
  font-size: 0.8rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.profile-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.profile-actions {
  display: flex;
  gap: 0.5rem;
  margin-top: 0.25rem;
}

.field-error {
  font-size: 0.8rem;
  color: rgb(var(--v-theme-error));
}

.message {
  white-space: pre-line;
}
</style>
