<script setup lang="ts">
import {
  mdiChevronLeft,
  mdiChevronRight,
  mdiClose,
  mdiArrowExpandAll,
  mdiDeleteOutline,
  mdiDownload,
  mdiEyeOffOutline,
  mdiFitToScreenOutline,
  mdiHeart,
  mdiHeartOutline,
  mdiInformationOutline,
  mdiMagnifyMinusOutline,
  mdiMagnifyPlusOutline,
  mdiOpenInNew,
  mdiPause,
  mdiPencilOutline,
  mdiPlay,
  mdiRotateRight,
} from '@mdi/js'
import { storeToRefs } from 'pinia'
import {
  computed,
  defineAsyncComponent,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  useTemplateRef,
  watch,
} from 'vue'
import { useRouter } from 'vue-router'

import type { CharacterSummary, Image } from '@/api/client'
import { trackImageView } from '@/api/visits'
import { type Point, useZoomPan } from '@/composables/useZoomPan'
import { useAuth } from '@/stores/auth'
import { SLIDESHOW_INTERVALS, useDisplayPrefs } from '@/stores/displayPrefs'

import CharacterAvatar from './CharacterAvatar.vue'
import ImageComments from './ImageComments.vue'

// Admin dialogs: only downloaded when they are opened for the first time
const ImageDeleteDialog = defineAsyncComponent(() => import('./ImageDeleteDialog.vue'))
const ImageEditDialog = defineAsyncComponent(() => import('./ImageEditDialog.vue'))

/**
 * Full-screen viewer:
 * - zoom with the scroll wheel / pinch / buttons, drag to pan
 * - F = fit, V = fill the screen (stays on while browsing), 0 = 100%, R = rotate,
 *   H = hide interface, I = details, D = download the original
 * - ← → (or swipe) to browse, Esc to close
 * - P = slideshow (3/5/10 s per image; pauses when you browse, zoom, pan or open a dialog)
 * - administrators only: favorite, E = edit, delete
 * Shows the medium-sized version first and loads the original once you zoom in further.
 */
const props = defineProps<{
  images: Image[]
  isFavoritePending: (image: Image) => boolean
}>()
const emit = defineEmits<{ toggleFavorite: [image: Image] }>()

/** id of the image shown; null = viewer closed */
const selectedId = defineModel<string | null>({ required: true })

const root = useTemplateRef<HTMLElement>('root')
const stage = useTemplateRef<HTMLElement>('stage')

const index = computed(() => props.images.findIndex((i) => i.id === selectedId.value))
const current = computed(() => props.images[index.value] ?? null)
const isOpen = computed(() => current.value !== null)

const uiHidden = ref(false)
const showInfo = ref(false)

// ---------- administrators: edit and delete ----------
const auth = useAuth()
/** Above the viewer (z-index 3000) */
const DIALOG_Z_INDEX = 3100
const editOpen = ref(false)
const deleteOpen = ref(false)
/** The image the open dialog is about (stays the same while the viewer moves on) */
const dialogImage = ref<Image | null>(null)
const dialogOpen = computed(() => editOpen.value || deleteOpen.value)
/** Once opened, a dialog stays mounted (so it can animate closed) */
const editUsed = ref(false)
const deleteUsed = ref(false)

function edit() {
  if (!auth.admin || !current.value) return
  dialogImage.value = current.value
  editUsed.value = true
  editOpen.value = true
}

function confirmDelete() {
  if (!auth.admin || !current.value) return
  dialogImage.value = current.value
  deleteUsed.value = true
  deleteOpen.value = true
}

/** After deleting: show the next image (the previous one if it was the last), or close. */
function onDeleted(image: Image) {
  const i = props.images.findIndex((item) => item.id === image.id)
  if (selectedId.value !== image.id || i < 0) return
  const neighbour = props.images[i + 1] ?? props.images[i - 1]
  selectedId.value = neighbour ? neighbour.id : null
}

// Back to the viewer after a dialog, so the keyboard shortcuts work again
watch(dialogOpen, (open) => {
  if (!open && isOpen.value) setTimeout(() => root.value?.focus(), 0)
})

// Logged out (or session expired) while a dialog was open
watch(
  () => auth.admin,
  (isAdmin) => {
    if (!isAdmin) editOpen.value = deleteOpen.value = false
  },
)

