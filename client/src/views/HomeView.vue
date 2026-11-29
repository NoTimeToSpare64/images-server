<script setup lang="ts">
import { mdiArrowRight, mdiImageEditOutline, mdiImageOffOutline } from '@mdi/js'
import { useQuery } from '@tanstack/vue-query'
import { computed, defineAsyncComponent, ref } from 'vue'
import { RouterLink } from 'vue-router'

import { api, type HomeSlot, unwrap } from '@/api/client'
import { queryKeys, useCharacters, useHome, useSetHomeSlot } from '@/api/queries'
import BlurhashImage from '@/components/BlurhashImage.vue'
import { useAuth } from '@/stores/auth'
import { useNotifications } from '@/stores/notifications'

// Admins only: downloaded the first time an image is chosen
const ImagePickerDialog = defineAsyncComponent(() => import('@/components/ImagePickerDialog.vue'))

/**
 * Home page: an intro card with an image overlapping it, and below a large featured
 * image next to two cards that lead to the gallery and the characters.
 * The two images are chosen by an administrator (GET /api/home, one image per slot).
 */

const auth = useAuth()
const notifications = useNotifications()

const { data: home } = useHome()
const intro = computed(() => home.value?.slots.intro ?? null)
const featured = computed(() => home.value?.slots.featured ?? null)

const { data: total } = useQuery({
  queryKey: [...queryKeys.images, 'total'],
  queryFn: async () =>
    unwrap(await api.GET('/api/images', { params: { query: { size: 1 } } })).totalElements,
})

const { data: characterPage } = useCharacters({ size: 4 })
const characterCount = computed(() => characterPage.value?.totalElements ?? 0)
const characterNames = computed(() =>
  (characterPage.value?.content ?? []).map((c) => c.name).join(', '),
)

// ---------- administrators: choose the image of a slot ----------
const setSlot = useSetHomeSlot()
const pickerOpen = ref(false)
const pickerUsed = ref(false)
const pickerSlot = ref<HomeSlot>('intro')
const pickerCurrent = computed(() => home.value?.slots[pickerSlot.value]?.id ?? null)
const pickerTitle = computed(() =>
  pickerSlot.value === 'intro' ? 'Choose the intro image' : 'Choose the featured image',
)

function choose(slot: HomeSlot) {
  if (!auth.admin) return
  pickerSlot.value = slot
  pickerUsed.value = true
  pickerOpen.value = true
}

function saveSlot(imageId: string | null) {
  setSlot.mutate(
    { slot: pickerSlot.value, imageId },
    { onError: (e) => notifications.error(`Saving the home page failed: ${e.message}`) },
  )
}

const isSaving = (slot: HomeSlot) =>
  setSlot.isPending.value && setSlot.variables.value?.slot === slot
</script>

<template>
  <div class="home">
    <!-- ---------- intro + image ---------- -->
    <section class="intro">
      <article class="card intro-card">
        <h1>Welcome</h1>
        <p>
          Zero This is your own image collection. Everything you upload is stored with its details,
          such as artist, characters, tags and the date the photo was taken.
        </p>
        <p>
          <template v-if="total !== undefined">
            There {{ total === 1 ? 'is' : 'are' }} currently
            <strong>{{ total }} {{ total === 1 ? 'image' : 'images' }}</strong>
            <template v-if="characterCount">
              featuring <strong>{{ characterCount }}</strong>
              {{ characterCount === 1 ? 'character' : 'characters' }}</template
            >.
          </template>
          <template v-else>Loading your collection…</template>
        </p>
        <p v-if="auth.admin">
          Use the Upload button at the top to add new images, separately or as a zip file.
        </p>
      </article>

      <figure class="card image-card intro-image">
        <BlurhashImage
          v-if="intro"
          :src="intro.mediumUrl"
          :alt="intro.name"
          :blurhash="intro.blurhash"
          :color="intro.dominantColor"
          loading="eager"
        />
        <div v-else class="empty">
          <v-icon :icon="mdiImageOffOutline" size="40" />
          <v-btn
            v-if="auth.admin"
            :prepend-icon="mdiImageEditOutline"
            :loading="isSaving('intro')"
            variant="tonal"
            size="small"
            @click="choose('intro')"
          >
            Choose image
          </v-btn>
        </div>
        <v-btn
          v-if="auth.admin && intro"
          class="slot-btn"
          :prepend-icon="mdiImageEditOutline"
          :loading="isSaving('intro')"
          size="small"
          variant="flat"
          @click="choose('intro')"
        >
          Choose image
        </v-btn>
      </figure>
    </section>

    <!-- ---------- featured image + links ---------- -->
    <section class="feature">
      <figure class="card image-card featured-image">
        <BlurhashImage
          v-if="featured"
          :src="featured.mediumUrl"
          :alt="featured.name"
          :blurhash="featured.blurhash"
          :color="featured.dominantColor"
        />
        <div v-else class="empty">
          <v-icon :icon="mdiImageOffOutline" size="48" />
          <v-btn
            v-if="auth.admin"
            :prepend-icon="mdiImageEditOutline"
            :loading="isSaving('featured')"
            variant="tonal"
            size="small"
            @click="choose('featured')"
          >
            Choose image
          </v-btn>
        </div>
        <v-btn
          v-if="auth.admin && featured"
          class="slot-btn"
          :prepend-icon="mdiImageEditOutline"
          :loading="isSaving('featured')"
          size="small"
          variant="flat"
          @click="choose('featured')"
        >
          Choose image
        </v-btn>
      </figure>

      <div class="side">
        <article class="card">
          <h2>Gallery</h2>
          <p>
            Browse all images in a masonry or grid layout. Search by name, filter by character, tag
            or date, and sort the way you like.
          </p>
          <p>Open an image to zoom in, view it at 100% or let it fill the screen.</p>
          <RouterLink to="/gallery" class="more">
            Open the gallery <v-icon :icon="mdiArrowRight" size="18" />
          </RouterLink>
        </article>

        <article class="card">
          <h2>Characters</h2>
          <p>
            Images are linked to the characters they show<template v-if="characterNames"
              >, such as {{ characterNames }}</template
            >.
          </p>
          <p>See who is who, with their other names, and open all images of a character.</p>
          <RouterLink to="/characters" class="more">
            View characters <v-icon :icon="mdiArrowRight" size="18" />
          </RouterLink>
        </article>
      </div>
    </section>

    <ImagePickerDialog
      v-if="auth.admin && pickerUsed"
      v-model="pickerOpen"
      :title="pickerTitle"
      :current-id="pickerCurrent"
      removable
      @select="saveSlot($event.id)"
      @remove="saveSlot(null)"
    />
  </div>
