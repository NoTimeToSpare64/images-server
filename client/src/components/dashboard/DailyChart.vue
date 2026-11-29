<script setup lang="ts">
import { computed, ref } from 'vue'

/**
 * Bar chart with one bar per day (one series, so no legend: the title names it). Hover or
 * focus a bar for its date and value. The same numbers are available as a table below it.
 */
const props = defineProps<{
  days: { date: string; value: number }[]
  /** What the value is, e.g. "Visitors" */
  label: string
}>()

const max = computed(() => Math.max(1, ...props.days.map((d) => d.value)))
/** A round number at or above the highest value, for the single gridline */
const top = computed(() => {
  const m = max.value
  const step = 10 ** Math.floor(Math.log10(m))
  const nice = [1, 2, 2.5, 5, 10].map((f) => f * step).find((n) => n >= m) ?? m
  return Math.max(nice, m)
})

const hovered = ref<number | null>(null)
const tip = computed(() => (hovered.value === null ? null : props.days[hovered.value]))

const longDate = new Intl.DateTimeFormat('en-GB', {
  weekday: 'short',
  day: 'numeric',
  month: 'short',
  year: 'numeric',
})
const shortDate = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short' })
const asDate = (iso: string) => new Date(`${iso}T00:00`)
const formatLong = (iso: string) => longDate.format(asDate(iso))
const formatShort = (iso: string) => shortDate.format(asDate(iso))
const number = new Intl.NumberFormat('en-GB')

/** Tooltip position: centred above the bar, kept inside the chart */
const tipLeft = computed(() => {
  if (hovered.value === null) return '0%'
  const centre = ((hovered.value + 0.5) / props.days.length) * 100
  return `${Math.min(88, Math.max(12, centre))}%`
})
</script>

<template>
  <figure class="daily-chart">
    <div class="plot" @mouseleave="hovered = null">
      <div class="gridline" aria-hidden="true">
        <span>{{ number.format(top) }}</span>
      </div>
      <div class="bars">
        <button
          v-for="(day, i) in days"
          :key="day.date"
          type="button"
          class="slot"
          :class="{ active: hovered === i }"
          :aria-label="`${formatLong(day.date)}: ${number.format(day.value)} ${label.toLowerCase()}`"
          @mouseenter="hovered = i"
          @focus="hovered = i"
          @blur="hovered = null"
        >
          <span
            class="bar"
            :class="{ zero: day.value === 0 }"
            :style="{ height: `${(day.value / top) * 100}%` }"
          />
        </button>
      </div>
      <div v-if="tip" class="tip" :style="{ left: tipLeft }" role="status">
        <span class="tip-date">{{ formatLong(tip.date) }}</span>
        <strong>{{ number.format(tip.value) }}</strong> {{ label.toLowerCase() }}
      </div>
    </div>
    <div v-if="days.length" class="x-axis" aria-hidden="true">
      <span>{{ formatShort(days[0]!.date) }}</span>
      <span>{{ formatShort(days.at(-1)!.date) }}</span>
    </div>
  </figure>
</template>

<style scoped>
.daily-chart {
  margin: 0;
}

.plot {
  position: relative;
  height: 220px;
  padding-top: 1.25rem; /* room for the gridline label */
}

/* the one recessive gridline, at the top of the scale */
.gridline {
  position: absolute;
  inset: 1.25rem 0 auto 0;
  border-top: 1px dashed rgba(var(--v-border-color), var(--v-border-opacity));
}

.gridline span {
  position: absolute;
  top: -1.2rem;
  left: 0;
  font-size: 0.75rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.bars {
  display: flex;
  align-items: flex-end;
  gap: 2px; /* surface gap between bars */
  height: 100%;
  border-bottom: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
}

/* the whole column is the hit target, not just the bar */
.slot {
  all: unset;
  flex: 1 1 0;
  height: 100%;
  display: flex;
  align-items: flex-end;
  cursor: default;
}

.slot:focus-visible {
  outline: 2px solid rgb(var(--v-theme-primary));
  outline-offset: 1px;
  border-radius: 4px;
}

.bar {
  width: 100%;
  min-height: 2px;
  border-radius: 4px 4px 0 0;
  background: rgb(var(--v-theme-primary));
  opacity: 0.85;
  transition: opacity 0.15s;
}

.bar.zero {
  opacity: 0.25;
}

.slot.active .bar {
  opacity: 1;
}

.tip {
  position: absolute;
  /* inside the plot, at the top: never over the controls above the chart */
  top: 0;
  transform: translateX(-50%);
  padding: 0.35rem 0.6rem;
  border-radius: 6px;
  background: rgb(var(--v-theme-surface-bright, var(--v-theme-surface)));
  color: rgb(var(--v-theme-on-surface));
  border: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
  box-shadow: 0 2px 8px rgb(0 0 0 / 0.2);
  font-size: 0.85rem;
  white-space: nowrap;
  pointer-events: none;
  z-index: 1;
}

.tip-date {
  display: block;
  font-size: 0.75rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.x-axis {
  display: flex;
  justify-content: space-between;
  margin-top: 0.35rem;
  font-size: 0.75rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}
</style>
