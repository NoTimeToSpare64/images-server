<script setup lang="ts">
import { mdiRefresh } from '@mdi/js'
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'

import type { NamedCount } from '@/api/client'
import { useAnalytics } from '@/api/queries'
import DailyChart from '@/components/dashboard/DailyChart.vue'
import RankedList, { type RankedItem } from '@/components/dashboard/RankedList.vue'
import { useAuth } from '@/stores/auth'

/**
 * Visitor statistics (administrators only, see the route guard): totals, a chart per day and
 * the most visited pages and images, where visitors came from and what they used.
 */
const auth = useAuth()
const router = useRouter()
// Logged out while on this page: leave it
watch(
  () => auth.admin,
  (admin) => {
    if (!admin) void router.replace({ name: 'home' })
  },
)

const PERIODS = [
  { days: 7, title: '7 days' },
  { days: 30, title: '30 days' },
  { days: 90, title: '90 days' },
] as const
const periodDays = ref<number>(30)

function isoDate(d: Date) {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}
const params = computed(() => {
  const to = new Date()
  const from = new Date(to)
  from.setDate(to.getDate() - (periodDays.value - 1))
  return { from: isoDate(from), to: isoDate(to) }
})

const { data, isPending, isFetching, isError, error, refetch } = useAnalytics(params)

// ---------- totals ----------
const number = new Intl.NumberFormat('en-GB')
const plural = (n: number, word: string) => `${number.format(n)} ${word}${n === 1 ? '' : 's'}`
const stats = computed(() => {
  const t = data.value?.totals
  if (!t) return []
  return [
    { key: 'visitors', label: 'Visitors', value: t.visitors, hint: 'unique per day' },
    { key: 'pageViews', label: 'Page views', value: t.pageViews, hint: '' },
    {
      key: 'imageViews',
      label: 'Images viewed',
      value: t.imageViews,
      hint: 'opened in the viewer',
    },
  ] as const
})
const isEmpty = computed(() => {
  const t = data.value?.totals
  return !!t && t.visitors + t.pageViews + t.imageViews === 0
})

// ---------- chart per day ----------
type Metric = 'visitors' | 'pageViews' | 'imageViews'
const METRICS: { value: Metric; title: string }[] = [
  { value: 'visitors', title: 'Visitors' },
  { value: 'pageViews', title: 'Page views' },
  { value: 'imageViews', title: 'Images viewed' },
]
const metric = ref<Metric>('visitors')
const metricTitle = computed(() => METRICS.find((m) => m.value === metric.value)!.title)
const chartDays = computed(() =>
  (data.value?.days ?? []).map((d) => ({ date: d.date, value: d[metric.value] })),
)
const tableDate = new Intl.DateTimeFormat('en-GB', {
  weekday: 'short',
  day: 'numeric',
  month: 'short',
})

// ---------- lists ----------
const PAGE_NAMES: Record<string, string> = {
  '/': 'Home',
  '/gallery': 'Gallery',
  '/characters': 'Characters',
}
const topPages = computed<RankedItem[]>(() =>
  (data.value?.topPages ?? []).map((p) => ({
    key: p.path,
    label: PAGE_NAMES[p.path] ? `${PAGE_NAMES[p.path]} (${p.path})` : p.path,
    value: p.visitors,
    detail: plural(p.views, 'view'),
  })),
)
const topImages = computed<RankedItem[]>(() =>
  (data.value?.topImages ?? []).map((i) => ({
    key: i.imageId,
    label: i.image?.name ?? 'Deleted image',
    value: i.views,
    detail: plural(i.visitors, 'visitor'),
    imageUrl: i.image?.thumbnailUrl,
  })),
)
const toItems = (counts: NamedCount[] | undefined): RankedItem[] =>
  (counts ?? []).map((c) => ({ key: c.name, label: c.name, value: c.visitors }))
</script>