// ---------- dimensions and zoom ----------
const loadedSize = ref<{ width: number; height: number } | null>(null)
const natural = computed(() => {
  const i = current.value
  if (i?.width && i.height) return { width: i.width, height: i.height }
  return loadedSize.value ?? { width: 1600, height: 1200 }
})
// Same margin with or without the buttons: they float over the image, so hiding them (H)
// doesn't resize it.
const padding = ref(16)
const zp = useZoomPan(stage, natural, padding)

const percent = computed(() => `${Math.round(zp.scale.value * 100)}%`)

// ---------- fill the screen: stays on while browsing (and is remembered) ----------
const { viewerFill } = storeToRefs(useDisplayPrefs())
const baseMode = computed(() => (viewerFill.value ? 'fill' : 'fit'))

function toggleFill() {
  if (zp.isFill.value) {
    viewerFill.value = false
    zp.fit()
  } else {
    viewerFill.value = true
    zp.fill()
  }
}

// Zooming out of fill mode (100%, +/−, scrolling, pinching, double-click) also turns the fill
// preference off; dragging and rotating keep the image filling and leave it on.
watch(zp.isFill, (filling) => {
  if (!filling && isOpen.value) viewerFill.value = false
})

function fitToScreen() {
  viewerFill.value = false
  zp.fit()
}

// Zooming, panning and rotating by the user pause the slideshow (fit and fill do not:
// they are view modes that stay on while browsing, so they also apply to the slides).
function zoomBy(factor: number, at?: Point) {
  pauseSlideshow()
  zp.zoomBy(factor, at)
}

function actualSize(at?: Point) {
  pauseSlideshow()
  zp.actualSize(at)
}

function rotate() {
  pauseSlideshow()
  zp.rotate()
}

// ---------- only load the original when needed ----------
const MEDIUM_SIZE = 1200
const originals = ref(new Set<string>())
const src = computed(() => {
  const i = current.value
  if (!i) return ''
  return originals.value.has(i.id) ? i.url : i.mediumUrl
})
const needsOriginal = computed(() => {
  const longest = Math.max(natural.value.width, natural.value.height)
  if (longest <= MEDIUM_SIZE) return false // the medium-sized version already is the original then
  return longest * zp.scale.value * window.devicePixelRatio > MEDIUM_SIZE * 1.1
})
const loadingOriginal = ref(false)
watch(
  [current, needsOriginal],
  ([image, needed]) => {
    if (!image || !needed || originals.value.has(image.id)) return
    loadingOriginal.value = true
    const img = new window.Image()
    img.onload = () => {
      originals.value = new Set(originals.value).add(image.id)
      if (current.value?.id === image.id) loadingOriginal.value = false
    }
    img.onerror = () => (loadingOriginal.value = false)
    img.src = image.url
  },
  { immediate: true },
)

// ---------- browsing ----------
/** The image `delta` places away; wraps around at both ends of the list */
function neighbour(delta: number): Image | undefined {
  const n = props.images.length
  if (n < 2 || index.value < 0) return undefined
  return props.images[(index.value + delta + n) % n]
}

/** Browsing by the user (buttons, keys, swipe): also pauses the slideshow */
function go(delta: number) {
  pauseSlideshow()
  const next = neighbour(delta)
  if (next) selectedId.value = next.id
}

/** Downloads (and decodes) the medium-sized version in advance, so browsing is instant */
const preloaded = new Map<string, Promise<void>>()
function preload(image: Image): Promise<void> {
  let ready = preloaded.get(image.id)
  if (!ready) {
    const img = new window.Image()
    img.src = image.mediumUrl
    ready = img.decode().catch(() => undefined) // a broken image must not stop the slideshow
    preloaded.set(image.id, ready)
  }
  return ready
}

watch(
  () => current.value?.id,
  async (id, oldId) => {
    loadedSize.value = null
    loadingOriginal.value = false
    if (!id) return
    await nextTick()
    zp.reset(baseMode.value)
    if (!oldId) onOpen()
    // preload neighbours so browsing (and the next slide) is instant
    for (const delta of [1, -1]) {
      const image = neighbour(delta)
      if (image) void preload(image)
    }
  },
  { immediate: true },
)

