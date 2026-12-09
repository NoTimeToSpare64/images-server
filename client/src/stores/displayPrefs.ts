import { defineStore } from 'pinia'
import { ref, watch } from 'vue'

export type GalleryLayout = 'masonry' | 'grid'
export type ThemeName = 'dark' | 'light'

export const LAYOUT_OPTIONS: { title: string; value: GalleryLayout }[] = [
  { title: 'Masonry', value: 'masonry' },
  { title: 'Grid', value: 'grid' },
]

/** Masonry: number of columns; 0 = automatic (based on screen width) */
export const MASONRY_COLUMN_OPTIONS: { title: string; value: number }[] = [
  { title: 'Auto', value: 0 },
  { title: '1', value: 1 },
  { title: '2', value: 2 },
  { title: '3', value: 3 },
  { title: '4', value: 4 },
  { title: '5', value: 5 },
  { title: '6', value: 6 },
  { title: '7', value: 7 },
  { title: '8', value: 8 },
]

/**
 * Which version of an image the gallery tiles load. The thumbnail is at most 400px on its
 * longest side, so a tall, narrow image becomes blurry in a wide column; medium (max 1200px)
 * or the original are sharp, but heavier to load.
 */
export type ImageQuality = 'thumbnail' | 'medium' | 'original'
export const IMAGE_QUALITY_OPTIONS: { title: string; value: ImageQuality }[] = [
  { title: 'Thumbnail (fast)', value: 'thumbnail' },
  { title: 'Medium (sharp)', value: 'medium' },
  { title: 'Original (heavy)', value: 'original' },
]

/**
 * How the gallery opens an image: the full-screen viewer (zoom, slideshow) or a page of its own
 * (/images/:id) with the image, older and newer images, details and comments below each other.
 */
export type ImageOpenMode = 'viewer' | 'page'
export const IMAGE_OPEN_OPTIONS: { title: string; value: ImageOpenMode }[] = [
  { title: 'Viewer (full screen)', value: 'viewer' },
  { title: 'Page', value: 'page' },
]

/** The controls of the gallery bar; each one can be hidden via "Customize". */
export const GALLERY_CONTROLS = [
  { key: 'search', title: 'Search' },
  { key: 'characters', title: 'Characters' },
  { key: 'tags', title: 'Tags' },
  { key: 'takenDate', title: 'Date taken' },
  { key: 'sort', title: 'Sort' },
  { key: 'pageSize', title: 'Images per page' },
  { key: 'layout', title: 'Layout' },
  { key: 'columns', title: 'Columns (masonry)' },
  { key: 'quality', title: 'Image quality' },
  { key: 'openMode', title: 'Open images in' },
  { key: 'favorites', title: 'Favorites' },
  { key: 'captions', title: 'Name, artist and date' },
  { key: 'clear', title: 'Clear' },
] as const
export type GalleryControl = (typeof GALLERY_CONTROLS)[number]['key']
export const DEFAULT_HIDDEN_CONTROLS: GalleryControl[] = ['characters', 'takenDate']

/** Viewer slideshow: seconds per image */
export const SLIDESHOW_INTERVALS = [3, 5, 10] as const
export type SlideshowInterval = (typeof SLIDESHOW_INTERVALS)[number]

interface Prefs {
  layout: GalleryLayout
  masonryColumns: number
  showName: boolean
  showArtist: boolean
  showDate: boolean
  /** Gallery: which version of the images the tiles load */
  imageQuality: ImageQuality
  /** Gallery: open an image in the viewer or on its own page */
  imageOpenMode: ImageOpenMode
  /** Gallery bar: controls that are hidden */
  hiddenControls: GalleryControl[]
  /** Viewer: image fills the screen (stays on while browsing) */
  viewerFill: boolean
  /** Viewer: seconds per image in the slideshow */
  slideshowInterval: SlideshowInterval
  /** Vuetify theme of the whole app (the viewer itself always stays dark) */
  theme: ThemeName
}

