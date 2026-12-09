import {
  keepPreviousData,
  type QueryClient,
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/vue-query'
import { computed, type MaybeRefOrGetter, toValue } from 'vue'

import type { ImageFilters } from '@/composables/useImageFilters'

import {
  api,
  ensureOk,
  type Character,
  type CharacterRequest,
  type Comment,
  type CommentRequest,
  type HomeResponse,
  type HomeSlot,
  type Image,
  type ImageRequest,
  unwrap,
} from './client'

/**
 * All API calls as TanStack Query composables. They handle caching,
 * loading state and refetching; components only need to display the data.
 */

export interface CharacterListParams {
  search?: string
  /** 0-based, like the API */
  page?: number
  size?: number
}

export interface ImagePickerParams {
  search: string
  characterId: string | null
  page: number
  size: number
}

export const queryKeys = {
  images: ['images'] as const,
  imageList: (f: ImageFilters) => ['images', 'list', f] as const,
  imagePicker: (p: ImagePickerParams) => ['images', 'picker', p] as const,
  /** Under 'images': the home page contains images, so it refreshes whenever they change */
  home: ['images', 'home'] as const,
  characters: ['characters'] as const,
  characterList: (p: CharacterListParams) => ['characters', 'list', p] as const,
  character: (id: string) => ['characters', 'detail', id] as const,
  tags: (search: string) => ['tags', search] as const,
  analytics: (p: AnalyticsParams) => ['analytics', p] as const,
  comments: (imageId: string) => ['comments', imageId] as const,
  image: (id: string) => ['images', 'one', id] as const,
  imageNeighbors: (id: string, f: ImageFilters) => ['images', 'neighbors', id, f] as const,
}

/** A period of days, both inclusive (YYYY-MM-DD) */
export interface AnalyticsParams {
  from: string
  to: string
}

/** The gallery filters as API query parameters (without sorting and paging) */
function filterParams(f: ImageFilters) {
  return {
    search: f.search || undefined,
    characterId: f.characterIds.length ? f.characterIds : undefined,
    tags: f.tags.length ? f.tags : undefined,
    favorite: f.favorite || undefined,
    takenFrom: f.takenFrom ?? undefined,
    takenTo: f.takenTo ?? undefined,
  }
}

export function useImages(filters: MaybeRefOrGetter<ImageFilters>) {
  return useQuery({
    queryKey: computed(() => queryKeys.imageList(toValue(filters))),
    queryFn: async ({ signal }) => {
      const f = toValue(filters)
      return unwrap(
        await api.GET('/api/images', {
          signal,
          params: {
            query: {
              ...filterParams(f),
              sort: [f.sort],
              page: f.page,
              size: f.size,
            },
          },
        }),
      )
    },
    // Keep showing the current page while the next one loads (no flash)
    placeholderData: keepPreviousData,
  })
}

/** Images to choose from in the image picker (newest first). */
export function usePickerImages(params: MaybeRefOrGetter<ImagePickerParams>) {
  return useQuery({
    queryKey: computed(() => queryKeys.imagePicker(toValue(params))),
    queryFn: async ({ signal }) => {
      const p = toValue(params)
      return unwrap(
        await api.GET('/api/images', {
          signal,
          params: {
            query: {
              search: p.search || undefined,
              characterId: p.characterId ? [p.characterId] : undefined,
              sort: ['createdAt,desc'],
              page: p.page,
              size: p.size,
            },
          },
        }),
      )
    },
    placeholderData: keepPreviousData,
  })
}

// ---------- characters ----------

/** A page of characters, sorted by name; `search` matches the name or an alias. */
export function useCharacters(params: MaybeRefOrGetter<CharacterListParams>) {
  return useQuery({
    queryKey: computed(() => queryKeys.characterList(toValue(params))),
    queryFn: async ({ signal }) => {
      const p = toValue(params)
      return unwrap(
        await api.GET('/api/characters', {
          signal,
          params: {
            query: {
              search: p.search?.trim() || undefined,
              page: p.page ?? 0,
              size: p.size ?? 20,
              sort: ['name,asc'],
            },
          },
        }),
      )
    },
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  })
}

/** One character (cached), e.g. for the names of the characters in a filter URL. */
export function fetchCharacter(queryClient: QueryClient, id: string): Promise<Character> {
  return queryClient.fetchQuery({
    queryKey: queryKeys.character(id),
    queryFn: async ({ signal }) =>
      unwrap(await api.GET('/api/characters/{id}', { signal, params: { path: { id } } })),
    staleTime: 60_000,
  })
}

/** Characters appear in image responses, so a change refreshes both. */
function invalidateCharactersAndImages(queryClient: QueryClient) {
  return Promise.all([
    queryClient.invalidateQueries({ queryKey: queryKeys.characters }),
    queryClient.invalidateQueries({ queryKey: queryKeys.images }),
  ])
}

export function useCreateCharacter() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async (body: CharacterRequest) =>
      unwrap(await api.POST('/api/characters', { body })),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: queryKeys.characters }),
  })
}

/** PUT /api/characters/{id}: replaces everything (omitted aliases / profile image = none). */
export function useUpdateCharacter() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({ id, body }: { id: string; body: CharacterRequest }) =>
      unwrap(await api.PUT('/api/characters/{id}', { params: { path: { id } }, body })),
    onSuccess: () => invalidateCharactersAndImages(queryClient),
  })
}

