<script setup lang="ts" generic="T extends { id: string; width?: number; height?: number }">
import { computed, onBeforeUnmount, onMounted, ref, useTemplateRef } from 'vue'

/**
 * Masonry layout: each image keeps its own aspect ratio and goes into the
 * column that is currently shortest. Because the server provides width and height,
 * the layout is right immediately (no jumping around while loading).
 * The order in the HTML matches the sort order, so Tab moves logically.
 */
const props = withDefaults(
  defineProps<{
    items: T[]
    /** Fixed number of columns; 0 = automatic, based on minColumnWidth */
    columns?: number
    minColumnWidth?: number
    gap?: number
  }>(),
  { columns: 0, minColumnWidth: 280, gap: 16 },
)

/** Columns never get narrower than this, even with a fixed count (e.g. on a phone) */
const MIN_FIXED_COLUMN_WIDTH = 120

defineSlots<{ default(props: { item: T; index: number }): unknown }>()

const container = useTemplateRef<HTMLElement>('container')
const width = ref(0)
let observer: ResizeObserver | undefined

onMounted(() => {
  observer = new ResizeObserver(([entry]) => {
    if (entry) width.value = entry.contentRect.width
  })
  if (container.value) observer.observe(container.value)
})
onBeforeUnmount(() => observer?.disconnect())

const layout = computed(() => {
  const { gap, minColumnWidth } = props
  const fits = (min: number) => Math.max(1, Math.floor((width.value + gap) / (min + gap)))
  const columns =
    props.columns > 0 ? Math.min(props.columns, fits(MIN_FIXED_COLUMN_WIDTH)) : fits(minColumnWidth)
  const columnWidth = (width.value - gap * (columns - 1)) / columns
  const heights: number[] = Array.from({ length: columns }, () => 0)

  const positions = props.items.map((item) => {
    const ratio = item.width && item.height ? item.height / item.width : 1
    const height = Math.round(columnWidth * ratio)
    const column = heights.indexOf(Math.min(...heights))
    const top = heights[column] ?? 0
    heights[column] = top + height + gap
    return { left: column * (columnWidth + gap), top, width: columnWidth, height }
  })

  return { positions, height: Math.max(0, Math.max(...heights) - gap) }
})
</script>

<template>
  <div ref="container" class="masonry" :style="{ height: `${layout.height}px` }">
    <template v-if="width > 0">
      <div
        v-for="(item, index) in items"
        :key="item.id"
        class="cell"
        :style="{
          width: `${layout.positions[index]?.width}px`,
          height: `${layout.positions[index]?.height}px`,
          transform: `translate(${layout.positions[index]?.left}px, ${layout.positions[index]?.top}px)`,
        }"
      >
        <slot :item="item" :index="index" />
      </div>
    </template>
  </div>
</template>

<style scoped>
.masonry {
  position: relative;
  width: 100%;
}

.cell {
  position: absolute;
  top: 0;
  left: 0;
}
</style>
