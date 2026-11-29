<script setup lang="ts">
import { mdiCheckCircle, mdiImageOffOutline, mdiMagnify } from '@mdi/js'
import { computed, onBeforeUnmount, ref, watch } from 'vue'

import type { Image } from '@/api/client'
import { usePickerImages } from '@/api/queries'

import BlurhashImage from './BlurhashImage.vue'

/**
 * Choose an image: search by name, browse pages of thumbnails, click one to select it.
 * Optionally limited to one character's images (with a switch to show all images),
 * and with "Remove image" when there is a current image.
 */
const props = withDefaults(
  defineProps<{
    title?: string
    /** id of the image chosen now; it is highlighted */
    currentId?: string | null
    /** Show "Remove image" (only when there is a current image) */
    removable?: boolean
    /** Only show this character's images (the user can switch to all images) */
    characterId?: string | null
    characterName?: string
    zIndex?: number
  }>(),
  {
    title: 'Choose an image',
    currentId: null,
    removable: false,
    characterId: null,
    characterName: undefined,
    zIndex: undefined,
  },
)
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ select: [image: Image]; remove: [] }>()

const PAGE_SIZE = 24

const search = ref('')
const debouncedSearch = ref('')
const page = ref(0)
const onlyCharacter = ref(true)

let searchTimer: ReturnType<typeof setTimeout> | undefined
watch(search, (value) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    debouncedSearch.value = (value ?? '').trim()
    page.value = 0
  }, 300)
})
onBeforeUnmount(() => clearTimeout(searchTimer))

// Start fresh each time the dialog opens
watch(
  open,
  (isOpen) => {
    if (!isOpen) return
    clearTimeout(searchTimer)
    search.value = ''
    debouncedSearch.value = ''
    page.value = 0
    onlyCharacter.value = true
  },
  { immediate: true },
)
watch(onlyCharacter, () => (page.value = 0))

const filterCharacterId = computed(() =>
  props.characterId && onlyCharacter.value ? props.characterId : null,
)

const { data, isPending, isFetching, isError, error, refetch } = usePickerImages(() => ({
  search: debouncedSearch.value,
  characterId: filterCharacterId.value,
  page: page.value,
  size: PAGE_SIZE,
}))

const images = computed(() => data.value?.content ?? [])
const totalPages = computed(() => data.value?.totalPages ?? 0)

const emptyText = computed(() => {
  if (debouncedSearch.value) return `No images match “${debouncedSearch.value}”.`
  if (filterCharacterId.value) return 'This character is not linked to any images yet.'
  return 'There are no images yet.'
})

function choose(image: Image) {
  emit('select', image)
  open.value = false
}

function remove() {
  emit('remove')
  open.value = false
}
</script>

<template>
  <v-dialog v-model="open" max-width="860" scrollable :z-index="zIndex">
    <v-card :title="title">
      <v-card-text class="body">
        <div class="controls">
          <v-text-field
            v-model="search"
            class="search"
            label="Search by name"
            :prepend-inner-icon="mdiMagnify"
            clearable
            autofocus
          />
          <v-switch
            v-if="characterId"
            v-model="onlyCharacter"
            :label="characterName ? `Only images of ${characterName}` : 'Only this character'"
            color="primary"
            density="compact"
            hide-details
            inset
          />
        </div>

        <v-alert v-if="isError" type="error" variant="tonal" title="Images could not be loaded">
          {{ error?.message }}
          <template #append>
            <v-btn variant="text" @click="refetch()">Try again</v-btn>
          </template>
        </v-alert>

        <div v-else-if="isPending" class="grid" aria-busy="true">
          <v-skeleton-loader v-for="n in 12" :key="n" type="image" class="thumb skeleton" />
        </div>

        <v-empty-state
          v-else-if="images.length === 0"
          :icon="mdiImageOffOutline"
          title="No images"
          :text="emptyText"
        >
          <template v-if="filterCharacterId" #actions>
            <v-btn variant="tonal" @click="onlyCharacter = false">Show all images</v-btn>
          </template>
        </v-empty-state>

        <ul v-else class="grid" :class="{ stale: isFetching }" aria-label="Images">
          <li v-for="image in images" :key="image.id">
            <button
              type="button"
              class="thumb"
              :class="{ current: image.id === currentId }"
              :aria-label="image.name"
              :aria-pressed="image.id === currentId"
              :title="image.name"
              @click="choose(image)"
            >
              <BlurhashImage
                :src="image.thumbnailUrl"
                alt=""
                :blurhash="image.blurhash"
                :color="image.dominantColor"
              />
              <v-icon
                v-if="image.id === currentId"
                class="check"
                :icon="mdiCheckCircle"
                size="24"
                aria-hidden="true"
              />
            </button>
          </li>
        </ul>

        <div v-if="totalPages > 1" class="paging">
          <v-pagination
            :model-value="page + 1"
            :length="totalPages"
            :total-visible="5"
            density="comfortable"
            rounded="lg"
            active-color="primary"
            aria-label="Pagination"
            @update:model-value="page = $event - 1"
          />
        </div>
      </v-card-text>

      <v-card-actions>
        <v-btn v-if="removable && currentId" color="error" variant="text" @click="remove">
          Remove image
        </v-btn>
        <v-spacer />
        <v-btn variant="text" @click="open = false">Cancel</v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<style scoped>
.body {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.controls {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem 1rem;
  align-items: center;
}

.search {
  flex: 1 1 16rem;
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(7.5rem, 1fr));
  gap: 0.5rem;
  margin: 0;
  padding: 0;
  list-style: none;
  transition: opacity 0.2s;
}

.grid.stale {
  opacity: 0.6;
}

.thumb {
  position: relative;
  display: block;
  width: 100%;
  aspect-ratio: 1;
  padding: 0;
  border: 0;
  border-radius: 8px;
  overflow: hidden;
  cursor: pointer;
  background: rgba(var(--v-theme-on-surface), 0.06);
}

.thumb::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
  pointer-events: none;
  transition: box-shadow 0.15s ease;
}

.thumb:hover::after {
  box-shadow: inset 0 0 0 2px rgba(var(--v-theme-primary), 0.6);
}

.thumb:focus-visible {
  outline: 2px solid rgb(var(--v-theme-primary));
  outline-offset: 2px;
}

.thumb.current::after {
  box-shadow: inset 0 0 0 3px rgb(var(--v-theme-primary));
}

.check {
  position: absolute;
  top: 0.35rem;
  right: 0.35rem;
  color: rgb(var(--v-theme-primary));
  background: rgb(var(--v-theme-surface));
  border-radius: 50%;
}

.skeleton :deep(.v-skeleton-loader__image) {
  height: 100%;
}

.paging {
  display: flex;
  justify-content: center;
}
</style>
