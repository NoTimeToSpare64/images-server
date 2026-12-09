<script setup lang="ts">
import { decode } from 'blurhash'
import { onMounted, ref, useTemplateRef, watch } from 'vue'

/**
 * Immediately shows a blurred preview (blurhash) and the average color, and softly
 * fades the real image in over it once it has loaded.
 * The component fills its container; the container determines the dimensions.
 */
const props = defineProps<{
  src: string
  alt: string
  blurhash?: string
  color?: string
  /** 'cover' for tiles (cropped), 'contain' for the full image */
  fit?: 'cover' | 'contain'
  /** 'lazy' for grids, 'eager' for an image that must be visible immediately */
  loading?: 'lazy' | 'eager'
  /** Optional larger versions; the browser picks one for the displayed size */
  srcset?: string
  sizes?: string
}>()

const loaded = ref(false)
const canvas = useTemplateRef<HTMLCanvasElement>('canvas')
const img = useTemplateRef<HTMLImageElement>('img')

const SIZE = 32

function drawBlurhash() {
  const el = canvas.value
  if (!el || !props.blurhash) return
  try {
    const pixels = decode(props.blurhash, SIZE, SIZE)
    const ctx = el.getContext('2d')
    if (!ctx) return
    const imageData = ctx.createImageData(SIZE, SIZE)
    imageData.data.set(pixels)
    ctx.putImageData(imageData, 0, 0)
  } catch {
    // invalid blurhash: show only the background color
  }
}

onMounted(() => {
  drawBlurhash()
  // The image may already come from the cache before the load listener was active
  if (img.value?.complete && img.value.naturalWidth > 0) loaded.value = true
})

watch(
  () => props.src,
  () => (loaded.value = false),
)
watch(() => props.blurhash, drawBlurhash)
</script>

<template>
  <!-- Color only while loading; not afterwards, otherwise the area beside a 'contain' image is colored too -->
  <div class="blurhash-image" :class="{ loaded }" :style="{ backgroundColor: color }">
    <canvas
      v-if="blurhash"
      ref="canvas"
      class="placeholder"
      :class="{ hidden: loaded }"
      :width="SIZE"
      :height="SIZE"
      aria-hidden="true"
    />
    <img
      ref="img"
      :src="src"
      :srcset="srcset"
      :sizes="sizes"
      :alt="alt"
      :loading="loading ?? 'lazy'"
      decoding="async"
      :class="{ loaded }"
      :style="{ objectFit: fit ?? 'cover' }"
      @load="loaded = true"
    />
  </div>
</template>

<style scoped>
.blurhash-image {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  transition: background-color 0.4s ease;
}

.blurhash-image.loaded {
  background-color: transparent !important;
}

.placeholder,
img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}

.placeholder {
  transition: opacity 0.4s ease;
}

.placeholder.hidden {
  opacity: 0;
}

img {
  opacity: 0;
  transition: opacity 0.4s ease;
}

img.loaded {
  opacity: 1;
}

@media (prefers-reduced-motion: reduce) {
  .placeholder,
  img {
    transition: none;
  }
}
</style>
