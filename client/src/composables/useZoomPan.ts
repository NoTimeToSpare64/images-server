import { computed, onBeforeUnmount, ref, watch, type Ref } from 'vue'

export interface Size {
  width: number
  height: number
}

export interface Point {
  x: number
  y: number
}

/** 'fit' = fit to screen, 'fill' = fill the screen, 'free' = manually zoomed/panned */
export type ZoomMode = 'fit' | 'fill' | 'free'

const MAX_SCALE = 8 // 800%

/**
 * Zoom, pan and rotate logic for the viewer.
 *
 * - `scale` 1 = 100% (one image pixel per CSS pixel)
 * - `x`/`y` = offset of the image center relative to the center of the stage
 * - "fit" = as large as possible within the stage (with a margin), but never larger than 100%
 * - "fill" = covers the whole stage, even if that means enlarging or cropping;
 *   whatever is out of view can be seen by dragging
 *
 * Points (e.g. the mouse) are given relative to the center of the stage,
 * so zooming in happens around the point under the cursor.
 */
export function useZoomPan(
  stage: Ref<HTMLElement | null>,
  natural: Ref<Size>,
  padding: Ref<number>,
) {
  const scale = ref(1)
  const x = ref(0)
  const y = ref(0)
  const rotation = ref(0) // 0, 90, 180, 270
  const mode = ref<ZoomMode>('fit')
  const stageSize = ref<Size>({ width: 0, height: 0 })

  // ---------- track stage size ----------
  let observer: ResizeObserver | undefined
  watch(
    stage,
    (el) => {
      observer?.disconnect()
      if (!el) return
      observer = new ResizeObserver(([entry]) => {
        if (entry)
          stageSize.value = { width: entry.contentRect.width, height: entry.contentRect.height }
      })
      observer.observe(el)
    },
    { immediate: true },
  )
  onBeforeUnmount(() => observer?.disconnect())

  /** Dimensions as shown on screen (after rotating). */
  const rotated = computed<Size>(() =>
    rotation.value % 180 === 0
      ? natural.value
      : { width: natural.value.height, height: natural.value.width },
  )

  const hasSize = computed(
    () =>
      stageSize.value.width > 0 &&
      stageSize.value.height > 0 &&
      rotated.value.width > 0 &&
      rotated.value.height > 0,
  )

  const fitScale = computed(() => {
    if (!hasSize.value) return 1
    const { width, height } = stageSize.value
    const p = padding.value
    return Math.min(
      1,
      Math.max(0.01, (width - 2 * p) / rotated.value.width),
      Math.max(0.01, (height - 2 * p) / rotated.value.height),
    )
  })

  const fillScale = computed(() => {
    if (!hasSize.value) return 1
    const { width, height } = stageSize.value
    return Math.max(width / rotated.value.width, height / rotated.value.height)
  })

  const minScale = computed(() => fitScale.value / 2)
  const maxScale = computed(() => Math.max(MAX_SCALE, fillScale.value))

  /** Can the image be panned (is it larger than the stage)? */
  const canPan = computed(
    () =>
      rotated.value.width * scale.value > stageSize.value.width + 1 ||
      rotated.value.height * scale.value > stageSize.value.height + 1,
  )

  function clampPosition() {
    const maxX = Math.max(0, (rotated.value.width * scale.value - stageSize.value.width) / 2)
    const maxY = Math.max(0, (rotated.value.height * scale.value - stageSize.value.height) / 2)
    x.value = Math.min(maxX, Math.max(-maxX, x.value))
    y.value = Math.min(maxY, Math.max(-maxY, y.value))
  }

  function setScale(next: number, at: Point = { x: 0, y: 0 }) {
    const clamped = Math.min(maxScale.value, Math.max(minScale.value, next))
    const ratio = clamped / scale.value
    // the point under the cursor stays in the same place
    x.value = at.x - (at.x - x.value) * ratio
    y.value = at.y - (at.y - y.value) * ratio
    scale.value = clamped
    mode.value = 'free'
    clampPosition()
  }

  function zoomBy(factor: number, at?: Point) {
    setScale(scale.value * factor, at)
  }

  function center(nextScale: number, nextMode: ZoomMode) {
    scale.value = nextScale
    x.value = 0
    y.value = 0
    mode.value = nextMode
  }

  function fit() {
    center(fitScale.value, 'fit')
  }

  function fill() {
    center(fillScale.value, 'fill')
  }

  /** 100%: one image pixel per screen pixel (CSS). */
  function actualSize(at?: Point) {
    setScale(1, at)
  }

  function panBy(dx: number, dy: number) {
    x.value += dx
    y.value += dy
    // In fill mode, panning keeps it "filling"; the scale does not change
    if (mode.value !== 'fill') mode.value = 'free'
    clampPosition()
  }

  /** Rotates 90° and keeps fit/fill. */
  function rotate() {
    rotation.value = (rotation.value + 90) % 360
    if (mode.value === 'fill') fill()
    else fit()
  }

  /** New image: not rotated, in the chosen base view. */
  function reset(base: 'fit' | 'fill' = 'fit') {
    rotation.value = 0
    if (base === 'fill') fill()
    else fit()
  }

  // On a different window size, a different image or a hidden interface:
  // recalculate fit/fill, otherwise just keep it within bounds
  watch([fitScale, fillScale], () => {
    if (mode.value === 'fit') fit()
    else if (mode.value === 'fill') fill()
    else clampPosition()
  })

  /** "Fit" also when you manually end up at exactly the fitting size */
  const isFit = computed(
    () =>
      mode.value === 'fit' ||
      (mode.value === 'free' &&
        Math.abs(scale.value - fitScale.value) < 0.001 &&
        x.value === 0 &&
        y.value === 0),
  )
  const isFill = computed(() => mode.value === 'fill')

  return {
    scale,
    x,
    y,
    rotation,
    stageSize,
    isFit,
    isFill,
    canPan,
    setScale,
    zoomBy,
    fit,
    fill,
    actualSize,
    panBy,
    rotate,
    reset,
  }
}
