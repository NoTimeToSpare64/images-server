<script setup lang="ts">
import {
  mdiFilterRemoveOutline,
  mdiHeart,
  mdiHeartOutline,
  mdiMagnify,
  mdiTuneVariant,
} from '@mdi/js'
import { useQuery } from '@tanstack/vue-query'
import { storeToRefs } from 'pinia'
import { computed, onBeforeUnmount, ref, watch } from 'vue'

import { fetchTags, queryKeys } from '@/api/queries'
import { PAGE_SIZES, SORT_OPTIONS, useImageFilters } from '@/composables/useImageFilters'
import {
  DEFAULT_HIDDEN_CONTROLS,
  GALLERY_CONTROLS,
  type GalleryControl,
  IMAGE_OPEN_OPTIONS,
  IMAGE_QUALITY_OPTIONS,
  LAYOUT_OPTIONS,
  MASONRY_COLUMN_OPTIONS,
  useDisplayPrefs,
} from '@/stores/displayPrefs'

import CharacterSelect from './CharacterSelect.vue'

/**
 * Gallery bar: search, filters and display options in one place. The gallery shows it
 * above and below the images. Every control can be hidden via "Customize" (saved in the
 * display preferences); a hidden filter that is still active stays visible, so you can
 * always see and clear what is filtering the images.
 */
const props = defineProps<{
  /** Below the images: after a change, scroll back up to the (new) results */
  scrollOnChange?: boolean
  label?: string
}>()

const { filters, update: updateFilters, reset: resetFilters, activeCount } = useImageFilters()
const {
  layout,
  masonryColumns,
  imageQuality,
  imageOpenMode,
  showName,
  showArtist,
  showDate,
  hiddenControls,
} = storeToRefs(useDisplayPrefs())

function scrollUp() {
  if (props.scrollOnChange) window.scrollTo({ top: 0, behavior: 'smooth' })
}
function update(patch: Parameters<typeof updateFilters>[0]) {
  updateFilters(patch)
  scrollUp()
}
function reset() {
  resetFilters()
  scrollUp()
}

// ---------- which controls are shown ----------
const isActive: Partial<Record<GalleryControl, () => boolean>> = {
  search: () => !!filters.value.search,
  characters: () => filters.value.characterIds.length > 0,
  tags: () => filters.value.tags.length > 0,
  takenDate: () => !!(filters.value.takenFrom || filters.value.takenTo),
  favorites: () => filters.value.favorite,
}
const shown = (key: GalleryControl) =>
  !hiddenControls.value.includes(key) || (isActive[key]?.() ?? false)
const filterRowShown = computed(() =>
  (['search', 'characters', 'tags', 'takenDate'] as const).some(shown),
)
const displayRowShown = computed(
  () =>
    shown('sort') ||
    shown('pageSize') ||
    shown('layout') ||
    (shown('columns') && layout.value === 'masonry') ||
    shown('quality'),
)

const visibleKeys = computed({
  get: () => GALLERY_CONTROLS.map((c) => c.key).filter((k) => !hiddenControls.value.includes(k)),
  set: (keys: GalleryControl[]) => {
    hiddenControls.value = GALLERY_CONTROLS.map((c) => c.key).filter((k) => !keys.includes(k))
  },
})
const isDefaultVisibility = computed(
  () =>
    hiddenControls.value.length === DEFAULT_HIDDEN_CONTROLS.length &&
    DEFAULT_HIDDEN_CONTROLS.every((k) => hiddenControls.value.includes(k)),
)
function resetVisibility() {
  hiddenControls.value = [...DEFAULT_HIDDEN_CONTROLS]
}

// ---------- search: only update the URL after 300 ms of quiet ----------
// (no scrolling here: you are still typing in this field)
const search = ref(filters.value.search)
let searchTimer: ReturnType<typeof setTimeout> | undefined
watch(search, (value) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    if ((value ?? '').trim() !== filters.value.search) updateFilters({ search: value ?? '' })
  }, 300)
})
watch(
  () => filters.value.search,
  (value) => {
    if (value !== (search.value ?? '').trim()) search.value = value
  },
)
onBeforeUnmount(() => clearTimeout(searchTimer))