/** DELETE /api/characters/{id}: the images stay, only their link to the character is removed. */
export function useDeleteCharacter() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async (character: Character) =>
      ensureOk(
        await api.DELETE('/api/characters/{id}', { params: { path: { id: character.id } } }),
      ),
    onSuccess: () => invalidateCharactersAndImages(queryClient),
  })
}

// ---------- home page ----------

export function useHome() {
  return useQuery({
    queryKey: queryKeys.home,
    queryFn: async ({ signal }) => unwrap(await api.GET('/api/home', { signal })),
    staleTime: 5 * 60_000,
  })
}

/** PUT /api/home/slots/{slot}: chooses the image of a slot; null clears it (administrators only). */
export function useSetHomeSlot() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({ slot, imageId }: { slot: HomeSlot; imageId: string | null }) =>
      unwrap(
        await api.PUT('/api/home/slots/{slot}', {
          params: { path: { slot } },
          // null clears the slot (the generated type does not include the null)
          body: { imageId } as { imageId?: string },
        }),
      ),
    onSuccess: (home: HomeResponse) => queryClient.setQueryData(queryKeys.home, home),
  })
}

// ---------- tags and images ----------

/** Comments on an image, oldest first. */
export function useComments(imageId: MaybeRefOrGetter<string | null | undefined>) {
  return useQuery({
    queryKey: computed(() => queryKeys.comments(toValue(imageId) ?? '')),
    queryFn: async ({ signal }) =>
      unwrap(
        await api.GET('/api/images/{id}/comments', {
          params: { path: { id: toValue(imageId)! } },
          signal,
        }),
      ),
    enabled: computed(() => !!toValue(imageId)),
  })
}

/** POST /api/images/{id}/comments: anyone (with a name); shown right away. */
export function useAddComment() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({ imageId, body }: { imageId: string; body: CommentRequest }) =>
      unwrap(
        await api.POST('/api/images/{id}/comments', { params: { path: { id: imageId } }, body }),
      ),
    onSuccess: (comment) =>
      queryClient.setQueryData<Comment[]>(queryKeys.comments(comment.imageId), (list) => [
        ...(list ?? []),
        comment,
      ]),
  })
}

/** DELETE /api/comments/{id} (administrators only). */
export function useDeleteComment() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async (comment: Comment) =>
      ensureOk(await api.DELETE('/api/comments/{id}', { params: { path: { id: comment.id } } })),
    onSuccess: (_, comment) =>
      queryClient.setQueryData<Comment[]>(queryKeys.comments(comment.imageId), (list) =>
        (list ?? []).filter((c) => c.id !== comment.id),
      ),
  })
}

/** Visitor statistics (administrators only). */
export function useAnalytics(params: MaybeRefOrGetter<AnalyticsParams>) {
  return useQuery({
    queryKey: computed(() => queryKeys.analytics(toValue(params))),
    queryFn: async ({ signal }) =>
      unwrap(await api.GET('/api/analytics', { params: { query: toValue(params) }, signal })),
    placeholderData: keepPreviousData,
    // visits keep coming in: refresh when the admin comes back to the tab
    staleTime: 60_000,
    refetchOnWindowFocus: true,
  })
}

/** A single image (the image page). */
export function useImage(id: MaybeRefOrGetter<string>) {
  return useQuery({
    queryKey: computed(() => queryKeys.image(toValue(id))),
    queryFn: async ({ signal }) =>
      unwrap(await api.GET('/api/images/{id}', { params: { path: { id: toValue(id) } }, signal })),
  })
}

/** The images uploaded just before and after an image, within the gallery filters. */
export function useImageNeighbors(
  id: MaybeRefOrGetter<string>,
  filters: MaybeRefOrGetter<ImageFilters>,
  count = 2,
) {
  return useQuery({
    queryKey: computed(() => queryKeys.imageNeighbors(toValue(id), toValue(filters))),
    queryFn: async ({ signal }) =>
      unwrap(
        await api.GET('/api/images/{id}/neighbors', {
          params: {
            path: { id: toValue(id) },
            query: { ...filterParams(toValue(filters)), count },
          },
          signal,
        }),
      ),
    // keep the strip in place while the next image's neighbors load
    placeholderData: keepPreviousData,
  })
}

/** Tag suggestions for autocomplete. */
export async function fetchTags(search: string) {
  return unwrap(await api.GET('/api/tags', { params: { query: { search, limit: 20 } } }))
}

export function useToggleFavorite() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async (image: Image) => {
      const options = { params: { path: { id: image.id } } }
      return unwrap(
        image.favorite
          ? await api.DELETE('/api/images/{id}/favorite', options)
          : await api.PUT('/api/images/{id}/favorite', options),
      )
    },
    onSuccess: () => queryClient.invalidateQueries({ queryKey: queryKeys.images }),
  })
}

/** PUT /api/images/{id}: replaces all metadata (administrators only). */
export function useUpdateImage() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({ id, body }: { id: string; body: ImageRequest }) =>
      unwrap(await api.PUT('/api/images/{id}', { params: { path: { id } }, body })),
    // the image count per character changes when an image's characters do
    onSuccess: () => invalidateCharactersAndImages(queryClient),
  })
}

/** DELETE /api/images/{id}: removes the image and its files (administrators only). */
export function useDeleteImage() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async (image: Image) =>
      ensureOk(await api.DELETE('/api/images/{id}', { params: { path: { id: image.id } } })),
    // Not awaited: the viewer first moves on to the next image, then the lists refresh
    // (characters too: their image count, and possibly their profile image)
    onSuccess: () => void invalidateCharactersAndImages(queryClient),
  })
}