// Image disappeared from the list (other page/filter): close
watch(
  () => props.images,
  () => {
    if (selectedId.value && index.value < 0) selectedId.value = null
  },
)

function close() {
  selectedId.value = null
}

const router = useRouter()

// Visitor statistics: every image shown counts as a view (also when browsing or in the slideshow)
watch(
  () => current.value?.id,
  (id) => {
    if (id) trackImageView(id, router.currentRoute.value.path)
  },
  { immediate: true },
)

/** Character chip in the details: close the viewer and show all images of that character */
function showCharacter(character: CharacterSummary) {
  close()
  void router.push({ path: '/gallery', query: { characters: character.id } })
}

// ---------- download ----------
/** Original file as an attachment (Content-Disposition), with its original file name */
const downloadUrl = computed(() => {
  const i = current.value
  if (!i) return ''
  const url = new URL(i.url, window.location.href) // keeps an existing ?v=… and adds &download=true
  url.searchParams.set('download', 'true')
  return url.href
})

/** For the D key: a temporary <a download>, so the browser saves the file instead of opening it */
function download() {
  if (!downloadUrl.value) return
  const link = document.createElement('a')
  link.href = downloadUrl.value
  link.download = ''
  link.rel = 'noopener'
  document.body.append(link)
  link.click()
  link.remove()
}

// ---------- slideshow ----------
const { slideshowInterval } = storeToRefs(useDisplayPrefs())
const playing = ref(false)
const canPlay = computed(() => props.images.length > 1)
/** Changes on every (re)start, so the progress bar restarts too */
const slideRun = ref(0)
let slideTimer: ReturnType<typeof setTimeout> | undefined

function startSlideshow() {
  if (!canPlay.value || dialogOpen.value) return
  playing.value = true
}

function pauseSlideshow() {
  playing.value = false
}

function toggleSlideshow() {
  if (playing.value) pauseSlideshow()
  else startSlideshow()
}

function setSlideshowInterval(seconds: (typeof SLIDESHOW_INTERVALS)[number]) {
  slideshowInterval.value = seconds
}

/** (Re)starts the timer for the current slide; called whenever the image, state or interval changes */
function scheduleNextSlide() {
  clearTimeout(slideTimer)
  slideTimer = undefined
  if (!playing.value || !current.value) return
  slideRun.value++
  const shownId = current.value.id
  slideTimer = setTimeout(async () => {
    const next = neighbour(1) // wraps from the last image to the first
    // Wait until the next image is ready, so the slide does not flash
    if (next) await preload(next)
    if (playing.value && current.value?.id === shownId && next) selectedId.value = next.id
  }, slideshowInterval.value * 1000)
}

watch([playing, () => current.value?.id, slideshowInterval], scheduleNextSlide)

// Pause when a dialog opens, or when the tab is hidden; stop when the viewer closes
watch(dialogOpen, (open) => open && pauseSlideshow())
watch(canPlay, (can) => !can && pauseSlideshow())
function onVisibilityChange() {
  if (document.hidden) pauseSlideshow()
}
onMounted(() => document.addEventListener('visibilitychange', onVisibilityChange))
onBeforeUnmount(() => {
  document.removeEventListener('visibilitychange', onVisibilityChange)
  clearTimeout(slideTimer)
})

// ---------- open/close: block scrolling, manage focus ----------
let previousFocus: HTMLElement | null = null
function onOpen() {
  previousFocus = document.activeElement as HTMLElement | null
  document.documentElement.style.overflow = 'hidden'
  nextTick(() => root.value?.focus())
}
watch(isOpen, (open) => {
  if (!open) {
    document.documentElement.style.overflow = ''
    uiHidden.value = false
    pauseSlideshow()
    preloaded.clear()
    previousFocus?.focus?.()
  }
})
onBeforeUnmount(() => (document.documentElement.style.overflow = ''))

// ---------- mouse and touch ----------
function relativeToCenter(clientX: number, clientY: number): Point {
  const rect = stage.value?.getBoundingClientRect()
  if (!rect) return { x: 0, y: 0 }
  return { x: clientX - rect.left - rect.width / 2, y: clientY - rect.top - rect.height / 2 }
}

function onWheel(event: WheelEvent) {
  const delta = event.deltaMode === 1 ? event.deltaY * 16 : event.deltaY
  zoomBy(Math.exp(-delta * 0.0015), relativeToCenter(event.clientX, event.clientY))
}