// ---------- tags: suggestions from the server while typing ----------
// Shared query cache, so the bar above and below the images don't both fetch them.
const tagSearch = ref('')
const tagQuery = computed(() => tagSearch.value ?? '')
const { data: tagSuggestions, isFetching: tagsLoading } = useQuery({
  queryKey: computed(() => queryKeys.tags(tagQuery.value)),
  queryFn: async () => (await fetchTags(tagQuery.value)).map((t) => t.name),
  staleTime: 30_000,
})
// Always keep selected tags in the list, even if they don't match the search term
const tagItems = computed(() => [
  ...new Set([...filters.value.tags, ...(tagSuggestions.value ?? [])]),
])

// ---------- date taken (range) ----------
// v-date-input with multiple="range" returns every day in the range; we use the first and last
const takenRange = computed<Date[] | null>(() => {
  const { takenFrom, takenTo } = filters.value
  if (!takenFrom || !takenTo) return null
  return [new Date(`${takenFrom}T00:00`), new Date(`${takenTo}T00:00`)]
})
function onRangeChange(value: unknown) {
  const dates = (Array.isArray(value) ? value : []) as Date[]
  const first = dates[0]
  const last = dates.at(-1)
  if (!first || !last) {
    update({ takenFrom: null, takenTo: null })
  } else {
    update({ takenFrom: toIsoDate(first), takenTo: toIsoDate(last) })
  }
}
function toIsoDate(d: Date) {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

// ---------- display ----------
const sortItems = SORT_OPTIONS.map((o) => ({ title: o.label, value: o.value }))
// the field label already says "Per page", so the items are just the numbers
const sizeItems = PAGE_SIZES.map((n) => ({ title: String(n), value: n }))

// One compact height for every field in the bar (also inside CharacterSelect)
const compact = { density: 'compact' } as const
const fieldDefaults = {
  VTextField: compact,
  VSelect: compact,
  VAutocomplete: compact,
  VDateInput: compact,
  VCheckbox: compact,
}
</script>

<template>
  <v-defaults-provider :defaults="fieldDefaults">
    <section class="controls" :aria-label="label ?? 'Search, filter and display'">
      <div v-if="filterRowShown" class="row filters">
        <v-text-field
          v-if="shown('search')"
          v-model="search"
          label="Search by name"
          :prepend-inner-icon="mdiMagnify"
          clearable
        />

        <CharacterSelect
          v-if="shown('characters')"
          :model-value="filters.characterIds"
          :hide-details="true"
          @update:model-value="update({ characterIds: $event ?? [] })"
        />

        <v-autocomplete
          v-if="shown('tags')"
          v-model:search="tagSearch"
          :model-value="filters.tags"
          :items="tagItems"
          :loading="tagsLoading"
          label="Tags"
          multiple
          chips
          closable-chips
          no-filter
          auto-select-first
          clear-on-select
          no-data-text="No tags found"
          @update:model-value="update({ tags: $event })"
        />

        <v-date-input
          v-if="shown('takenDate')"
          :model-value="takenRange"
          multiple="range"
          label="Date taken"
          prepend-icon=""
          clearable
          @update:model-value="onRangeChange"
          @click:clear="onRangeChange(null)"
        />
      </div>

      <div v-if="displayRowShown" class="row display">
        <v-select
          v-if="shown('sort')"
          :model-value="filters.sort"
          :items="sortItems"
          label="Sort"
          @update:model-value="update({ sort: $event })"
        />

        <v-select v-if="shown('layout')" v-model="layout" :items="LAYOUT_OPTIONS" label="Layout" />

        <div v-if="displayRowShown" class="row">
          <v-select
            v-if="shown('pageSize')"
            class="narrow"
            :model-value="filters.size"
            :items="sizeItems"
            label="Per page"
            @update:model-value="update({ size: $event ?? filters.size })"
          />

          <v-select
            v-if="shown('columns') && layout === 'masonry'"
            class="narrow"
            v-model="masonryColumns"
            :items="MASONRY_COLUMN_OPTIONS"
            label="Columns"
          />
        </div>
      </div>

      <div class="row display">
        <v-select
          v-if="shown('quality')"
          v-model="imageQuality"
          :items="IMAGE_QUALITY_OPTIONS"
          label="Image quality"
        />
        <v-select
          v-if="shown('openMode')"
          v-model="imageOpenMode"
          :items="IMAGE_OPEN_OPTIONS"
          label="Open images in"
        />
      </div>

      <div class="row actions">
        <v-btn
          v-if="shown('favorites')"
          :prepend-icon="filters.favorite ? mdiHeart : mdiHeartOutline"
          :variant="filters.favorite ? 'flat' : 'outlined'"
          :color="filters.favorite ? 'primary' : undefined"
          :aria-pressed="filters.favorite"
          height="40"
          @click="update({ favorite: !filters.favorite })"
        >
          Favorites
        </v-btn>

        <div v-if="shown('captions')" class="captions" role="group" aria-label="Show with images">
          <v-checkbox v-model="showName" label="Name" color="primary" hide-details />
          <v-checkbox v-model="showArtist" label="Artist" color="primary" hide-details />
          <v-checkbox v-model="showDate" label="Date" color="primary" hide-details />
        </div>

        <v-btn
          v-if="shown('clear')"
          class="clear"
          :prepend-icon="mdiFilterRemoveOutline"
          :disabled="activeCount === 0"
          variant="text"
          height="40"
          @click="reset"
        >
          Clear
        </v-btn>

        <v-menu :close-on-content-click="false" location="bottom end">
          <template #activator="{ props: menuProps }">
            <v-btn
              v-bind="menuProps"
              class="customize"
              :icon="mdiTuneVariant"
              variant="text"
              size="40"
              aria-label="Customize: choose which options are shown"
              title="Customize"
            />
          </template>
          <v-card min-width="260">
            <v-card-title class="text-subtitle-1">Show options</v-card-title>
            <v-card-text class="py-0">
              <v-checkbox
                v-for="control in GALLERY_CONTROLS"
                :key="control.key"
                v-model="visibleKeys"
                :value="control.key"
                :label="control.title"
                color="primary"
                hide-details
              />
            </v-card-text>
            <v-card-actions>
              <v-btn :disabled="isDefaultVisibility" variant="text" @click="resetVisibility">
                Reset
              </v-btn>
            </v-card-actions>
          </v-card>
        </v-menu>
      </div>
    </section>
  </v-defaults-provider>
</template>

<style scoped>
.controls {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: 0.75rem 0;
  border-block: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
}

.row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem;
}

/* rows 1 and 2: the fields share the width, but each takes at most a quarter of the row
   (a quarter minus its share of the three gaps, so four fields fit exactly) */
.filters > *,
.display > * {
  flex: 1 1 10rem;
  max-width: calc((100% - 3 * 0.75rem) / 4);
}

/* per page and columns: half of that */
.display > .narrow {
  flex-basis: 5rem;
  max-width: calc((100% - 3 * 0.75rem) / 8);
}

.actions {
  gap: 0.5rem 0.75rem;
}

.captions {
  display: flex;
  flex-wrap: wrap;
}

/* clear and customize: always at the far right, next to each other */
.clear,
.customize {
  margin-inline-start: auto;
}

/* when Clear is shown, it already pushes itself and Customize to the right */
.clear ~ .customize {
  margin-inline-start: 0;
}

@media (max-width: 640px) {
  .filters > *,
  .display > *,
  .display > .narrow {
    flex-basis: 100%;
    max-width: none;
  }
}
</style>
