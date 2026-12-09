# Image Server – client

Vue 3 + TypeScript client for the Image Server API.

**Stack**, all free to use:

| Part | Package | License |
|---|---|---|
| UI components | [Vuetify 4](https://vuetifyjs.com) | MIT |
| Icons | [@mdi/js](https://pictogrammers.com/library/mdi/) (Material Design Icons, as SVG) | Apache 2.0 |
| API data, caching | [TanStack Query](https://tanstack.com/query) | MIT |
| Typed API client | [openapi-fetch](https://openapi-ts.dev/openapi-fetch/) | MIT |
| Placeholder while loading | [blurhash](https://github.com/woltapp/blurhash) | MIT |

## Getting started

Packages come from the public npm registry (see `.npmrc`), even if your global `~/.npmrc` points to another registry.

```bash
npm install
npm run dev        # http://localhost:5173
```

The server must be running on http://localhost:8080. Vite forwards all `/api` requests there, so CORS is not needed. The footer's server status (`/actuator/health`) and **API docs** link (`/swagger-ui.html`, `/swagger-ui/…`, `/v3/api-docs`) are forwarded to the same server.
If the server runs on a different port: `API_TARGET=http://localhost:9090 npm run dev`.

### On your phone (local network, development only)

```bash
LAN_PASSWORD='choose-a-password' npm run dev
```

(PowerShell: `$env:LAN_PASSWORD='choose-a-password'; npm run dev`.) Vite then also listens on the
local network and prints the address (`➜ Network: http://192.168.x.x:5173/`); open it on a phone on
the same Wi-Fi. Every device except this computer first gets the browser's password prompt (any
username, this password); the phone's browser can remember it. The Spring Boot server stays on
`localhost`: the phone only talks to Vite, which forwards `/api`.

- Without `LAN_PASSWORD` the dev server is only reachable from this computer. Don't use
  `npm run dev -- --host` instead: that opens it to the network without a password.
- This only exists in the dev server (`vite`), not in a build.
- It is plain `http`, so the password and everything else is not encrypted on the Wi-Fi: fine at
  home, not on a public network.
- macOS may ask whether `node` may accept incoming connections: allow it.

## Scripts

| Script | What |
|---|---|
| `npm run dev` | Dev server with hot reload |
| `npm run build` | Type check + production build to `dist/` |
| `npm run type-check` | Check TypeScript only |
| `npm run lint` | oxlint + ESLint (with automatic fixes) |
| `npm run format` | Prettier |
| `npm run generate:api` | Regenerate the TypeScript types from the OpenAPI spec of the running server |

## Structure

```
src/
├── api/
│   ├── schema.d.ts      Generated from /v3/api-docs (do not edit by hand)
│   ├── client.ts        Typed fetch client (openapi-fetch) + error handling
│   ├── queries.ts       TanStack Query composables: useImages, useCharacters, useHome, ...
│   └── bulkUpload.ts    Uploads with progress (XMLHttpRequest): single images and zips
├── composables/
│   ├── useImageFilters  Search/filter/sort state, stored in the URL
│   └── useZoomPan       Zoom, drag and rotate logic of the viewer
├── components/
│   ├── AppFooter        Footer: copyright, page links, API docs link, server status
│   ├── ImageViewer      Full-screen viewer (zoom, download, slideshow, admin edit/delete)
│   ├── ImageTile, MasonryLayout, BlurhashImage, GalleryControls
│   ├── CharacterSelect  Multi-select for characters (server-side search, avatars); filter + dialogs
│   ├── CharacterAvatar  Profile thumbnail or coloured initials
│   ├── ImagePickerDialog  Choose an image (search, pages, optional character filter)
│   ├── dashboard/       DailyChart (bars per day) and RankedList (top lists) for the dashboard
│   └── UploadDialog, LoginDialog, ImageEditDialog, ImageDeleteDialog,
│       CharacterDialog, CharacterDeleteDialog   (loaded on first use)
├── utils/characters.ts  Initials and a stable colour per name
├── views/               Pages: HomeView, GalleryView, ImageView (one image), CharactersView,
│                        DashboardView (admins only; each lazy-loaded by the router)
├── stores/              Pinia: auth, notifications (snackbar), display preferences (incl. theme
│                        and slideshow interval), running bulk upload
├── plugins/vuetify.ts   Themes (dark/light), icons, locale, defaults
├── assets/main.css      Fonts and the shared content width (--content-width, --content-padding)
└── router/              Routes (lazy page imports)
```

**API changed?** Start the server and run `npm run generate:api`. TypeScript then points out every place in the client that needs to be updated.

**Using icons:** import the icon from `@mdi/js` and pass it in, for example:

```vue
<script setup lang="ts">
import { mdiHeart } from '@mdi/js'
</script>

<template>
  <v-btn :prepend-icon="mdiHeart">Favorite</v-btn>
</template>
```

This way only the icons you use end up in the build. You can search for icons at https://pictogrammers.com/library/mdi/.

## Appearance

- **Fonts:** [Cagliostro](https://fonts.google.com/specimen/Cagliostro) for all text and [Dancing Script](https://fonts.google.com/specimen/Dancing+Script) for the logo, loaded via Google Fonts in `index.html`.
- **Colors:** dark theme (`#181818`, `#222222`, `#282828`, from the Vue palette) with a green accent (`#4ade80`), and a light theme (soft grey page `#f3f4f3`, white surfaces, accent `#16a34a`), both in [plugins/vuetify.ts](src/plugins/vuetify.ts).
- **Light/dark:** the sun/moon button in the app bar switches the theme (Vuetify's `useTheme().change()`, in [App.vue](src/App.vue)). The choice is remembered in the display preferences (localStorage); without a saved choice the app is dark. The home page colors are CSS variables in [HomeView.vue](src/views/HomeView.vue) (`--home-frame-bg`, `--home-card-bg`, …): black frame with green cards in dark, white frame with light green cards and dark text in light. The full-screen viewer always stays dark.
- **Width:** app bar, page content and footer share one maximum width and padding (`--content-width`, `--content-padding` in [main.css](src/assets/main.css)).

## Footer

Every page ends with a footer ([AppFooter.vue](src/components/AppFooter.vue)), at the bottom of the window on short pages:

- left: © year Image Server; middle: links to Home, Gallery and Characters;
- right: **API docs** (the server's Swagger UI, opens in a new tab) and the **server status**: a green dot "Server online" when `GET /actuator/health` answers `UP`, a red dot "Server offline" when it answers `DOWN` or cannot be reached. It is checked every 60 seconds with TanStack Query, only while the tab is visible (and again when you return to it).

On small screens the three parts are stacked.

## Overview

- **Filters** (at the top): search, characters, tags, date taken and favorites. They are stored in the URL (e.g. `/gallery?characters=<id>,<id>&tags=sea`), so sharing links and the back button work.
- **Characters filter** ([CharacterSelect.vue](src/components/CharacterSelect.vue)): a multi-select that searches the server as you type (name or alias) and shows each character's profile thumbnail or initials. With several characters, images showing **any** of them are shown. Characters in a shared link that are not loaded yet are fetched by id, so their chips show names.
- **Display bar:** sorting (e.g. "Newest first"), items per page (20/40/60/100), layout (**Masonry** or **Grid**), and whether name, artist and date are shown with the images. These choices are personal preferences and are remembered in the browser (localStorage).
- **Masonry** ([MasonryLayout.vue](src/components/MasonryLayout.vue)): every image keeps its own aspect ratio. Because the server provides width and height, the layout is correct immediately, without shifting while loading.

## Home page

The two images on the home page ([HomeView.vue](src/views/HomeView.vue)) are chosen by an administrator, one per slot: **intro** (overlapping the welcome card) and **featured** (the large image). They come from `GET /api/home`; an empty slot shows a placeholder.

Administrators see a small **Choose image** button on each slot (and in an empty slot's placeholder). It opens the image picker; choosing an image saves it with `PUT /api/home/slots/{slot}` and updates the cached home page directly. **Remove image** in the picker clears the slot.

## Characters

Images are linked to the **characters** they show; an image can show several. A character has a name, aliases (other names), a description and an optional profile image.

- **Characters page** (`/characters`, [CharactersView.vue](src/views/CharactersView.vue); the old `/category` redirects there): a grid of cards with the profile image (or coloured initials), name, aliases, description and number of images. The search field matches names and aliases and, like the page number, is stored in the URL. Clicking a card opens the gallery filtered on that character (`/gallery?characters=<id>`).
- **In the viewer**, the details panel shows the image's characters; clicking one closes the viewer and shows all images of that character.
- **Administrators** create characters with **New character** and edit or delete them with the buttons on each card ([CharacterDialog.vue](src/components/CharacterDialog.vue)). Aliases are entered as chips. **Choose image** for the profile image opens the image picker limited to the character's own images (a switch shows all images). Server validation errors appear under the fields; a duplicate name shows the server's message under the name. Deleting a character keeps its images; only the link is removed.

**Comments** ([ImageComments.vue](src/components/ImageComments.vue)): in the viewer's details panel (**I**). Anyone can comment with a name, which is remembered in the browser; **Ctrl/Cmd + Enter** sends. Administrators see a delete button on every comment and may leave the name empty. Keys typed in the comment fields are not viewer shortcuts (**Esc** leaves the field).

**Dashboard** (`/dashboard`, [DashboardView.vue](src/views/DashboardView.vue), administrators only: the route guard sends others to the home page, and the menu link only appears for administrators): visitors, page views and images viewed for the last 7, 30 or 90 days, a bar chart per day (hover a bar for its numbers, or open **Show as table**), the most viewed images and pages, where visitors came from, and their devices, browsers and operating systems. The data comes from [visits.ts](src/api/visits.ts): the router reports one page view per page (not for every filter change in the query string), and the viewer reports every image it shows. Administrators are never counted; see the server README for the privacy details.

**Image quality** in the gallery bar: which version the tiles load. **Thumbnail** (max 400 px, fast) is the default; tall, narrow images can look blurry in a wide column, so **Medium** (max 1200 px) is sharper, and **Original** loads the full file (heavy with many images per page).

**Image picker** ([ImagePickerDialog.vue](src/components/ImagePickerDialog.vue)): reusable dialog with a name search, pages of thumbnails and the current image highlighted. Each thumbnail is a button labelled with the image name, so it works with the keyboard. It is used for the home page slots and for profile images.

## Logging in

Everyone can browse without logging in. Uploading, editing, deleting and favorites are only shown to an **administrator**: log in via **Log in** at the top right (see the [server README](../README.md#authentication) for the admin account). Logged in, the account menu shows your name and **Log out**.

- The session is a cookie; `src/stores/auth.ts` keeps track of who is logged in (`GET /api/auth/me` at startup).
- Every write request automatically sends the CSRF token (`X-XSRF-TOKEN`, from the `XSRF-TOKEN` cookie; see `src/api/csrf.ts`).
- If the session expires, the next write request gets a `401` and you see "Your session has expired. Log in again."

**Editing and deleting** happens in the viewer (admins only): the pencil (or **E**) opens a dialog for name, description, artist, characters and tags; the trash can deletes the image after confirmation and moves on to the next image.

## Uploading

The **Upload** button at the top right (administrators only) opens the **Upload images** dialog ([UploadDialog.vue](src/components/UploadDialog.vue)). You can drop in either **one or more images** or **one zip file**:

| What you choose | What happens |
|---|---|
| **One image** | You can set its name (prefilled from the file name) and description, plus characters, artist and tags. |
| **Several images** | Characters, artist and tags apply to all; each image is named after its file name. The browser sends them one by one. |
| **A zip file** | The server extracts and processes it in the background (`POST /api/images/bulk`). Images may be in subfolders; other files are skipped. Characters, artist and tags apply to all. |

JPEG, PNG, GIF and WebP, max 10 MB per image (larger images are skipped, also inside a zip). A zip together with images is not allowed.

1. **Progress:** you see "x of y", the current file and the running counts. New images already appear in the gallery.
2. **Background:** **Continue in background** closes the dialog. The progress is then shown in the top bar (click to reopen the dialog), and a notification appears when it is done.
3. **Stopping:** **Stop upload** stops after (or aborts) the current file; anything already added is kept.
4. **Result:** how many images were added, already existed, were skipped or failed, with the reason per file.

The progress is tracked in a Pinia store ([stores/bulkUpload.ts](src/stores/bulkUpload.ts)), separate from the dialog. If you refresh the page during a **zip** upload, the client picks it up again (sessionStorage); separate images are sent by the browser itself, so a refresh stops those.

Sending uses `XMLHttpRequest` ([api/bulkUpload.ts](src/api/bulkUpload.ts)), because `fetch` does not report upload progress.

## Viewer

Click an image to view it full screen ([ImageViewer.vue](src/components/ImageViewer.vue)).

| Action | Mouse / touch | Key |
|---|---|---|
| Zoom in / out | scroll wheel, pinch, − and + buttons | `+` / `-` |
| 100% (one image pixel per screen pixel) | click the percentage, or double-click | `0` |
| Fit to screen | green button, or double-click | `F` |
| Fill screen (cropping; stays on while browsing and is remembered) | fill button next to fit | `V` |
| Pan | drag (when the image is larger than the screen) | |
| Rotate (90°) | rotate button | `R` |
| Hide interface | eye button; tap to bring it back | `H` |
| Details (characters, tags, camera, file) | i button at the top right | `I` |
| Download the original file (original file name) | download button at the top right | `D` |
| Slideshow: start / pause | play button (first in the bottom toolbar); the button next to it sets 3, 5 or 10 seconds per image (remembered) | `P` |
| Previous / next | side arrows, swipe in fit view | `←` / `→` |
| Close | ✕ | `Esc` |

The viewer first shows the medium-sized version (max 1200px) and automatically loads the original as soon as you zoom in far enough that it is needed for a sharp image. On retina screens that can already be the case in fit view.

**Download** uses `GET /api/images/{id}/file?download=true`: the server sends the original as an attachment with its original file name, so the browser saves it instead of opening it.

**Slideshow:** shows the next image every 3, 5 or 10 seconds; after the last image of the current list it starts again at the first. A thin bar at the top shows the progress of the current slide (hidden with *reduce motion*). The next image is preloaded and decoded before it is shown, so slides do not flash. The slideshow pauses when you browse yourself, zoom, pan or rotate, open the edit or delete dialog, or switch to another tab, and stops when you close the viewer. Fit and fill (`F`/`V`) keep it running, so you can watch a slideshow filling the screen.

## Image page

Besides the viewer, an image can open on a page of its own: **Open images in** in the gallery bar (**Viewer (full screen)** is the default, **Page** the alternative; remembered in the browser). The page ([ImageView.vue](src/views/ImageView.vue), `/images/:id`) shows, below each other:

- the image, as large as fits on the screen (click it, or the full-screen button, for the viewer with zoom and rotate);
- the options: back to the **Gallery**, full screen, download, open original, and for administrators favorite, edit and delete (after deleting you go to the next image);
- the two **older** and two **newer** images (by upload date, from `GET /api/images/{id}/neighbors`); **←** and **→** go to the closest one;
- the details (name, description, characters and tags as links to the gallery, artist, camera, size, dates);
- the comments.

The gallery's filters stay in the address (`/images/<id>?tags=sea`), so the older and newer images stay within the same search, characters or tags, and **Gallery** goes back to exactly that view. The address can be shared, and every image page counts as the page `/images` in the statistics (plus a view of the image).

## Performance

The production build is split so the first visit downloads as little as possible:

- **Lazy pages:** every route is a dynamic `import()` ([router/index.ts](src/router/index.ts)).
- **Lazy components:** the viewer is only mounted when an image is opened (and prefetched once the browser is idle on the gallery page); the upload, login, edit and delete dialogs are `defineAsyncComponent`s that are rendered from their first opening. The upload progress in the app bar comes from the Pinia store, so it works without the dialog being loaded.
- **Vuetify tree-shaking:** `vite-plugin-vuetify` with `autoImport: true` only bundles the Vuetify components that are used, and each component ends up in the chunk of the page or dialog that uses it.
- **Vendor chunks** (`build.rolldownOptions.output.codeSplitting` in [vite.config.ts](vite.config.ts)): `vue` (Vue, Vue Router, Pinia), `vuetify` (Vuetify core, without components) and `tanstack`. They only change when a dependency is updated, so browsers keep them cached across releases.

| Build | Largest JS chunk | Downloaded for the home page (gzip, JS + CSS) |
|---|---|---|
| Before (one bundle) | 622 kB (211 kB gzip) | ~264 kB (everything) |
| After | 185 kB `vuetify` (67 kB gzip) | ~207 kB |

The biggest remaining part is `vuetify/styles` (≈205 kB CSS, 30 kB gzip: base styles and utility classes); trimming it would need Vuetify's Sass configuration (and the `sass` package).
