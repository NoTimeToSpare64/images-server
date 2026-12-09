<script setup lang="ts">
import {
  mdiArrowLeft,
  mdiChevronLeft,
  mdiChevronRight,
  mdiDeleteOutline,
  mdiDownload,
  mdiFullscreen,
  mdiHeart,
  mdiHeartOutline,
  mdiOpenInNew,
  mdiPencilOutline,
} from '@mdi/js'
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { type RouteLocationRaw, useRoute, useRouter } from 'vue-router'

import type { Image } from '@/api/client'
import { useImage, useImageNeighbors, useToggleFavorite } from '@/api/queries'
import { trackImageView } from '@/api/visits'
import BlurhashImage from '@/components/BlurhashImage.vue'
import CharacterAvatar from '@/components/CharacterAvatar.vue'
import ImageComments from '@/components/ImageComments.vue'
import { useImageFilters } from '@/composables/useImageFilters'
import { useAuth } from '@/stores/auth'
import { useNotifications } from '@/stores/notifications'

/**
 * An image on a page of its own (/images/:id), the alternative to the full-screen viewer
 * (chosen in the gallery bar under "Open images in"): the image, the options, the older and newer
 * images, the details and the comments below each other. The gallery's filters stay in the query
 * string, so the older/newer images stay within them and "Gallery" goes back to the same view.
 */
const props = defineProps<{ id: string }>()

const route = useRoute()
const router = useRouter()
const auth = useAuth()
const notifications = useNotifications()
const { filters } = useImageFilters()

const { data: image, isPending, isError, error, refetch } = useImage(() => props.id)
const { data: neighbors } = useImageNeighbors(() => props.id, filters)
const favorite = useToggleFavorite()

/** Another image, with the same gallery filters */
const imageLink = (id: string): RouteLocationRaw => ({
  name: 'image',
  params: { id },
  query: route.query,
})
const galleryLink = computed<RouteLocationRaw>(() => ({ name: 'gallery', query: route.query }))

// Shown left to right like the sketch: the two older images, then the two newer ones
const SLOTS = 2
const olderSlots = computed(() => {
  const older = neighbors.value?.older ?? []
  return Array.from({ length: SLOTS }, (_, i) => older[SLOTS - 1 - i] ?? null)
})
const newerSlots = computed(() => {
  const newer = neighbors.value?.newer ?? []
  return Array.from({ length: SLOTS }, (_, i) => newer[i] ?? null)
})
const olderImage = computed(() => neighbors.value?.older[0] ?? null)
const newerImage = computed(() => neighbors.value?.newer[0] ?? null)

// ---------- statistics and title ----------
watch(
  () => image.value?.id,
  (id) => {
    if (id) trackImageView(id, '/images')
  },
  { immediate: true },
)
watch(
  () => image.value?.name,
  (name) => {
    if (name) document.title = `${name} · Image Server`
  },
  { immediate: true },
)
onBeforeUnmount(() => (document.title = 'Image Server'))

// a new image: start at the top
watch(
  () => props.id,
  () => window.scrollTo({ top: 0 }),
)

// ---------- options ----------
const downloadUrl = computed(() => {
  if (!image.value) return ''
  const url = new URL(image.value.url, window.location.href)
  url.searchParams.set('download', 'true')
  return url.href
})

function toggleFavorite() {
  if (!image.value || !auth.admin) return
  favorite.mutate(image.value, {
    onError: (e) => notifications.error(`Updating favorite failed: ${e.message}`),
  })
}

// Full screen: the existing viewer, with only this image (zoom, rotate, fill)
const ImageViewer = defineAsyncComponent(() => import('@/components/ImageViewer.vue'))
const viewerId = ref<string | null>(null)
const viewerUsed = ref(false)
function openViewer() {
  if (!image.value) return
  viewerUsed.value = true
  viewerId.value = image.value.id
}
const viewerImages = computed(() => (image.value ? [image.value] : []))
const isFavoritePending = (i: Image) =>
  favorite.isPending.value && favorite.variables.value?.id === i.id

// administrators: edit and delete (dialogs are downloaded the first time)
const ImageEditDialog = defineAsyncComponent(() => import('@/components/ImageEditDialog.vue'))
const ImageDeleteDialog = defineAsyncComponent(() => import('@/components/ImageDeleteDialog.vue'))
const editOpen = ref(false)
const deleteOpen = ref(false)
const dialogsUsed = ref(false)
function openEdit() {
  dialogsUsed.value = true
  editOpen.value = true
}
function openDelete() {
  dialogsUsed.value = true
  deleteOpen.value = true
}
/** After deleting: on to the newer (or older) image, otherwise back to the gallery */
function onDeleted() {
  const next = newerImage.value ?? olderImage.value
  void router.replace(next ? imageLink(next.id) : galleryLink.value)
}