</template>

<style scoped>

.home {
  --home-card-bg: #166534;
  --home-card-border: #22c55e;
  --home-card-text: rgb(var(--v-theme-on-background));
  --home-card-text-muted: rgba(var(--v-theme-on-surface), var(--v-high-emphasis-opacity));
  --home-link: rgb(var(--v-theme-primary));
}

.v-theme--light .home {
  --home-card-bg: #dcfce7;
  --home-card-border: #16a34a;
  --home-card-text: #052e16;
  --home-card-text-muted: #14532d;
  --home-link: #166534;
}

.home {
  --radius: 1rem;
  --gap: clamp(1rem, 2.5vw, 1.5rem);
  display: flex;
  flex-direction: column;
  gap: var(--gap);
}

.card {
  margin: 0;
  border-radius: var(--radius);
  border: 2px solid var(--home-card-border);
  background: var(--home-card-bg);
  color: var(--home-card-text);
  padding: clamp(1.25rem, 2.5vw, 1.5rem) clamp(1.25rem, 2.5vw, 1.5rem);
}

h1,
h2 {
  margin: 0 0 1rem;
  font-weight: normal;
  line-height: 1.2;
}

h1 {
  font-size: 1.9rem;
}

h2 {
  font-size: 1.6rem;
}

p {
  margin: 0 0 0.9rem;
  color: var(--home-card-text-muted);
}

p:last-of-type {
  margin-bottom: 0;
}

.image-card {
  position: relative;
  padding: 0;
  overflow: hidden;
}

.image-card figcaption {
  position: absolute;
  inset: auto 0 0;
  padding: 2.5rem 1.25rem 1rem;
  background: linear-gradient(transparent, rgb(0 0 0 / 0.65));
  color: #fff;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.empty {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  align-items: center;
  justify-content: center;
  height: 100%;
  color: rgba(var(--v-theme-on-surface), var(--v-disabled-opacity));
}

.empty .v-btn {
  color: var(--home-link);
}

.slot-btn {
  position: absolute;
  top: 0.75rem;
  right: 0.75rem;
  z-index: 1;
  background: rgb(0 0 0 / 0.55) !important;
  color: #fff !important;
  backdrop-filter: blur(4px);
}

.more {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  margin-top: 1rem;
  color: var(--home-link);
  text-decoration: none;
}

.more:hover,
.more:focus-visible {
  text-decoration: underline;
}

.intro {
  display: grid;
  grid-template-columns: repeat(12, 1fr);
}

.intro-card {
  grid-area: 1 / 1 / 2 / 10;
  padding-right: 38%;
  padding-block: 1.5rem 2rem;
}

.intro-image {
  grid-area: 1 / 7 / 2 / 13;
  z-index: 1;
  aspect-ratio: 16 / 9;
  margin-block: 2.5rem;
  align-self: center;
}

.feature {
  display: grid;
  grid-template-columns: 4fr 3fr;
  gap: var(--gap);
}

.featured-image {
  min-height: 48rem;
  border-radius: var(--radius);
}

.side {
  display: flex;
  flex-direction: column;
  gap: var(--gap);
}

.side .card {
  flex: 1;
  display: flex;
  flex-direction: column;
}

.side .more {
  margin-top: auto;
  padding-top: 1rem;
  align-self: flex-start;
}

@media (max-width: 860px) {
  .intro {
    display: flex;
    flex-direction: column;
    gap: var(--gap);
  }

  .intro-card {
    padding-right: clamp(1.25rem, 2.5vw, 1.5rem);
  }

  .intro-image {
    width: 100%;
    margin: 0;
  }

  .feature {
    grid-template-columns: 1fr;
  }

  .featured-image {
    min-height: 0;
    aspect-ratio: 4 / 3;
  }
}
</style>
