<script setup lang="ts">
import {
  mdiAccountGroupOutline,
  mdiDeleteOutline,
  mdiMagnify,
  mdiPencilOutline,
  mdiPlus,
} from '@mdi/js'
import { computed, defineAsyncComponent, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'

import type { Character } from '@/api/client'
import { useCharacters } from '@/api/queries'
import BlurhashImage from '@/components/BlurhashImage.vue'
import { useAuth } from '@/stores/auth'
import { initials, nameColor } from '@/utils/characters'

// Admin dialogs: only downloaded when they are opened for the first time
const CharacterDialog = defineAsyncComponent(() => import('@/components/CharacterDialog.vue'))
const CharacterDeleteDialog = defineAsyncComponent(
  () => import('@/components/CharacterDeleteDialog.vue'),
)

/**
 * All characters as cards. Search (name or alias) and page live in the URL
 * (?search=...&page=2). Clicking a card shows the character's images in the gallery.
 * Administrators can create, edit and delete characters here.
 */
const PAGE_SIZE = 24

const auth = useAuth()
const route = useRoute()
const router = useRouter()

const urlSearch = computed(() => (typeof route.query.search === 'string' ? route.query.search : ''))
const urlPage = computed(() => {
  const n = Number.parseInt(typeof route.query.page === 'string' ? route.query.page : '', 10)
  return Number.isFinite(n) && n >= 1 ? n - 1 : 0 // 1-based in the URL
})

function setQuery(search: string, page: number) {
  const query: Record<string, string> = {}
  if (search.trim()) query.search = search.trim()
  if (page > 0) query.page = String(page + 1)
  void router.replace({ query })
}

// ---------- search: only update the URL after 300 ms of quiet ----------
const search = ref(urlSearch.value)
let searchTimer: ReturnType<typeof setTimeout> | undefined
watch(search, (value) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    if ((value ?? '').trim() !== urlSearch.value) setQuery(value ?? '', 0)
  }, 300)
})
watch(urlSearch, (value) => {
  if (value !== (search.value ?? '').trim()) search.value = value
})
onBeforeUnmount(() => clearTimeout(searchTimer))

const { data, isPending, isFetching, isError, error, refetch } = useCharacters(() => ({
  search: urlSearch.value,
  page: urlPage.value,
  size: PAGE_SIZE,
}))

const characters = computed(() => data.value?.content ?? [])
const total = computed(() => data.value?.totalElements ?? 0)
const totalPages = computed(() => data.value?.totalPages ?? 0)

// Page out of range (e.g. after deleting or via an old link): go to the last page
watch(data, (page) => {
  if (page && page.totalPages > 0 && urlPage.value >= page.totalPages) {
    setQuery(urlSearch.value, page.totalPages - 1)
  }
})