// ---------- keyboard: ← older, → newer ----------
function onKeydown(event: KeyboardEvent) {
  if (event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return
  if (viewerId.value || editOpen.value || deleteOpen.value) return
  const target = event.target as HTMLElement | null
  if (target?.closest?.('input, textarea, select, [contenteditable="true"], .v-overlay')) return
  const next =
    event.key === 'ArrowLeft'
      ? olderImage.value
      : event.key === 'ArrowRight'
        ? newerImage.value
        : null
  if (!next) return
  event.preventDefault()
  void router.push(imageLink(next.id))
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))

// ---------- details ----------
const longDate = new Intl.DateTimeFormat('en-GB', { dateStyle: 'long', timeStyle: 'short' })
const shortDate = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium' })

const details = computed(() => {
  const i = image.value
  if (!i) return []
  const camera = [i.cameraMake, i.cameraModel].filter(Boolean).join(' ')
  return [
    ['Artist', i.artist],
    ['Taken', i.takenAt ? longDate.format(new Date(i.takenAt)) : null],
    ['Camera', camera || null],
    ['Dimensions', i.width && i.height ? `${i.width} × ${i.height} px` : null],
    ['File', `${formatSize(i.fileSize)} · ${i.contentType.replace('image/', '').toUpperCase()}`],
    ['Uploaded', longDate.format(new Date(i.createdAt))],
  ].filter((row): row is [string, string] => Boolean(row[1]))
})

