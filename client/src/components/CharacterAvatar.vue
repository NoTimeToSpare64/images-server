<script setup lang="ts">
import type { ImageSummary } from '@/api/client'
import { initials, nameColor } from '@/utils/characters'

/** Small round avatar of a character: its profile thumbnail, or coloured initials. */
defineProps<{
  name: string
  image?: ImageSummary | null
  size?: number
}>()
</script>

<template>
  <v-avatar :size="size ?? 32" :color="image ? undefined : nameColor(name)" aria-hidden="true">
    <img v-if="image" :src="image.thumbnailUrl" alt="" class="photo" loading="lazy" />
    <span v-else class="initials" :style="{ fontSize: `${Math.round((size ?? 32) * 0.4)}px` }">
      {{ initials(name) }}
    </span>
  </v-avatar>
</template>

<style scoped>
.photo {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.initials {
  color: #fff;
  font-weight: 600;
  letter-spacing: 0.02em;
}
</style>
