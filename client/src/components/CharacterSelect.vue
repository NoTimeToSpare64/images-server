<script setup lang="ts">
import { useQueryClient } from '@tanstack/vue-query'
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'

import { ApiError, type CharacterSummary, type ImageSummary } from '@/api/client'
import { fetchCharacter, useCharacters } from '@/api/queries'

import CharacterAvatar from './CharacterAvatar.vue'

/**
 * Multi-select for characters (used in the filter bar, the edit dialog and the upload dialog).
 * Searches the server while you type (name or alias) and shows each character's profile
 * thumbnail or initials. The value is a list of character ids.
 */
const props = withDefaults(
  defineProps<{
    label?: string
    /** Characters already known by name (e.g. from the image), so their chips show at once */
    known?: CharacterSummary[]
    errorMessages?: string | string[]
    hideDetails?: boolean | 'auto'
  }>(),
  { label: 'Characters', known: () => [], errorMessages: () => [], hideDetails: 'auto' },
)
const selected = defineModel<string[]>({ required: true })

interface CharacterOption {
  id: string
  name: string
  aliases?: string[]
  profileImage?: ImageSummary | null
}

// ---------- search: query the server after 250 ms of quiet ----------
const search = ref('')
const debouncedSearch = ref('')
let searchTimer: ReturnType<typeof setTimeout> | undefined
watch(search, (value) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => (debouncedSearch.value = (value ?? '').trim()), 250)
})
onBeforeUnmount(() => clearTimeout(searchTimer))

const { data, isFetching } = useCharacters(() => ({ search: debouncedSearch.value, size: 20 }))

// ---------- names of the selected characters ----------
/** Every character seen so far, so selected chips keep their name when the search changes */
const byId = reactive(new Map<string, CharacterOption>())
watch(
  () => props.known,
  (list) => {
    for (const c of list) if (!byId.has(c.id)) byId.set(c.id, c)
  },
  { immediate: true },
)
watch(
  () => data.value?.content,
  (list) => {
    for (const c of list ?? []) byId.set(c.id, c)
  },
  { immediate: true },
)

// Selected ids we know nothing about yet (e.g. from a shared gallery link): fetch them once
const queryClient = useQueryClient()
const requested = new Set<string>()
watch(
  selected,
  (ids) => {
    for (const id of ids ?? []) {
      if (byId.has(id) || requested.has(id)) continue
      requested.add(id)
      fetchCharacter(queryClient, id)
        .then((c) => byId.set(c.id, c))
        .catch((e) => {
          if (e instanceof ApiError && e.status === 404) {
            byId.set(id, { id, name: 'Unknown character' })
          } else {
            requested.delete(id) // temporary error: try again next time
          }
        })
    }
  },
  { immediate: true },
)

/** The selected characters first (so their chips can be shown), then the search results */
const items = computed<CharacterOption[]>(() => {
  const ids = selected.value ?? []
  const chosen = ids.map((id) => byId.get(id) ?? { id, name: '…' })
  const results = (data.value?.content ?? []).filter((c) => !ids.includes(c.id))
  return [...chosen, ...results]
})

const option = (item: unknown) => item as CharacterOption

function aliasText(item: unknown) {
  const aliases = option(item).aliases ?? []
  return aliases.length ? `also known as ${aliases.join(', ')}` : undefined
}
</script>

<template>
  <v-autocomplete
    v-model="selected"
    v-model:search="search"
    :items="items"
    item-title="name"
    item-value="id"
    :label="label"
    :loading="isFetching"
    :error-messages="errorMessages"
    :hide-details="hideDetails"
    multiple
    chips
    closable-chips
    no-filter
    auto-select-first
    clear-on-select
    no-data-text="No characters found"
  >
    <template #item="{ props: itemProps, item }">
      <v-list-item v-bind="itemProps" :subtitle="aliasText(item)">
        <template #prepend>
          <CharacterAvatar
            class="me-3"
            :name="option(item).name"
            :image="option(item).profileImage"
            :size="32"
          />
        </template>
      </v-list-item>
    </template>
    <template #chip="{ props: chipProps, item }">
      <v-chip v-bind="chipProps">
        <template #prepend>
          <CharacterAvatar
            class="me-1"
            :name="option(item).name"
            :image="option(item).profileImage"
            :size="20"
          />
        </template>
        {{ option(item).name }}
      </v-chip>
    </template>
  </v-autocomplete>
</template>