function formatSize(bytes: number) {
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

/**
 * The medium version (max 1200 px) is sharp enough for most screens; when the image is shown
 * larger than that (a tall image on a wide page, a high-resolution screen), the browser takes
 * the original. sizes mirrors the width of .image-button below.
 */
const mainSrcset = computed(() => {
  const i = image.value
  if (!i?.width || !i.height) return undefined
  const mediumWidth = Math.round(i.width * Math.min(1, 1200 / Math.max(i.width, i.height)))
  if (mediumWidth >= i.width) return undefined
  return `${i.mediumUrl} ${mediumWidth}w, ${i.url} ${i.width}w`
})
const mainSizes = computed(() => {
  const r = aspectRatio.value.toFixed(4)
  return `min(100vw, max(calc((100vh - 10rem) * ${r}), min(40rem, calc(300vh * ${r}))))`
})

/** Portrait images get less width, so they fit on the screen */
const aspectRatio = computed(() =>
  image.value?.width && image.value.height ? image.value.width / image.value.height : 4 / 3,
)
</script>

<template>
  <div class="image-page">
    <v-alert v-if="isError" type="error" variant="tonal" title="This image could not be loaded">
      {{ error?.message }}
      <template #append>
        <v-btn variant="text" @click="refetch()">Try again</v-btn>
        <v-btn variant="text" :to="galleryLink">Gallery</v-btn>
      </template>
    </v-alert>

    <v-skeleton-loader v-else-if="isPending" type="image, article" class="skeleton" />

    <template v-else-if="image">
      <!-- the image -->
      <figure class="figure">
        <button
          type="button"
          class="image-button"
          :style="{ '--ratio': aspectRatio }"
          :aria-label="`View ${image.name} full screen`"
          title="Full screen"
          @click="openViewer"
        >
          <BlurhashImage
            :key="image.id"
            :src="image.mediumUrl"
            :srcset="mainSrcset"
            :sizes="mainSizes"
            :alt="image.name"
            :blurhash="image.blurhash ?? undefined"
            :color="image.dominantColor ?? undefined"
            fit="contain"
            loading="eager"
          />
        </button>
      </figure>

      <!-- options, older/newer images and information: one card, divided by lines -->
      <div class="card navigation">
        <nav class="options" aria-label="Options">
          <v-btn :to="galleryLink" variant="text" :prepend-icon="mdiArrowLeft">Gallery</v-btn>
          <span class="spacer" />
          <v-btn
            variant="text"
            :icon="mdiFullscreen"
            aria-label="Full screen"
            title="Full screen"
            @click="openViewer"
          />
          <v-btn
            v-if="auth.admin"
            variant="text"
            :icon="image.favorite ? mdiHeart : mdiHeartOutline"
            :color="image.favorite ? 'primary' : undefined"
            :loading="isFavoritePending(image)"
            :aria-label="image.favorite ? 'Remove from favorites' : 'Add to favorites'"
            :aria-pressed="image.favorite"
            :title="image.favorite ? 'Remove from favorites' : 'Add to favorites'"
            @click="toggleFavorite"
          />
          <v-btn
            variant="text"
            :icon="mdiDownload"
            :href="downloadUrl"
            download
            aria-label="Download original"
            title="Download original"
          />
          <v-btn
            variant="text"
            :icon="mdiOpenInNew"
            :href="image.url"
            target="_blank"
            rel="noopener"
            aria-label="Open original in a new tab"
            title="Open original"
          />
          <template v-if="auth.admin">
            <v-btn
              variant="text"
              :icon="mdiPencilOutline"
              aria-label="Edit"
              title="Edit"
              @click="openEdit"
            />
            <v-btn
              variant="text"
              :icon="mdiDeleteOutline"
              aria-label="Delete"
              title="Delete"
              @click="openDelete"
            />
          </template>
        </nav>

        <section class="strip" aria-label="Older and newer images">
          <div class="side older">
            <div class="side-head">
              <v-btn
                v-if="olderImage"
                :to="imageLink(olderImage.id)"
                variant="text"
                size="small"
                :prepend-icon="mdiChevronLeft"
                title="Older image (←)"
              >
                Older image
              </v-btn>
              <span v-else class="muted">No older images</span>
            </div>
            <div class="tiles">
              <template v-for="(item, i) in olderSlots" :key="item?.id ?? `older-${i}`">
                <RouterLink
                  v-if="item"
                  :to="imageLink(item.id)"
                  class="tile"
                  :title="item.name"
                  :aria-label="`Older: ${item.name}`"
                >
                  <BlurhashImage
                    :src="item.thumbnailUrl"
                    :alt="item.name"
                    :blurhash="item.blurhash ?? undefined"
                    :color="item.dominantColor ?? undefined"
                  />
                  <span class="tile-date">{{ shortDate.format(new Date(item.createdAt)) }}</span>
                </RouterLink>
                <div v-else class="tile empty" aria-hidden="true" />
              </template>
            </div>
          </div>
          <div class="side newer">
            <div class="side-head">
              <v-btn
                v-if="newerImage"
                :to="imageLink(newerImage.id)"
                variant="text"
                size="small"
                :append-icon="mdiChevronRight"
                title="Newer image (→)"
              >
                Newer image
              </v-btn>
              <span v-else class="muted">No newer images</span>
            </div>
            <div class="tiles">
              <template v-for="(item, i) in newerSlots" :key="item?.id ?? `newer-${i}`">
                <RouterLink
                  v-if="item"
                  :to="imageLink(item.id)"
                  class="tile"
                  :title="item.name"
                  :aria-label="`Newer: ${item.name}`"
                >
                  <BlurhashImage
                    :src="item.thumbnailUrl"
                    :alt="item.name"
                    :blurhash="item.blurhash ?? undefined"
                    :color="item.dominantColor ?? undefined"
                  />
                  <span class="tile-date">{{ shortDate.format(new Date(item.createdAt)) }}</span>
                </RouterLink>
                <div v-else class="tile empty" aria-hidden="true" />
              </template>
            </div>
          </div>
        </section>

        <section class="info" aria-labelledby="image-title">
          <h1 id="image-title">{{ image.name }}</h1>
          <p v-if="image.description" class="description">{{ image.description }}</p>
          <div v-if="image.characters.length" class="chips" aria-label="Characters">
            <v-chip
              v-for="character in image.characters"
              :key="character.id"
              :to="{ name: 'gallery', query: { characters: character.id } }"
              variant="tonal"
              size="small"
              :title="`Show all images of ${character.name}`"
            >
              <template #prepend>
                <CharacterAvatar :name="character.name" :size="18" class="avatar" />
              </template>
              {{ character.name }}
            </v-chip>
          </div>
          <div v-if="image.tags.length" class="chips" aria-label="Tags">
            <v-chip
              v-for="tag in image.tags"
              :key="tag"
              :to="{ name: 'gallery', query: { tags: tag } }"
              variant="outlined"
              size="small"
              :title="`Show all images tagged ${tag}`"
            >
              {{ tag }}
            </v-chip>
          </div>
          <dl>
            <template v-for="[label, value] in details" :key="label">
              <dt>{{ label }}</dt>
              <dd>{{ value }}</dd>
            </template>
          </dl>
        </section>
      </div>

      <!-- comments -->
      <section class="card comments-card">
        <ImageComments :image-id="image.id" />
      </section>

      <ImageViewer
        v-if="viewerUsed"
        v-model="viewerId"
        :images="viewerImages"
        :is-favorite-pending="isFavoritePending"
        @toggle-favorite="toggleFavorite"
      />
      <template v-if="auth.admin && dialogsUsed">
        <ImageEditDialog v-model="editOpen" :image="image" />
        <ImageDeleteDialog v-model="deleteOpen" :image="image" @deleted="onDeleted" />
      </template>
    </template>
  </div>
</template>

<style scoped>
.image-page {
  display: flex;
  flex-direction: column;
  gap: 1.25rem;
  width: 100%;
}

.skeleton {
  background: transparent;
}

/* the same green cards as the home page (colors: --card-* in main.css) */
.card {
  border-radius: 1rem;
  border: 1px solid var(--card-border);
  background: var(--card-bg);
  color: var(--card-text);
  /* the comments' boxes: the page background with a light border (white in the dark theme) */
  --comment-bg: rgb(var(--v-theme-background));
  --comment-text: rgb(var(--v-theme-on-background));
  --comment-border: rgb(var(--v-theme-on-background));
}

/* ---------- image ---------- */
.figure {
  margin: 0;
  display: flex;
  justify-content: center;
}

.image-button {
  all: unset;
  display: block;
  cursor: zoom-in;
  /*
   * Landscape: as large as possible, but entirely on the screen. Portrait: at least 40rem wide
   * (so taller than the screen; scroll to see the rest), but never more than 3 screens tall.
   */
  aspect-ratio: var(--ratio);
  width: min(
    100%,
    max(calc((100dvh - 10rem) * var(--ratio)), min(40rem, calc(300dvh * var(--ratio))))
  );
  border-radius: 1rem;
  overflow: hidden;
}

.image-button:focus-visible {
  outline: 2px solid rgb(var(--v-theme-primary));
  outline-offset: 3px;
}

/* ---------- options ---------- */
.navigation {
  width: min(100%, max(75%, 40rem));
  margin: 0 auto;
  overflow: hidden;
}

.options {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 0.25rem;
  padding: 0.25rem;
}

.spacer {
  flex: 1;
}

/* ---------- older / newer ---------- */
.strip {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 1rem;
  padding: 0.75rem 1rem 1rem;
  border-top: 1px solid var(--card-border);
}

.side-head {
  display: flex;
  min-height: 2rem;
  align-items: center;
  margin-bottom: 0.5rem;
}

/* the labels sit above the middle tiles: the closest older and newer image */
.older .side-head {
  justify-content: flex-end;
}

/* small tiles, grouped around the middle: the older ones right-aligned, the newer ones left */
.tiles {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 9rem));
  gap: 0.75rem;
}