function goToPage(page: number) {
  setQuery(urlSearch.value, page - 1) // v-pagination is 1-based
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

const galleryLink = (character: Character) => ({
  path: '/gallery',
  query: { characters: character.id },
})

const aliasText = (character: Character) => `also known as ${character.aliases.join(', ')}`

// ---------- administrators: create, edit, delete ----------
const editOpen = ref(false)
const deleteOpen = ref(false)
const editUsed = ref(false)
const deleteUsed = ref(false)
/** The character the open dialog is about; null in the edit dialog = new character */
const dialogCharacter = ref<Character | null>(null)

function createCharacter() {
  dialogCharacter.value = null
  editUsed.value = true
  editOpen.value = true
}

function editCharacter(character: Character) {
  dialogCharacter.value = character
  editUsed.value = true
  editOpen.value = true
}

function deleteCharacter(character: Character) {
  dialogCharacter.value = character
  deleteUsed.value = true
  deleteOpen.value = true
}

// Logged out (or session expired) while a dialog was open
watch(
  () => auth.admin,
  (isAdmin) => {
    if (!isAdmin) editOpen.value = deleteOpen.value = false
  },
)
</script>

<template>
  <div class="characters">
    <header class="top">
      <div>
        <h1>Characters</h1>
        <p class="count" aria-live="polite">
          <template v-if="!isPending">
            {{ total }} {{ total === 1 ? 'character' : 'characters' }}
            <span v-if="urlSearch"> · matching “{{ urlSearch }}”</span>
          </template>
          <v-progress-circular
            v-if="isFetching && !isPending"
            indeterminate
            size="16"
            width="2"
            aria-label="Loading"
          />
        </p>
      </div>
      <v-btn
        v-if="auth.admin"
        :prepend-icon="mdiPlus"
        color="primary"
        variant="tonal"
        @click="createCharacter"
      >
        New character
      </v-btn>
    </header>

    <v-text-field
      v-model="search"
      class="search"
      label="Search by name or alias"
      :prepend-inner-icon="mdiMagnify"
      clearable
    />

    <v-alert v-if="isError" type="error" variant="tonal" title="Characters could not be loaded">
      {{ error?.message }}
      <template #append>
        <v-btn variant="text" @click="refetch()">Try again</v-btn>
      </template>
    </v-alert>

    <div v-else-if="isPending" class="grid" aria-busy="true">
      <v-skeleton-loader v-for="n in 8" :key="n" type="image, article" class="skeleton" />
    </div>

    <v-empty-state
      v-else-if="characters.length === 0 && urlSearch"
      :icon="mdiAccountGroupOutline"
      title="No characters found"
      :text="`No character is called “${urlSearch}”, by name or alias.`"
    >
      <template #actions>
        <v-btn variant="tonal" @click="search = ''">Clear search</v-btn>
      </template>
    </v-empty-state>

    <v-empty-state
      v-else-if="characters.length === 0"
      :icon="mdiAccountGroupOutline"
      title="No characters yet"
      :text="
        auth.admin
          ? 'Characters are the people and figures shown in the images.'
          : 'No characters have been added yet.'
      "
    >
      <template v-if="auth.admin" #actions>
        <v-btn :prepend-icon="mdiPlus" color="primary" variant="tonal" @click="createCharacter">
          Create the first character
        </v-btn>
      </template>
    </v-empty-state>

    <template v-else>
      <ul class="grid" :class="{ stale: isFetching }">
        <li v-for="character in characters" :key="character.id">
          <article class="card">
            <div class="picture">
              <BlurhashImage
                v-if="character.profileImage"
                :src="character.profileImage.mediumUrl"
                alt=""
                :blurhash="character.profileImage.blurhash"
                :color="character.profileImage.dominantColor"
              />
              <div
                v-else
                class="initials"
                :style="{ backgroundColor: nameColor(character.name) }"
                aria-hidden="true"
              >
                {{ initials(character.name) }}
              </div>
            </div>

            <div class="body">
              <h2>
                <!-- the link covers the whole card (see .stretched::after) -->
                <RouterLink :to="galleryLink(character)" class="stretched">
                  {{ character.name }}
                </RouterLink>
              </h2>
              <p v-if="character.aliases.length" class="aliases">{{ aliasText(character) }}</p>
              <p v-if="character.description" class="description">
                {{ character.description }}
              </p>
              <div class="footer">
                <span class="images">
                  {{ character.imageCount }} {{ character.imageCount === 1 ? 'image' : 'images' }}
                </span>
                <div v-if="auth.admin" class="actions">
                  <v-btn
                    :icon="mdiPencilOutline"
                    size="small"
                    variant="text"
                    :aria-label="`Edit ${character.name}`"
                    title="Edit"
                    @click="editCharacter(character)"
                  />
                  <v-btn
                    :icon="mdiDeleteOutline"
                    size="small"
                    variant="text"
                    :aria-label="`Delete ${character.name}`"
                    title="Delete"
                    @click="deleteCharacter(character)"
                  />
                </div>
              </div>
            </div>
          </article>
        </li>
      </ul>

      <div v-if="totalPages > 1" class="paging">
        <v-pagination
          :model-value="urlPage + 1"
          :length="totalPages"
          :total-visible="7"
          density="comfortable"
          rounded="lg"
          active-color="primary"
          aria-label="Pagination"
          @update:model-value="goToPage"
        />
      </div>
    </template>

    <template v-if="auth.admin">
      <CharacterDialog v-if="editUsed" v-model="editOpen" :character="dialogCharacter" />
      <CharacterDeleteDialog v-if="deleteUsed" v-model="deleteOpen" :character="dialogCharacter" />
    </template>
  </div>
</template>

<style scoped>
.characters {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.top {
  display: flex;
  flex-wrap: wrap;
  gap: 1rem;
  align-items: flex-start;
  justify-content: space-between;
}

h1 {
  margin: 0;
  font-size: 1.75rem;
  font-weight: 400;
}

.count {
  margin: 0.25rem 0 0;
  color: rgba(var(--v-theme-on-background), var(--v-medium-emphasis-opacity));
  display: flex;
  gap: 0.5rem;
  align-items: center;
  min-height: 1.5em;
}

.search {
  max-width: 32rem;
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(14rem, 1fr));
  gap: 1rem;
  margin: 0;
  padding: 0;
  list-style: none;
  transition: opacity 0.2s;
}

.grid.stale {
  opacity: 0.6;
}

.skeleton {
  border-radius: 12px;
}

.card {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  border-radius: 12px;
  overflow: hidden;
  background: rgb(var(--v-theme-surface));
  border: thin solid rgba(var(--v-border-color), var(--v-border-opacity));
  transition: border-color 0.15s ease;
}

.card:hover {
  border-color: rgb(var(--v-theme-primary));
}

.card:has(.stretched:focus-visible) {
  outline: 2px solid rgb(var(--v-theme-primary));
  outline-offset: 2px;
}

/* portrait crop: suits people and figures */
.picture {
  aspect-ratio: 4 / 5;
}

.initials {
  display: grid;
  place-items: center;
  width: 100%;
  height: 100%;
  color: #fff;
  font-size: 3rem;
  font-weight: 600;
  letter-spacing: 0.03em;
}

.body {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 0.35rem;
  padding: 0.9rem 1rem 0.5rem;
}

h2 {
  margin: 0;
  font-size: 1.15rem;
  font-weight: 500;
  line-height: 1.3;
  overflow-wrap: anywhere;
}

.stretched {
  color: inherit;
  text-decoration: none;
  outline: none;
}

.stretched::after {
  content: '';
  position: absolute;
  inset: 0;
}

.body p {
  margin: 0;
  overflow-wrap: anywhere;
}

.aliases {
  font-size: 0.85rem;
  font-style: italic;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.description {
  font-size: 0.9rem;
  color: rgba(var(--v-theme-on-surface), var(--v-high-emphasis-opacity));
  display: -webkit-box;
  -webkit-line-clamp: 3;
  line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  margin-top: auto;
  min-height: 2.5rem;
}

.images {
  font-size: 0.85rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

/* above the stretched link, so they stay clickable */
.actions {
  position: relative;
  z-index: 1;
  display: flex;
}

.paging {
  display: flex;
  justify-content: center;
}

@media (max-width: 480px) {
  .grid {
    grid-template-columns: repeat(2, 1fr);
    gap: 0.5rem;
  }

  .initials {
    font-size: 2.25rem;
  }
}
</style>
