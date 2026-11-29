<script setup lang="ts">
import { computed } from 'vue'

/** A titled card with a ranked list: label, a bar relative to the first row, and the number. */
export interface RankedItem {
  key: string
  label: string
  value: number
  /** Optional second line, e.g. "12 views" */
  detail?: string
  /** Optional thumbnail */
  imageUrl?: string
}

const props = defineProps<{
  title: string
  /** What the numbers are, e.g. "Visitors" (column header) */
  unit: string
  items: RankedItem[]
  emptyText?: string
}>()

const max = computed(() => Math.max(1, ...props.items.map((i) => i.value)))
const number = new Intl.NumberFormat('en-GB')
</script>

<template>
  <v-card class="ranked" variant="outlined">
    <v-card-title class="head">
      <span>{{ title }}</span>
      <span class="unit">{{ unit }}</span>
    </v-card-title>
    <v-card-text>
      <ol v-if="items.length" class="rows">
        <li v-for="item in items" :key="item.key" class="row">
          <img v-if="item.imageUrl" :src="item.imageUrl" alt="" class="thumb" loading="lazy" />
          <div class="main">
            <div class="label" :title="item.label">{{ item.label }}</div>
            <div v-if="item.detail" class="detail">{{ item.detail }}</div>
            <div class="track" aria-hidden="true">
              <span class="fill" :style="{ width: `${(item.value / max) * 100}%` }" />
            </div>
          </div>
          <span class="value">{{ number.format(item.value) }}</span>
        </li>
      </ol>
      <p v-else class="empty">{{ emptyText ?? 'Nothing yet in this period.' }}</p>
    </v-card-text>
  </v-card>
</template>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  font-size: 1rem;
}

.unit {
  font-size: 0.75rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.rows {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 0.65rem;
}

.row {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

.thumb {
  width: 40px;
  height: 40px;
  object-fit: cover;
  border-radius: 4px;
  flex: none;
}

.main {
  flex: 1;
  min-width: 0;
}

.label {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: rgb(var(--v-theme-on-surface));
}

.detail {
  font-size: 0.75rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.track {
  margin-top: 0.25rem;
  height: 6px;
  border-radius: 3px;
  background: rgba(var(--v-theme-on-surface), 0.08);
  overflow: hidden;
}

.fill {
  display: block;
  height: 100%;
  border-radius: 3px;
  background: rgb(var(--v-theme-primary));
}

.value {
  font-variant-numeric: tabular-nums;
  color: rgb(var(--v-theme-on-surface));
}

.empty {
  margin: 0;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}
</style>