.older .tiles {
  justify-content: end;
}

.tile {
  position: relative;
  display: block;
  aspect-ratio: 4 / 3;
  border-radius: 8px;
  overflow: hidden;
  background: rgba(var(--v-theme-on-surface), 0.06);
}

.tile:not(.empty):hover,
.tile:focus-visible {
  outline: 2px solid var(--card-border);
  outline-offset: 2px;
}

.tile-date {
  position: absolute;
  left: 0.4rem;
  bottom: 0.4rem;
  padding: 0.05rem 0.4rem;
  border-radius: 4px;
  font-size: 0.7rem;
  color: #fff;
  background: rgb(0 0 0 / 0.55);
}

.tile.empty {
  border: 1px dashed var(--card-border);
  background: transparent;
}

.muted {
  color: var(--card-text-muted);
  font-size: 0.875rem;
}

/* ---------- information ---------- */
.info {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: clamp(1.25rem, 2.5vw, 1.5rem);
  border-top: 1px solid var(--card-border);
}

h1 {
  margin: 0;
  font-size: 1.75rem;
  font-weight: 400;
  overflow-wrap: anywhere;
}

.description {
  margin: 0;
  white-space: pre-line;
  line-height: 1.5;
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
}

.avatar {
  margin-inline-end: 0.35rem;
}

dl {
  display: grid;
  grid-template-columns: max-content 1fr;
  gap: 0.35rem 1.25rem;
  margin: 0;
  font-size: 0.9rem;
}

dt {
  color: var(--card-text-muted);
}

dd {
  margin: 0;
  overflow-wrap: anywhere;
}

/* ---------- comments ---------- */
.comments-card {
  padding: clamp(1.25rem, 2.5vw, 1.5rem);
}

/* in the viewer the comments are divided from the details by a line; here the card does that */
.comments-card :deep(.comments) {
  border-top: 0;
  padding-top: 0;
}

/* fields and chips: the page background (black in the dark theme) */
.card :deep(.v-field),
.card :deep(.v-chip) {
  background: rgb(var(--v-theme-background)) !important;
  color: rgb(var(--v-theme-on-background)) !important;
}

/* the send button: black with white text and icon, also while it can't be used yet (dimmed) */
.card :deep(.v-btn.send) {
  background: rgb(var(--v-theme-background)) !important;
  color: #fff !important;
}

.card :deep(.v-btn.send.v-btn--disabled) {
  opacity: 0.55;
}

.card :deep(.v-btn.send.v-btn--disabled .v-btn__overlay) {
  opacity: 0;
}

/* phones: the four images stay in one row, a bit closer together */
@media (max-width: 600px) {
  .strip,
  .tiles {
    gap: 0.4rem;
  }

  .strip {
    padding: 0.5rem;
  }

  .side-head :deep(.v-btn) {
    padding-inline: 0.25rem;
    font-size: 0.75rem;
  }

  .tile-date {
    display: none;
  }
}
</style>