const pointers = new Map<number, { x: number; y: number }>()
let gesture: {
  startX: number
  startY: number
  startPanX: number
  moved: boolean
  pinchDistance: number
} | null = null
const dragging = ref(false)

function onPointerDown(event: PointerEvent) {
  if (event.button !== 0) return
  stage.value?.setPointerCapture(event.pointerId)
  pointers.set(event.pointerId, { x: event.clientX, y: event.clientY })
  if (pointers.size === 1) {
    gesture = {
      startX: event.clientX,
      startY: event.clientY,
      startPanX: zp.x.value,
      moved: false,
      pinchDistance: 0,
    }
  } else if (pointers.size === 2 && gesture) {
    gesture.pinchDistance = pinchDistance()
    gesture.moved = true
  }
}

function onPointerMove(event: PointerEvent) {
  const previous = pointers.get(event.pointerId)
  if (!previous || !gesture) return
  pointers.set(event.pointerId, { x: event.clientX, y: event.clientY })

  if (pointers.size === 2) {
    // pinch: zoom around the midpoint between the two fingers
    const distance = pinchDistance()
    if (gesture.pinchDistance > 0) {
      const [a, b] = [...pointers.values()]
      if (a && b)
        zoomBy(distance / gesture.pinchDistance, relativeToCenter((a.x + b.x) / 2, (a.y + b.y) / 2))
    }
    gesture.pinchDistance = distance
    return
  }

  if (Math.hypot(event.clientX - gesture.startX, event.clientY - gesture.startY) > 4)
    gesture.moved = true
  if (zp.canPan.value) {
    dragging.value = true
    pauseSlideshow()
    zp.panBy(event.clientX - previous.x, event.clientY - previous.y)
  }
}

function onPointerUp(event: PointerEvent) {
  pointers.delete(event.pointerId)
  if (pointers.size > 0 || !gesture) return
  const dx = event.clientX - gesture.startX
  const dy = event.clientY - gesture.startY
  // Horizontal swipe = browse, unless the image was panned horizontally in the process
  // (when filling/zoomed in you first drag to the edge, the next swipe then browses)
  const panned = Math.abs(zp.x.value - gesture.startPanX) > 1
  if (!panned && Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy) * 1.5) {
    go(dx < 0 ? 1 : -1)
  } else if (!gesture.moved && uiHidden.value) {
    uiHidden.value = false // tapping brings the hidden interface back
  }
  gesture = null
  dragging.value = false
}

function pinchDistance() {
  const [a, b] = [...pointers.values()]
  return a && b ? Math.hypot(a.x - b.x, a.y - b.y) : 0
}

function onDoubleClick(event: MouseEvent) {
  const at = relativeToCenter(event.clientX, event.clientY)
  pauseSlideshow()
  if (zp.isFit.value || zp.isFill.value) zp.actualSize(at)
  else zp.reset(baseMode.value)
}

// ---------- keyboard ----------
function onKeydown(event: KeyboardEvent) {
  if (!isOpen.value || event.metaKey || event.ctrlKey || event.altKey) return
  // Keys typed in a dialog (edit form, confirmation) are not shortcuts for the viewer
  if (dialogOpen.value || (event.target as Element | null)?.closest?.('.v-overlay')) return
  // Nor is typing a comment (Escape only leaves the field)
  const target = event.target as HTMLElement | null
  if (target?.closest?.('input, textarea, [contenteditable="true"]')) {
    if (event.key === 'Escape') target.blur()
    return
  }
  const handled = true
  switch (event.key) {
    case 'Escape':
      if (showInfo.value) showInfo.value = false
      else close()
      break
    case 'ArrowLeft':
      go(-1)
      break
    case 'ArrowRight':
      go(1)
      break
    case '+':
    case '=':
      zoomBy(1.25)
      break
    case '-':
    case '_':
      zoomBy(0.8)
      break
    case '0':
      actualSize()
      break
    case 'f':
    case 'F':
      fitToScreen()
      break
    case 'v':
    case 'V':
      toggleFill()
      break
    case 'r':
    case 'R':
      rotate()
      break
    case 'h':
    case 'H':
      uiHidden.value = !uiHidden.value
      break
    case 'i':
    case 'I':
      showInfo.value = !showInfo.value
      break
    case 'e':
    case 'E':
      if (!auth.admin) return
      edit()
      break
    case 'd':
    case 'D':
      download()
      break
    case 'p':
    case 'P':
      if (!canPlay.value) return
      toggleSlideshow()
      break
    default:
      return
  }
  if (handled) event.preventDefault()
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))

