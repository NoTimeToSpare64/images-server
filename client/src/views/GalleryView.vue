<script setup lang="ts">
import { mdiFilterRemoveOutline, mdiImageMultipleOutline } from '@mdi/js'
import { storeToRefs } from 'pinia'
import { computed, defineAsyncComponent, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import type { Image } from '@/api/client'
import { useImages, useToggleFavorite } from '@/api/queries'
import GalleryControls from '@/components/GalleryControls.vue'
import ImageTile from '@/components/ImageTile.vue'
import MasonryLayout from '@/components/MasonryLayout.vue'
import { useImageFilters } from '@/composables/useImageFilters'
import { useAuth } from '@/stores/auth'
import { useDisplayPrefs } from '@/stores/displayPrefs'
import { useNotifications } from '@/stores/notifications'

const { filters, update, reset, activeCount } = useImageFilters()
const { data, isPending, isFetching, isError, error, refetch } = useImages(filters)
const favorite = useToggleFavorite()
const notifications = useNotifications()
const auth = useAuth()
const { layout, masonryColumns, showName, showArtist, showDate, imageQuality, imageOpenMode } =
  storeToRefs(useDisplayPrefs())
const route = useRoute()
const router = useRouter()

const images = computed(() => data.value?.content ?? [])
const total = computed(() => data.value?.totalElements ?? 0)
const totalPages = computed(() => data.value?.totalPages ?? 0)

// Id of the image open in the viewer (null = closed)
const selectedId = ref<string | null>(null)

/** Opens an image in the viewer or on its own page (setting "Open images in") */
function open(image: Image) {
  if (imageOpenMode.value === 'page') {
    // the filters go along, so the page's older/newer images and its way back stay within them
    void router.push({ name: 'image', params: { id: image.id }, query: route.query })
  } else {
    selectedId.value = image.id
  }
}

// The viewer is a separate chunk: it is not needed to show the gallery itself. It is mounted
// the first time an image is opened, and fetched in the background once the browser is idle,
// so opening the first image is still instant. (With "Open images in: Page" the image page is
// prefetched instead.)
const loadViewer = () => import('@/components/ImageViewer.vue')
const ImageViewer = defineAsyncComponent(loadViewer)
const viewerUsed = ref(false)
watch(selectedId, (id) => {
  if (id) viewerUsed.value = true
})
onMounted(() => {
  const prefetch = () =>
    void (imageOpenMode.value === 'page' ? import('@/views/ImageView.vue') : loadViewer()).catch(
      () => {},
    )
  if ('requestIdleCallback' in window) window.requestIdleCallback(prefetch, { timeout: 3000 })
  else setTimeout(prefetch, 2000)
})

// Page out of range (e.g. after deleting or via an old link): go to the last page
watch(data, (page) => {
  if (page && page.totalPages > 0 && filters.value.page >= page.totalPages) {
    update({ page: page.totalPages - 1 })
  }
})

function goToPage(page: number) {
  update({ page: page - 1 }) // v-pagination is 1-based, the API 0-based
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function toggleFavorite(image: Image) {
  if (!auth.admin) return
  favorite.mutate(image, {
    onError: (e) => notifications.error(`Updating favorite failed: ${e.message}`),
  })
}

const isFavoritePending = (image: Image) =>
  favorite.isPending.value && favorite.variables.value?.id === image.id

const tileProps = (image: Image) => ({
  image,
  showName: showName.value,
  showArtist: showArtist.value,
  showDate: showDate.value,
  quality: imageQuality.value,
  favoritePending: isFavoritePending(image),
  canFavorite: auth.admin,
})
</script>

<template>
  <div class="gallery">
    <header>
      <h1>Images</h1>
      <p class="count" aria-live="polite">
        <template v-if="!isPending">
          {{ total }} {{ total === 1 ? 'image' : 'images' }}
          <span v-if="activeCount > 0"> · filtered</span>
        </template>
        <v-progress-circular
          v-if="isFetching && !isPending"
          indeterminate
          size="16"
          width="2"
          aria-label="Loading"
        />
      </p>
    </header>

    <GalleryControls label="Search, filter and display" />

    <v-alert v-if="isError" type="error" variant="tonal" title="Images could not be loaded">
      {{ error?.message }}
      <template #append>
        <v-btn variant="text" @click="refetch()">Try again</v-btn>
      </template>
    </v-alert>

    <div v-else-if="isPending" class="grid" aria-busy="true">
      <v-skeleton-loader v-for="n in 12" :key="n" type="image" class="tile-skeleton" />
    </div>

    <v-empty-state
      v-else-if="images.length === 0 && activeCount > 0"
      :icon="mdiImageMultipleOutline"
      title="No images found"
      text="No images match these filters."
    >
      <template #actions>
        <v-btn :prepend-icon="mdiFilterRemoveOutline" variant="tonal" @click="reset">
          Clear filters
        </v-btn>
      </template>
    </v-empty-state>

    <v-empty-state
      v-else-if="images.length === 0"
      :icon="mdiImageMultipleOutline"
      title="No images yet"
      :text="
        auth.admin
          ? 'Use the Upload button at the top to add images.'
          : 'No images have been added yet.'
      "
    />

    <template v-else>
      <div v-if="totalPages > 1" class="paging">
        <v-pagination
          :model-value="filters.page + 1"
          :length="totalPages"
          :total-visible="7"
          density="comfortable"
          rounded="lg"
          active-color="primary"
          aria-label="Pagination (top)"
          @update:model-value="goToPage"
        />
      </div>

      <div :class="{ stale: isFetching }" class="results">
        <MasonryLayout
          v-if="layout === 'masonry'"
          v-slot="{ item }"
          :items="images"
          :columns="masonryColumns"
        >
          <ImageTile
            v-bind="tileProps(item)"
            shape="natural"
            @open="open(item)"
            @toggle-favorite="toggleFavorite(item)"
          />
        </MasonryLayout>

        <div v-else class="grid">
          <ImageTile
            v-for="image in images"
            :key="image.id"
            v-bind="tileProps(image)"
            shape="square"
            @open="open(image)"
            @toggle-favorite="toggleFavorite(image)"
          />
        </div>
      </div>

      <div v-if="totalPages > 1" class="paging">
        <v-pagination
          :model-value="filters.page + 1"
          :length="totalPages"
          :total-visible="7"
          density="comfortable"
          rounded="lg"
          active-color="primary"
          aria-label="Pagination (bottom)"
          @update:model-value="goToPage"
        />
      </div>
    </template>

    <ImageViewer
      v-if="viewerUsed"
      v-model="selectedId"
      :images="images"
      :is-favorite-pending="isFavoritePending"
      @toggle-favorite="toggleFavorite"
    />
  </div>
</template>

<style scoped>
.gallery {
  display: flex;
  flex-direction: column;
  gap: 1rem;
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

.results {
  transition: opacity 0.2s;
}

.results.stale {
  opacity: 0.6;
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(13rem, 1fr));
  gap: 1rem;
}

.tile-skeleton {
  aspect-ratio: 1;
  border-radius: 8px;
}

.tile-skeleton :deep(.v-skeleton-loader__image) {
  height: 100%;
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
}
</style>
