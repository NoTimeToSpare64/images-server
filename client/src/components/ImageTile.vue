<script setup lang="ts">
import { mdiHeart, mdiHeartOutline } from '@mdi/js'
import { computed } from 'vue'

import type { Image } from '@/api/client'
import type { ImageQuality } from '@/stores/displayPrefs'

import BlurhashImage from './BlurhashImage.vue'

const props = defineProps<{
  image: Image
  /** 'natural' = own aspect ratio (masonry), 'square' = square (grid) */
  shape: 'natural' | 'square'
  showName: boolean
  showArtist: boolean
  showDate: boolean
  /** Which version to load (default: the thumbnail) */
  quality?: ImageQuality
  favoritePending?: boolean
  /** Administrators can toggle the favorite; others only see a small heart on favorites */
  canFavorite?: boolean
}>()
const emit = defineEmits<{ open: []; toggleFavorite: [] }>()

const dateFormat = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
})
const date = computed(() =>
  dateFormat.format(new Date(props.image.takenAt ?? props.image.createdAt)),
)
const src = computed(() => {
  switch (props.quality) {
    case 'medium':
      return props.image.mediumUrl
    case 'original':
      return props.image.url
    default:
      return props.image.thumbnailUrl
  }
})
const hasCaption = computed(() => props.showName || props.showArtist || props.showDate)
</script>

<template>
  <article class="tile" :class="shape">
    <button type="button" class="open" :aria-label="`View ${image.name}`" @click="emit('open')">
      <BlurhashImage
        :src="src"
        :alt="image.name"
        :blurhash="image.blurhash"
        :color="image.dominantColor"
      />
      <div v-if="hasCaption" class="caption">
        <h3 v-if="showName">{{ image.name }}</h3>
        <p v-if="showArtist && image.artist">{{ image.artist }}</p>
        <p v-if="showDate" class="date">{{ date }}</p>
      </div>
    </button>
    <v-btn
      v-if="canFavorite"
      class="favorite"
      :class="{ active: image.favorite }"
      :icon="image.favorite ? mdiHeart : mdiHeartOutline"
      :aria-label="image.favorite ? 'Remove from favorites' : 'Add to favorites'"
      :aria-pressed="image.favorite"
      :loading="favoritePending"
      :color="image.favorite ? 'red-lighten-1' : 'white'"
      variant="text"
      size="small"
      @click="emit('toggleFavorite')"
    />
    <span
      v-else-if="image.favorite"
      class="favorite-mark"
      role="img"
      aria-label="Favorite"
      title="Favorite"
    >
      <v-icon :icon="mdiHeart" size="14" />
    </span>
  </article>
</template>

<style scoped>
.tile {
  position: relative;
  width: 100%;
  height: 100%;
  border-radius: 8px;
  overflow: hidden;
  background: rgb(var(--v-theme-surface));
}

.tile.square {
  aspect-ratio: 1;
}

.open {
  all: unset;
  display: block;
  width: 100%;
  height: 100%;
  cursor: zoom-in;
}

.open:focus-visible {
  outline: 2px solid rgb(var(--v-theme-primary));
  outline-offset: -2px;
  border-radius: 8px;
}

.open :deep(img) {
  transition:
    opacity 0.4s ease,
    transform 0.4s ease;
}

.open:hover :deep(img.loaded) {
  transform: scale(1.02);
}

/* Caption and heart appear on hover/focus; always visible on touchscreens */
.caption {
  position: absolute;
  inset: auto 0 0 0;
  padding: 2.25rem 0.8rem 0.65rem;
  background: linear-gradient(transparent, rgb(0 0 0 / 0.7));
  color: #fff;
  pointer-events: none;
  opacity: 0;
  transform: translateY(4px);
  transition:
    opacity 0.2s ease,
    transform 0.2s ease;
}

.caption h3 {
  margin: 0;
  font-size: 0.95rem;
  font-weight: 400;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.caption p {
  margin: 0.1rem 0 0;
  font-size: 0.8rem;
  opacity: 0.85;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.favorite {
  position: absolute;
  top: 0.4rem;
  right: 0.4rem;
  background: rgb(0 0 0 / 0.35);
  opacity: 0;
  transition: opacity 0.2s ease;
}

.favorite-mark {
  position: absolute;
  top: 0.5rem;
  right: 0.5rem;
  display: grid;
  place-items: center;
  width: 1.5rem;
  height: 1.5rem;
  border-radius: 50%;
  background: rgb(0 0 0 / 0.35);
  color: #ef5350; /* red-lighten-1, like the toggle */
  pointer-events: none;
}

/* Keyboard focus only (:focus-visible), not the focus that remains on the button after a mouse click */
.tile:hover .caption,
.tile:has(:focus-visible) .caption,
.tile:hover .favorite,
.tile:has(:focus-visible) .favorite,
.favorite.active {
  opacity: 1;
  transform: none;
}

@media (hover: none) {
  .caption,
  .favorite {
    opacity: 1;
    transform: none;
  }
}
</style>