<template>
  <div class="dashboard">
    <header class="head">
      <div>
        <h1>Dashboard</h1>
        <p class="sub">Who visits the site, and what they look at</p>
      </div>
      <div class="period">
        <v-btn-toggle
          v-model="periodDays"
          mandatory
          density="comfortable"
          variant="outlined"
          divided
          aria-label="Period"
        >
          <v-btn v-for="p in PERIODS" :key="p.days" :value="p.days">{{ p.title }}</v-btn>
        </v-btn-toggle>
        <v-btn
          :icon="mdiRefresh"
          :loading="isFetching"
          variant="text"
          aria-label="Refresh"
          title="Refresh"
          @click="refetch()"
        />
      </div>
    </header>

    <v-alert v-if="isError" type="error" variant="tonal" title="Statistics could not be loaded">
      {{ error?.message }}
      <template #append>
        <v-btn variant="text" @click="refetch()">Try again</v-btn>
      </template>
    </v-alert>

    <template v-else-if="isPending">
      <div class="stats">
        <v-skeleton-loader v-for="n in 3" :key="n" type="article" />
      </div>
      <v-skeleton-loader type="image" />
    </template>

    <div v-else-if="data" class="content" :class="{ stale: isFetching }">
      <section class="stats" aria-label="Totals">
        <v-card v-for="s in stats" :key="s.key" variant="outlined" class="stat">
          <v-card-text>
            <div class="stat-label">{{ s.label }}</div>
            <div class="stat-value">{{ number.format(s.value) }}</div>
            <div class="stat-hint">{{ s.hint || '\u00a0' }}</div>
          </v-card-text>
        </v-card>
      </section>

      <v-alert v-if="isEmpty" type="info" variant="tonal">
        No visits recorded in this period yet. Your own visits as an administrator are not counted:
        open the site in a private window to see it work.
      </v-alert>

      <v-card variant="outlined">
        <v-card-title class="chart-head">
          <span>{{ metricTitle }} per day</span>
          <v-btn-toggle
            v-model="metric"
            mandatory
            density="compact"
            variant="text"
            color="primary"
            aria-label="Show in the chart"
          >
            <v-btn v-for="m in METRICS" :key="m.value" :value="m.value" size="small">
              {{ m.title }}
            </v-btn>
          </v-btn-toggle>
        </v-card-title>
        <v-card-text>
          <DailyChart :days="chartDays" :label="metricTitle" />
          <details class="table-view">
            <summary>Show as table</summary>
            <v-table density="compact">
              <thead>
                <tr>
                  <th>Day</th>
                  <th class="num">Visitors</th>
                  <th class="num">Page views</th>
                  <th class="num">Images viewed</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="d in [...data.days].reverse()" :key="d.date">
                  <td>{{ tableDate.format(new Date(`${d.date}T00:00`)) }}</td>
                  <td class="num">{{ number.format(d.visitors) }}</td>
                  <td class="num">{{ number.format(d.pageViews) }}</td>
                  <td class="num">{{ number.format(d.imageViews) }}</td>
                </tr>
              </tbody>
            </v-table>
          </details>
        </v-card-text>
      </v-card>

      <section class="lists" aria-label="Details">
        <RankedList title="Most viewed images" unit="Views" :items="topImages" />
        <RankedList title="Pages" unit="Visitors" :items="topPages" />
        <RankedList
          title="Came from"
          unit="Visitors"
          :items="toItems(data.referrers)"
          empty-text="No other sites linked to visitors yet (direct visits are not listed)."
        />
        <RankedList title="Devices" unit="Visitors" :items="toItems(data.devices)" />
        <RankedList title="Browsers" unit="Visitors" :items="toItems(data.browsers)" />
        <RankedList
          title="Operating systems"
          unit="Visitors"
          :items="toItems(data.operatingSystems)"
        />
      </section>

      <p class="privacy">
        Counted without cookies and without storing IP addresses: a visitor is an anonymous code
        that changes every day, so "visitors" are unique per day. Bots, administrators and visitors
        with Do Not Track or Global Privacy Control are not counted. Visits are kept for 90 days.
      </p>
    </div>
  </div>
</template>

<style scoped>
.dashboard,
.content {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.content {
  transition: opacity 0.2s;
}

.content.stale {
  opacity: 0.6;
}

.head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: flex-end;
  gap: 1rem;
}

h1 {
  margin: 0;
  font-size: 1.75rem;
  font-weight: 400;
}

.sub {
  margin: 0.25rem 0 0;
  color: rgba(var(--v-theme-on-background), var(--v-medium-emphasis-opacity));
}

.period {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

.stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 1rem;
}

.stat-label,
.stat-hint {
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.stat-label {
  font-size: 0.875rem;
}

.stat-value {
  font-size: 2.25rem;
  line-height: 1.2;
  font-variant-numeric: tabular-nums;
  color: rgb(var(--v-theme-on-surface));
}

.stat-hint {
  font-size: 0.75rem;
}

.chart-head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 0.5rem;
  font-size: 1rem;
}

.table-view {
  margin-top: 1rem;
}

.table-view summary {
  cursor: pointer;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
  font-size: 0.875rem;
}

.num {
  text-align: end;
  font-variant-numeric: tabular-nums;
}

.lists {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(18rem, 1fr));
  gap: 1rem;
}

.privacy {
  margin: 0;
  font-size: 0.8rem;
  color: rgba(var(--v-theme-on-background), var(--v-medium-emphasis-opacity));
}

@media (max-width: 640px) {
  .stats {
    grid-template-columns: 1fr;
  }
}
</style>