const STORAGE_KEY = 'image-server:display'
const DEFAULTS: Prefs = {
  layout: 'masonry',
  masonryColumns: 0,
  showName: true,
  showArtist: true,
  showDate: false,
  imageQuality: 'thumbnail',
  imageOpenMode: 'viewer',
  hiddenControls: DEFAULT_HIDDEN_CONTROLS,
  viewerFill: false,
  slideshowInterval: 5,
  theme: 'dark',
}

/**
 * Display settings (gallery layout, viewer, light/dark theme). These are personal
 * preferences, so they live in localStorage (not in the URL like the filters).
 */
export const useDisplayPrefs = defineStore('displayPrefs', () => {
  const saved = load()
  const layout = ref<GalleryLayout>(saved.layout)
  const masonryColumns = ref(saved.masonryColumns)
  const showName = ref(saved.showName)
  const showArtist = ref(saved.showArtist)
  const showDate = ref(saved.showDate)
  const imageQuality = ref<ImageQuality>(saved.imageQuality)
  const imageOpenMode = ref<ImageOpenMode>(saved.imageOpenMode)
  const hiddenControls = ref<GalleryControl[]>(saved.hiddenControls)
  const viewerFill = ref(saved.viewerFill)
  const slideshowInterval = ref<SlideshowInterval>(saved.slideshowInterval)
  const theme = ref<ThemeName>(saved.theme)

  const all = [
    layout,
    masonryColumns,
    showName,
    showArtist,
    showDate,
    imageQuality,
    imageOpenMode,
    hiddenControls,
    viewerFill,
    slideshowInterval,
    theme,
  ]
  watch(all, () => {
    try {
      const prefs: Prefs = {
        layout: layout.value,
        masonryColumns: masonryColumns.value,
        showName: showName.value,
        showArtist: showArtist.value,
        showDate: showDate.value,
        imageQuality: imageQuality.value,
        imageOpenMode: imageOpenMode.value,
        hiddenControls: hiddenControls.value,
        viewerFill: viewerFill.value,
        slideshowInterval: slideshowInterval.value,
        theme: theme.value,
      }
      localStorage.setItem(STORAGE_KEY, JSON.stringify(prefs))
    } catch {
      // e.g. private mode: preferences then only apply to this session
    }
  })

  return {
    layout,
    masonryColumns,
    showName,
    showArtist,
    showDate,
    imageQuality,
    imageOpenMode,
    hiddenControls,
    viewerFill,
    slideshowInterval,
    theme,
  }
})

function load(): Prefs {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '{}') as Partial<Prefs>
    return {
      layout: raw.layout === 'grid' ? 'grid' : DEFAULTS.layout,
      masonryColumns: MASONRY_COLUMN_OPTIONS.some((o) => o.value === raw.masonryColumns)
        ? (raw.masonryColumns as number)
        : DEFAULTS.masonryColumns,
      showName: typeof raw.showName === 'boolean' ? raw.showName : DEFAULTS.showName,
      showArtist: typeof raw.showArtist === 'boolean' ? raw.showArtist : DEFAULTS.showArtist,
      showDate: typeof raw.showDate === 'boolean' ? raw.showDate : DEFAULTS.showDate,
      imageQuality:
        IMAGE_QUALITY_OPTIONS.find((o) => o.value === raw.imageQuality)?.value ??
        DEFAULTS.imageQuality,
      imageOpenMode: raw.imageOpenMode === 'page' ? 'page' : DEFAULTS.imageOpenMode,
      hiddenControls: Array.isArray(raw.hiddenControls)
        ? GALLERY_CONTROLS.map((c) => c.key).filter((key) => raw.hiddenControls?.includes(key))
        : [...DEFAULTS.hiddenControls],
      viewerFill: typeof raw.viewerFill === 'boolean' ? raw.viewerFill : DEFAULTS.viewerFill,
      slideshowInterval:
        SLIDESHOW_INTERVALS.find((s) => s === raw.slideshowInterval) ?? DEFAULTS.slideshowInterval,
      theme: raw.theme === 'light' ? 'light' : DEFAULTS.theme,
    }
  } catch {
    return { ...DEFAULTS }
  }
}