// ---------- texts ----------
const shortDate = new Intl.DateTimeFormat('en-GB', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
})
const longDate = new Intl.DateTimeFormat('en-GB', { dateStyle: 'long', timeStyle: 'short' })

const subtitleDate = computed(() =>
  current.value ? shortDate.format(new Date(current.value.takenAt ?? current.value.createdAt)) : '',
)

const details = computed(() => {
  const i = current.value
  if (!i) return []
  const camera = [i.cameraMake, i.cameraModel].filter(Boolean).join(' ')
  return [
    ['Taken', i.takenAt ? longDate.format(new Date(i.takenAt)) : null],
    ['Camera', camera || null],
    ['Dimensions', i.width && i.height ? `${i.width} × ${i.height} px` : null],
    ['File', `${formatSize(i.fileSize)} · ${i.contentType.replace('image/', '').toUpperCase()}`],
    ['Uploaded', longDate.format(new Date(i.createdAt))],
  ].filter((row): row is [string, string] => Boolean(row[1]))
})

function formatSize(bytes: number) {
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

const imageStyle = computed(() => ({
  width: `${natural.value.width}px`,
  height: `${natural.value.height}px`,
  backgroundColor: current.value?.dominantColor,
  transform: `translate(-50%, -50%) translate(${zp.x.value}px, ${zp.y.value}px) rotate(${zp.rotation.value}deg) scale(${zp.scale.value})`,
  cursor: zp.canPan.value ? (dragging.value ? 'grabbing' : 'grab') : 'default',
}))
</script>

<template>
  <Teleport to="body">
    <div
      v-if="current"
      ref="root"
      class="viewer"
      :class="{ 'ui-hidden': uiHidden }"
      role="dialog"
      aria-modal="true"
      :aria-label="current.name"
      tabindex="-1"
    >
      <div
        ref="stage"
        class="stage"
        @wheel.prevent="onWheel"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
        @pointerup="onPointerUp"
        @pointercancel="onPointerUp"
        @dblclick="onDoubleClick"
      >
        <img
          :key="current.id"
          class="image"
          :src="src"
          :alt="current.name"
          :style="imageStyle"
          draggable="false"
          @load="
            (e) =>
              (loadedSize = {
                width: (e.target as HTMLImageElement).naturalWidth,
                height: (e.target as HTMLImageElement).naturalHeight,
              })
          "
        />
      </div>

      <!-- slideshow: progress of the current slide (restarts per slide) -->
      <div
        v-if="playing"
        :key="slideRun"
        class="slide-progress"
        :style="{ animationDuration: `${slideshowInterval}s` }"
        aria-hidden="true"
      />

      <!-- top left: title, artist, date -->
      <header class="meta chrome">
        <h2>{{ current.name }}</h2>
        <p>By {{ current.artist || 'unknown artist' }}</p>
        <p>{{ subtitleDate }}</p>
      </header>

      <!-- top right -->
      <div class="top-actions chrome">
        <template v-if="auth.admin">
          <button type="button" class="round" aria-label="Edit (E)" title="Edit (E)" @click="edit">
            <v-icon :icon="mdiPencilOutline" size="18" />
          </button>
          <button
            type="button"
            class="round"
            aria-label="Delete"
            title="Delete"
            @click="confirmDelete"
          >
            <v-icon :icon="mdiDeleteOutline" size="18" />
          </button>
          <button
            type="button"
            class="round"
            :class="{ favorite: current.favorite }"
            :aria-label="current.favorite ? 'Remove from favorites' : 'Add to favorites'"
            :aria-pressed="current.favorite"
            :disabled="isFavoritePending(current)"
            @click="emit('toggleFavorite', current)"
          >
            <v-icon :icon="current.favorite ? mdiHeart : mdiHeartOutline" size="18" />
          </button>
        </template>
        <!-- guests: only a static marker for favorites -->
        <span
          v-else-if="current.favorite"
          class="favorite-mark"
          role="img"
          aria-label="Favorite"
          title="Favorite"
        >
          <v-icon :icon="mdiHeart" size="16" />
        </span>
        <a
          class="round"
          :href="downloadUrl"
          download
          aria-label="Download original (D)"
          title="Download original (D)"
        >
          <v-icon :icon="mdiDownload" size="18" />
        </a>
        <button
          type="button"
          class="round"
          :class="{ active: showInfo }"
          aria-label="Details and comments (I)"
          title="Details and comments (I)"
          :aria-pressed="showInfo"
          @click="showInfo = !showInfo"
        >
          <v-icon :icon="mdiInformationOutline" size="18" />
        </button>
        <button type="button" class="round" aria-label="Close (Esc)" @click="close">
          <v-icon :icon="mdiClose" size="18" />
        </button>
      </div>

      <!-- browsing -->
      <template v-if="images.length > 1">
        <button
          type="button"
          class="round nav prev chrome"
          aria-label="Previous (←)"
          @click="go(-1)"
        >
          <v-icon :icon="mdiChevronLeft" size="20" />
        </button>
        <button type="button" class="round nav next chrome" aria-label="Next (→)" @click="go(1)">
          <v-icon :icon="mdiChevronRight" size="20" />
        </button>
      </template>

      <!-- bottom: hint and toolbar -->
      <footer class="bottom chrome">
        <p class="hint">
          Scroll to zoom · Drag to pan · F fit · V fill · 0 for 100% · H hide · P slideshow · D
          download
        </p>
        <div class="controls" role="toolbar" aria-label="Zoom and view">
          <template v-if="canPlay">
            <button
              type="button"
              class="round"
              :class="{ active: playing }"
              :aria-label="playing ? 'Pause slideshow (P)' : 'Start slideshow (P)'"
              :aria-pressed="playing"
              :title="playing ? 'Pause slideshow (P)' : 'Start slideshow (P)'"
              @click="toggleSlideshow"
            >
              <v-icon :icon="playing ? mdiPause : mdiPlay" size="18" />
            </button>
            <!-- above the viewer (z-index 3000); dark like the viewer, also in the light theme -->
            <v-menu location="top" :z-index="DIALOG_Z_INDEX" theme="dark">
              <template #activator="{ props: menuProps }">
                <button
                  v-bind="menuProps"
                  type="button"
                  class="percent interval"
                  :aria-label="`Slideshow interval: ${slideshowInterval} seconds`"
                  title="Slideshow interval"
                >
                  {{ slideshowInterval }} s
                </button>
              </template>
              <v-list density="compact" aria-label="Slideshow interval">
                <v-list-item
                  v-for="seconds in SLIDESHOW_INTERVALS"
                  :key="seconds"
                  :active="seconds === slideshowInterval"
                  color="primary"
                  :title="`${seconds} seconds`"
                  @click="setSlideshowInterval(seconds)"
                />
              </v-list>
            </v-menu>
            <span class="divider" aria-hidden="true" />
          </template>
          <button type="button" class="round" aria-label="Zoom out (−)" @click="zoomBy(0.8)">
            <v-icon :icon="mdiMagnifyMinusOutline" size="18" />
          </button>
          <button
            type="button"
            class="percent"
            :aria-label="`Zoom ${percent}, click for 100%`"
            title="100% (0)"
            @click="actualSize()"
          >
            {{ percent }}
            <v-progress-circular v-if="loadingOriginal" indeterminate size="12" width="2" />
          </button>
          <button type="button" class="round" aria-label="Zoom in (+)" @click="zoomBy(1.25)">
            <v-icon :icon="mdiMagnifyPlusOutline" size="18" />
          </button>
          <span class="divider" aria-hidden="true" />
          <button
            type="button"
            class="round"
            :class="{ active: zp.isFit.value }"
            aria-label="Fit to screen (F)"
            :aria-pressed="zp.isFit.value"
            @click="fitToScreen"
          >
            <v-icon :icon="mdiFitToScreenOutline" size="18" />
          </button>
          <button
            type="button"
            class="round"
            :class="{ active: zp.isFill.value }"
            aria-label="Fill screen, stays on while browsing (V)"
            :aria-pressed="zp.isFill.value"
            title="Fill screen (V)"
            @click="toggleFill"
          >
            <v-icon :icon="mdiArrowExpandAll" size="18" />
          </button>
          <button type="button" class="round" aria-label="Rotate (R)" @click="rotate">
            <v-icon :icon="mdiRotateRight" size="18" />
          </button>
          <span class="divider" aria-hidden="true" />
          <button
            type="button"
            class="round"
            aria-label="Hide interface (H)"
            @click="uiHidden = true"
          >
            <v-icon :icon="mdiEyeOffOutline" size="18" />
          </button>
        </div>
      </footer>

      <!-- details -->
      <Transition name="slide">
        <aside v-if="showInfo && !uiHidden" class="info" aria-label="Details">
          <p v-if="current.description" class="description">{{ current.description }}</p>
          <div v-if="current.characters.length" class="characters" aria-label="Characters">
            <button
              v-for="character in current.characters"
              :key="character.id"
              type="button"
              class="character"
              :title="`Show all images of ${character.name}`"
              @click="showCharacter(character)"
            >
              <CharacterAvatar :name="character.name" :size="20" />
              {{ character.name }}
            </button>
          </div>
          <div v-if="current.tags.length" class="tags">
            <span v-for="tag in current.tags" :key="tag" class="tag">{{ tag }}</span>
          </div>
          <dl>
            <template v-for="[label, value] in details" :key="label">
              <dt>{{ label }}</dt>
              <dd>{{ value }}</dd>
            </template>
          </dl>
          <a :href="current.url" target="_blank" rel="noopener" class="original">
            Open original <v-icon :icon="mdiOpenInNew" size="14" />
          </a>
          <!-- the viewer is always dark, also in the light theme (with-background also gives
               the comments' own colors the dark theme; the background itself stays transparent) -->
          <v-theme-provider theme="dark" with-background class="comments-theme">
            <ImageComments :image-id="current.id" />
          </v-theme-provider>
        </aside>
      </Transition>
    </div>
  </Teleport>

  <template v-if="auth.admin">
    <ImageEditDialog
      v-if="editUsed"
      v-model="editOpen"
      :image="dialogImage"
      :z-index="DIALOG_Z_INDEX"
    />
    <ImageDeleteDialog
      v-if="deleteUsed"
      v-model="deleteOpen"
      :image="dialogImage"
      :z-index="DIALOG_Z_INDEX"
      @deleted="onDeleted"
    />
  </template>
</template>

<style scoped>
.viewer {
  --accent: #4ade80;
  --chrome-bg: rgb(30 30 30 / 0.85);
  --chrome-border: rgb(255 255 255 / 0.12);

  position: fixed;
  inset: 0;
  z-index: 3000;
  background: rgb(0 0 0 / 0.92);
  color: #f5f5f5;
  outline: none;
  user-select: none;
}

.stage {
  position: absolute;
  inset: 0;
  overflow: hidden;
  touch-action: none;
}

.image {
  position: absolute;
  top: 50%;
  left: 50%;
  max-width: none;
  transform-origin: center;
  will-change: transform;
}

/* ---------- interface ---------- */
.chrome {
  transition: opacity 0.25s ease;
}

.ui-hidden .chrome {
  opacity: 0;
  pointer-events: none;
}

.meta {
  position: absolute;
  top: 0.9rem;
  left: 1rem;
  max-width: min(32rem, 60vw);
  text-shadow: 0 1px 3px rgb(0 0 0 / 0.8);
  pointer-events: none;
}

.meta h2 {
  margin: 0;
  font-size: 1rem;
  font-weight: 400;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.meta p {
  margin: 0.1rem 0 0;
  font-size: 0.8rem;
  opacity: 0.85;
}

.top-actions {
  position: absolute;
  top: 0.75rem;
  right: 0.75rem;
  display: flex;
  gap: 0.5rem;
}

.round {
  all: unset;
  display: grid;
  place-items: center;
  width: 2.25rem;
  height: 2.25rem;
  border-radius: 50%;
  background: var(--chrome-bg);
  border: 1px solid var(--chrome-border);
  color: #f5f5f5;
  cursor: pointer;
  transition:
    background 0.15s,
    color 0.15s;
}

.round:hover {
  background: rgb(60 60 60 / 0.9);
}

.round:focus-visible,
.percent:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}

.round:disabled {
  opacity: 0.5;
  cursor: progress;
}

.round.active {
  background: var(--accent);
  border-color: var(--accent);
  color: #0b0b0b;
}

.round.favorite {
  color: #ff6b81;
}

.favorite-mark {
  display: grid;
  place-items: center;
  width: 2.25rem;
  height: 2.25rem;
  color: #ff6b81;
  filter: drop-shadow(0 1px 2px rgb(0 0 0 / 0.8));
}

.nav {
  position: absolute;
  top: 50%;
  transform: translateY(-50%);
}

.prev {
  left: 0.75rem;
}

.next {
  right: 0.75rem;
}

.bottom {
  position: absolute;
  bottom: 1rem;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 0.6rem;
  width: max-content;
  max-width: calc(100vw - 2rem);
}

.hint {
  margin: 0;
  font-size: 0.75rem;
  opacity: 0.75;
  text-align: center;
  text-shadow: 0 1px 3px rgb(0 0 0 / 0.8);
}

.controls {
  display: flex;
  align-items: center;
  gap: 0.4rem;
}

.percent {
  all: unset;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 0.35rem;
  min-width: 3.75rem;
  height: 2.25rem;
  padding: 0 0.5rem;
  border-radius: 8px;
  background: var(--chrome-bg);
  border: 1px solid var(--chrome-border);
  font-size: 0.85rem;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
}

.interval {
  min-width: 2.75rem;
}

.divider {
  width: 1px;
  height: 1.25rem;
  margin: 0 0.25rem;
  background: var(--chrome-border);
}

/* ---------- slideshow progress ---------- */
.slide-progress {
  position: absolute;
  top: 0;
  left: 0;
  z-index: 1;
  height: 3px;
  width: 100%;
  background: var(--accent);
  transform-origin: left center;
  animation: slide-progress linear forwards;
  pointer-events: none;
}

.ui-hidden .slide-progress {
  opacity: 0.5;
}

@keyframes slide-progress {
  from {
    transform: scaleX(0);
  }

  to {
    transform: scaleX(1);
  }
}

/* ---------- details ---------- */
.info {
  position: absolute;
  top: 3.75rem;
  right: 0.75rem;
  width: min(20rem, calc(100vw - 1.5rem));
  max-height: calc(100% - 11rem);
  overflow-y: auto;
  padding: 1rem;
  border-radius: 12px;
  background: var(--chrome-bg);
  border: 1px solid var(--chrome-border);
  backdrop-filter: blur(8px);
  user-select: text;
  display: flex;
  flex-direction: column;
  gap: 0.8rem;
  font-size: 0.875rem;
}

.description {
  margin: 0;
  line-height: 1.5;
}

.characters {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
}

.character {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  padding: 0.2rem 0.7rem 0.2rem 0.25rem;
  border-radius: 999px;
  border: 1px solid var(--chrome-border);
  background: rgb(255 255 255 / 0.08);
  color: inherit;
  font: inherit;
  cursor: pointer;
  transition: background-color 0.15s ease;
}

.character:hover,
.character:focus-visible {
  background: rgb(255 255 255 / 0.18);
}

.character:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}

.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem;
}

.tag {
  padding: 0.15rem 0.6rem;
  border-radius: 999px;
  background: rgb(255 255 255 / 0.1);
  font-size: 0.8rem;
}

dl {
  margin: 0;
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 0.35rem 0.9rem;
}

dt {
  opacity: 0.65;
}

dd {
  margin: 0;
}

.original {
  color: var(--accent);
  text-decoration: none;
}

.original:hover {
  text-decoration: underline;
}

.slide-enter-active,
.slide-leave-active {
  transition:
    opacity 0.2s ease,
    transform 0.2s ease;
}

.slide-enter-from,
.slide-leave-to {
  opacity: 0;
  transform: translateX(1rem);
}

@media (max-width: 640px) {
  .hint {
    display: none;
  }

  .meta {
    max-width: calc(100vw - 9rem);
  }
}

@media (prefers-reduced-motion: reduce) {
  .chrome,
  .slide-enter-active,
  .slide-leave-active {
    transition: none;
  }

  /* no moving bar; the pause button already shows that the slideshow runs */
  .slide-progress {
    display: none;
  }
}
.comments-theme {
  background: transparent;
}
</style>
