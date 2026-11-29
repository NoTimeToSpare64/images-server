import { computed } from 'vue'
import { useRoute, useRouter, type LocationQuery } from 'vue-router'

export const SORT_OPTIONS = [
  { label: 'Newest first', value: 'createdAt,desc' },
  { label: 'Oldest first', value: 'createdAt,asc' },
  { label: 'Name A → Z', value: 'name,asc' },
  { label: 'Name Z → A', value: 'name,desc' },
  { label: 'Date taken (new → old)', value: 'takenAt,desc' },
  { label: 'Date taken (old → new)', value: 'takenAt,asc' },
] as const

export type SortValue = (typeof SORT_OPTIONS)[number]['value']

/** Images per page; the server allows at most 500 (spring.data.web.pageable.max-page-size) */
export const PAGE_SIZES = [20, 40, 60, 80, 100, 150, 200, 500] as const

export interface ImageFilters {
  search: string
  /** Images showing ANY of these characters */
  characterIds: string[]
  tags: string[]
  favorite: boolean
  /** yyyy-MM-dd */
  takenFrom: string | null
  takenTo: string | null
  sort: SortValue
  /** 0-based, like the API */
  page: number
  size: number
}

const DEFAULTS: ImageFilters = {
  search: '',
  characterIds: [],
  tags: [],
  favorite: false,
  takenFrom: null,
  takenTo: null,
  sort: 'createdAt,desc',
  page: 0,
  size: 40,
}

/**
 * The filters live in the URL (?search=...&characters=<id>,<id>&tags=sea,evening&page=2), so the back button,
 * a refresh and a shared link all show exactly the same view.
 */
export function useImageFilters() {
  const route = useRoute()
  const router = useRouter()

  const filters = computed<ImageFilters>(() => parse(route.query))

  /** Updates filters. Any change except pagination jumps back to page 1. */
  function update(patch: Partial<ImageFilters>) {
    const next = { ...filters.value, ...patch }
    if (!('page' in patch)) next.page = 0
    router.replace({ query: serialize(next) })
  }

  function reset() {
    router.replace({ query: {} })
  }

  const activeCount = computed(() => {
    const f = filters.value
    return [
      f.search,
      f.characterIds.length,
      f.tags.length,
      f.favorite,
      f.takenFrom || f.takenTo,
    ].filter(Boolean).length
  })

  return { filters, update, reset, activeCount }
}

function parse(q: LocationQuery): ImageFilters {
  const str = (key: string) => (typeof q[key] === 'string' ? (q[key] as string) : null)
  const int = (key: string, fallback: number) => {
    const n = Number.parseInt(str(key) ?? '', 10)
    return Number.isFinite(n) && n >= 0 ? n : fallback
  }
  const sort = str('sort')
  const size = int('size', DEFAULTS.size)
  return {
    search: str('search') ?? '',
    characterIds: [...new Set((str('characters') ?? '').split(',').filter(Boolean))],
    tags: (str('tags') ?? '').split(',').filter(Boolean),
    favorite: str('favorite') === 'true',
    takenFrom: str('takenFrom'),
    takenTo: str('takenTo'),
    sort: SORT_OPTIONS.some((o) => o.value === sort) ? (sort as SortValue) : DEFAULTS.sort,
    page: Math.max(0, int('page', 1) - 1), // 1-based in the URL, which reads more naturally
    size: (PAGE_SIZES as readonly number[]).includes(size) ? size : DEFAULTS.size,
  }
}

function serialize(f: ImageFilters): Record<string, string> {
  const q: Record<string, string> = {}
  if (f.search.trim()) q.search = f.search.trim()
  if (f.characterIds.length) q.characters = f.characterIds.join(',')
  if (f.tags.length) q.tags = f.tags.join(',')
  if (f.favorite) q.favorite = 'true'
  if (f.takenFrom) q.takenFrom = f.takenFrom
  if (f.takenTo) q.takenTo = f.takenTo
  if (f.sort !== DEFAULTS.sort) q.sort = f.sort
  if (f.page > 0) q.page = String(f.page + 1)
  if (f.size !== DEFAULTS.size) q.size = String(f.size)
  return q
}
