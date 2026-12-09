# Image Server

REST service for storing and serving images, with characters, tags, favorites and an admin-curated home page.
Built with **Java 25**, **Spring Boot 4.1** and **MySQL 8**, with a **Vue 3 + TypeScript** client.

```
Image-server/
├── server/    Spring Boot REST API (Maven)
├── client/    Vue 3 + TypeScript (Vite)
└── postman/   Postman collection
```

Every upload automatically gets:

- **Thumbnails**: a thumbnail (max 400px) and a medium-sized version (max 1200px), rotated upright according to EXIF.
- **Dimensions and placeholder**: width, height, average color and a [blurhash](https://blurha.sh).
- **EXIF**: date taken and camera are extracted and searchable.
- **Privacy**: the GPS location is removed from the stored file.
- **Duplicate detection**: an identical file (SHA-256) is rejected with a reference to the existing one.
- **Modern formats** (optional, detected at startup): WebP and AVIF versions of the thumbnail and medium size, served automatically to browsers that support them, and iPhone photos (HEIC) are accepted. See [Image formats](#image-formats-webp-avif-heic).

## Quick start

**Requirements:** Java 25, MySQL 8 (installed locally, or in Docker: see [Database](#database-mysql)), Node.js 22.18+ or 24.12+, and Docker Desktop (for the tests and the optional MySQL container).

> The server and the client each live in their own folder. Run Maven commands (`./mvnw ...`) in `server/` and npm commands in `client/`. So `./mvnw` does not work from the root folder.

**Terminal 1: server** (from the root folder `Image-server`)

```bash
cd server
./mvnw spring-boot:run
```

**Terminal 2: client** (from the root folder `Image-server`)

```bash
cd client
npm install
npm run dev
```

`npm install` is only needed the first time, and after a change to `package.json`.

The client fetches npm packages from the public registry (`registry.npmjs.org`, set in `client/.npmrc`), regardless of any (work) registry in your own `~/.npmrc`.

| What | URL |
|---|---|
| **Client (Vue)** | http://localhost:5173 |
| API | http://localhost:8080/api |
| Swagger UI (try the API) | http://localhost:8080/swagger-ui.html |
| OpenAPI specification (JSON) | http://localhost:8080/v3/api-docs |
| Health check | http://localhost:8080/actuator/health |

### Test data

With the server running, fill the database with over 100 test images in all kinds of aspect ratios (macOS only):

```bash
python3 scripts/seed_test_images.py
```

- **Sources:** the macOS wallpapers and the `images/` folder. Nothing is downloaded.
- **Content:** every test image gets the tag `testdata`, plus an artist, tags and usually one to three characters (from five test characters it creates), and some become favorites.
- **Running it again** is safe: anything that already exists is skipped.
- **Login:** the script logs in as the administrator (`admin`, or `--user`). It takes the password from `APP_ADMIN_PASSWORD`, or asks for it.

Remove it all again (only the test data, your own images and characters stay; test characters are recognised by their description "Created for test data"):

```bash
python3 scripts/seed_test_images.py --remove
```

## Authentication

Everyone can **view** images, characters, tags and the home page without logging in. **Uploading, changing and deleting** (including favorites, characters and the home page images) is only allowed for an **administrator**.

### Admin account

The server creates the administrator itself at startup:

| Environment variable | Default | Meaning |
|---|---|---|
| `APP_ADMIN_USERNAME` | `admin` | Username of the administrator |
| `APP_ADMIN_PASSWORD` | _(empty)_ | Password. If set, the account is created, or its password is updated at every start (so this is also how you reset a forgotten password) |

If `APP_ADMIN_PASSWORD` is **not** set and there are no users yet, the server generates a random password once and prints it in the log:

```
WARN  ... Generated password for admin user 'admin': ...   (shown only once; set APP_ADMIN_PASSWORD to choose your own)
```

In IntelliJ: *Run → Edit Configurations → Environment variables*, e.g. `APP_ADMIN_PASSWORD=choose-something-strong`. From the terminal:

```bash
cd server
APP_ADMIN_PASSWORD='choose-something-strong' ./mvnw spring-boot:run
```

Passwords are stored as a bcrypt hash in the `users` table.

### How logging in works

- **Browser (Vue client):** log in via the *Log in* button at the top. The session is a cookie (`JSESSIONID`, HttpOnly, SameSite=Lax, 8 hours). Write requests must send a CSRF token: the server sets the cookie `XSRF-TOKEN`, and the client sends it back in the `X-XSRF-TOKEN` header.
- **API clients (Postman, curl):** use HTTP Basic auth. No CSRF token is needed then. The Postman collection does this already: fill in `adminPassword` under the collection's *Variables*, and check it with *Authentication → Who am I*.
  ```bash
  curl -u admin:choose-something-strong -X DELETE http://localhost:8080/api/images/<id>
  ```

| Endpoint | Meaning |
|---|---|
| `GET /api/auth/me` | `{ "authenticated": true, "username": "admin", "admin": true }` (or `false`/`null` when not logged in) |
| `POST /api/auth/login` | Body `{ "username": "...", "password": "..." }` → `200` with the same body, `401` on wrong credentials |
| `POST /api/auth/logout` | `204`, ends the session |

Responses: `401` when you are not logged in (or Basic credentials are wrong), `403` when you are logged in but not an administrator, or the CSRF token is missing.

## Database (MySQL)

The app uses the local MySQL on `localhost:3306` with the database `image_server_development`, as user `root` without a password.

Create the database and grant privileges once. Spring connects over TCP as `root@'%'`, not as `root@localhost` like the `mysql` CLI:

```sql
CREATE DATABASE IF NOT EXISTS image_server_development CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
GRANT ALL PRIVILEGES ON image_server_development.* TO 'root'@'%';
```

You can pass other settings with the environment variables `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`. In IntelliJ, do this via *Run → Edit Configurations → Environment variables*.

### MySQL in Docker (instead of a local installation)

[`docker-compose.yml`](docker-compose.yml) in the root folder starts MySQL 8.0 in a container. Nothing needs to be installed or granted; the data is kept in the Docker volume `mysql-data`.

```bash
docker compose up -d     # start (from the root folder)
docker compose down      # stop; the data is kept
docker compose down -v   # stop and DELETE all data
```

Then start the server with the **`docker` profile**: set `SPRING_PROFILES_ACTIVE=docker` (in IntelliJ under *Environment variables*, or `./mvnw spring-boot:run -Dspring-boot.run.profiles=docker`). The profile ([`application-docker.yml`](server/src/main/resources/application-docker.yml)) connects to:

| Setting  | Value |
|----------|-------|
| Address  | `localhost:3307` (only reachable from this machine; 3307 so it doesn't clash with a local MySQL on 3306) |
| Database | `image_server_development` |
| User     | `image_server` / password `image_server` (development only) |

Flyway creates the tables on the first start. Another port: `MYSQL_PORT=3308 docker compose up -d`, and set `DB_URL` for the server accordingly.

**Moving your existing data** from the local MySQL to the container (the images themselves stay in `server/storage`, both setups use the same folder):

```bash
mysqldump -uroot --single-transaction --set-gtid-purged=OFF image_server_development > dump.sql
docker compose exec -T mysql mysql -uimage_server -pimage_server image_server_development < dump.sql
```

Do this before the first start with the `docker` profile (an empty container database), or run `docker compose down -v && docker compose up -d` first to start from an empty one.

### Migrations (Flyway)

The schema is managed with **Flyway**. The SQL files live in [`server/src/main/resources/db/migration`](server/src/main/resources/db/migration) and run automatically at startup. Hibernate only checks that the entities and tables match (`ddl-auto: validate`).

- **Changing the schema**: add a new file, for example `V6__description.sql`. Never modify a migration that has already run; Flyway checks this with a checksum.
- **Checking the status**: `SELECT * FROM flyway_schema_history;`
- **Existing database from before Flyway**: it is automatically marked as version 1 (`baseline-on-migrate`), after which only the newer migrations run.

## Running in IntelliJ

1. *File → Open* → choose the root folder `Image-server` (not `server/`: the shared run configuration lives in `.run/` in the root folder).
2. If the Maven project is not recognised automatically, right-click `server/pom.xml` → *Add as Maven Project*.
3. Start the database: `docker compose up -d` (see [MySQL in Docker](#mysql-in-docker-instead-of-a-local-installation)).
4. Set your admin password once per computer: copy `server/config/application.yml.example` to `server/config/application.yml` and fill it in. That file is in `.gitignore`, so the password never ends up in Git.
5. Run **Image Server (Docker)** from the run configurations at the top. It is shared via [`.run/`](.run/), with the `docker` profile and the working directory `server/` already filled in.
6. Start the client in IntelliJ's terminal: `cd client && npm run dev`.

Using a MySQL installed on your Mac instead? Run `ImageServerApplication` directly (without the `docker` profile).

**The admin password** can be set in three ways; the first one that applies wins:

| Where | When to use |
|-------|-------------|
| Environment variable `APP_ADMIN_PASSWORD` (e.g. in your own run configuration) | overrides everything |
| `server/config/application.yml` (local, not in Git) | the normal way, see step 4 |
| Not set | a fresh database gets a generated password, shown once in the log; an existing database keeps its password |

A set password is applied on **every** start. After loading a dump that already contains your password, you can leave it out.

**Where do the files go?** Uploaded images and thumbnails are stored in `storage/images`, relative to the folder the server is started from. Usually that is `server/storage/images` (listed in `.gitignore`); the metadata is in MySQL.

- **IntelliJ** uses the module folder `server/` as the working directory by default. Check this under *Run → Edit Configurations → Working directory*.
- **Terminal:** so always start the server from `server/`.
- **Fixed folder:** if you want a fixed location, start with `--app.storage.location=/path/to/folder`.

Images uploaded before thumbnails existed are processed in the background at startup.

The client forwards all `/api` requests through the Vite dev server to port 8080, so CORS plays no role during development. See [client/README.md](client/README.md).

## Tests

```bash
cd server
./mvnw test
```

The tests run against a **real MySQL 8.0 in Docker** ([Testcontainers](https://testcontainers.com)). Your local database is not touched, and the Flyway migrations are tested too. **Docker Desktop must be running.** The first time, the `mysql:8.0` image is downloaded.

Tests that need a WebP/AVIF encoder or a HEIC decoder are skipped automatically on a machine without one (the HEIC tests create their test files with macOS `sips`).

## Data model

**Image**: `id`, `name`, `description`, `artist`, `characters`, `tags`, `favorite`, `createdAt`, `updatedAt`.

- File: `contentType`, `fileSize`, `originalFilename`, `url`, `mediumUrl`, `thumbnailUrl`. Internally also which WebP/AVIF versions exist (not part of the API; the server picks the format, see [Image formats](#image-formats-webp-avif-heic)).
- Derived from the image: `width`, `height`, `dominantColor`, `blurhash`.
- From EXIF: `takenAt`, `cameraMake`, `cameraModel`.

**Character**: `id`, `name` (unique, case-insensitive), `description`, `aliases` (other names), `profileImage` (optional, one of the images), `imageCount`, `createdAt`, `updatedAt`.

- An image can show **several characters** and a character appears in many images (many-to-many, at most 50 characters per image).
- Aliases are trimmed; blank ones, duplicates (case- and accent-insensitive) and an alias equal to the name are dropped. At most 20 per character, each up to 100 characters.
- The profile image is never picked automatically; without one the client shows initials. Deleting that image clears it.
- Deleting a character only removes its links; the images stay.
- (Categories existed before migration V5; they were dropped, not converted.)

**Home slot**: the image chosen by an administrator for a place on the home page: `intro` (next to the welcome text) and `featured` (the large image). Deleting the image empties the slot.

**Tag**: a label such as `sea` or `black-and-white`. An image has many tags and a tag belongs to many images.

- Tags are created automatically when an image is saved.
- They disappear by themselves when no image uses them anymore.
- Names are normalised: `" Sea "` becomes `sea`.
- At most 20 tags per image, each up to 50 characters.

All ids are **UUIDs (version 7)**, for example `019a8f3e-7c2b-7d41-9a3e-5b6c7d8e9f01`. UUIDv7 starts with a timestamp, so new ids are increasing. That keeps the primary key index in MySQL efficient, while the ids still cannot be guessed. In MySQL they are stored as `BINARY(16)`; view them readably with `SELECT BIN_TO_UUID(id), name FROM images;`.

## Endpoints

### Images

| Method | Path | Description |
|---|---|---|
| GET | `/api/images` | List with search, filters, sorting and pagination |
| GET | `/api/images/random` | Random image (same filters); `daily=true` returns the image of the day |
| GET | `/api/images/{id}` | Metadata of a single image |
| GET | `/api/images/{id}/neighbors` | The images uploaded just before (`older`) and just after (`newer`) it, closest first: `count` per side (default 2, max 10). Same filters as the list, so it stays within e.g. a search or a character |
| GET | `/api/images/{id}/file` | The file itself; `size=original` (default), `medium` or `thumbnail`; `download=true` to save it under its original name; `format=avif\|webp\|original` to override the format negotiation (see [Image formats](#image-formats-webp-avif-heic)) |
| POST | `/api/images` | Upload (`multipart/form-data`: `file`, `name`, `description`, `artist`, `characterIds`, `tags`; `characterIds` and `tags` as repeated fields or comma-separated) |
| POST | `/api/images/bulk` | **Start bulk upload**: zip file with images, processed in the background (see below) |
| GET | `/api/images/bulk/limits` | Upload limits in bytes (largest zip, most files, largest total, largest image); the upload dialog checks a file against them before sending it |
| GET | `/api/images/bulk/{id}` | Progress of a bulk upload |
| DELETE | `/api/images/bulk/{id}` | Cancel bulk upload (anything already added is kept) |
| PUT | `/api/images/{id}` | Update metadata (JSON: `name`, `description`, `artist`, `characterIds`, `tags`; replaces everything, so omitted `characterIds`/`tags` means none) |
| PUT | `/api/images/{id}/file` | Replace file (`multipart/form-data`: `file`) |
| PUT | `/api/images/{id}/favorite` | Mark as favorite |
| DELETE | `/api/images/{id}/favorite` | Unmark as favorite |
| DELETE | `/api/images/{id}` | Delete (metadata, original and thumbnails) |

**Files:**

- Allowed types: JPEG, PNG, GIF and WebP, max 10 MB and max 60 megapixels. HEIC/HEIF (iPhone photos) too, when the server has a HEIC decoder (see [Image formats](#image-formats-webp-avif-heic)).
- The type is determined from the file's content, not its extension.
- Thumbnails are JPEG. For transparent images they are PNG, so the transparency is preserved. When an encoder is available, WebP and AVIF versions are stored next to them.

**Download:** `GET /api/images/{id}/file?download=true` returns the same file with `Content-Disposition: attachment; filename="<originalFilename>"; filename*=UTF-8''<percent-encoded name>` ([RFC 6266](https://www.rfc-editor.org/rfc/rfc6266)), so the browser saves it instead of showing it. Without an original file name it is `<name>.<ext>` (e.g. `Sea view.png`). Without `download` the file is `inline`, as before. Public, like every GET.

**Bulk upload (zip):** send a zip as `file` to `POST /api/images/bulk`.

1. **Validation:** the server checks the zip immediately: is it a valid zip, does it contain files, do the characters exist. Errors return a `400` right away.
2. **Start:** it then responds with **`202 Accepted`** and a job (`id`, `status`, `total`), and processes the images **in the background**.
3. **Tracking:** poll the progress with `GET /api/images/bulk/{id}` until `status` is `COMPLETED`, `CANCELLED` or `FAILED`. You get `processed`/`total`, the current file (`currentFile`), the counts (`created`, `duplicates`, `skipped`, `failed`) and in `problems` every file that was not added, with the reason.
4. **Cancelling:** with `DELETE /api/images/bulk/{id}`. The server stops after the current file; anything already added is kept.

- **Optional fields:** `characterIds`, `artist`, `description` and `tags` apply to all images. The name comes from the file name (`beach_sunset.jpg` becomes "beach sunset").
- **Processing:** each image is processed and saved separately, just like a single upload. Folders are allowed; `__MACOSX`, `.DS_Store` and other non-images are skipped.
- **Queue:** 2 zips are processed at the same time; the rest wait in a queue of at most 10 (after that `503`).
- **After a restart:** the progress is kept in the server's memory and is lost after a restart. Images that were already processed remain.
- **Limits:** max 10 GB per zip, max 10 MB per image, max 5000 files and max 20 GB uncompressed in total (against "zip bombs"). See [Configuration](#configuration). The upload dialog refuses a zip above the limit before sending it: a server that stops reading a large upload halfway only shows up as "unreachable" in the browser. While a zip is uploaded the server needs about twice its size in free disk space (the upload plus its own copy).

**Duplicates:** an upload identical to an existing image returns `409` with `existingImageId`. To save it anyway, add `?allowDuplicate=true`.

**GPS removal:**

- For JPEG only the location is removed. Camera, date and orientation are kept, and the pixels are not recompressed.
- For PNG and WebP with a location, the entire EXIF/XMP block is removed.

### Image formats (WebP, AVIF, HEIC)

Java cannot write WebP/AVIF or read HEIC by itself, so the server uses command line tools for these. **Every format is optional and detected at startup**; the log shows what was found:

```
INFO ... ImageCodecs : Image formats - WebP encoder: cwebp (bundled with scrimage-webp); AVIF encoder: sips (macOS); HEIC decoder: sips (macOS)
```

| Format | Used for | Tool (first one found wins) | Install |
|---|---|---|---|
| WebP | thumbnail + medium | `cwebp` on the `PATH`, otherwise the cwebp **bundled** in the `scrimage-webp` jar (macOS arm64/x86-64, Linux x86-64/aarch64 with glibc, Windows) | nothing needed; optional `brew install webp` / `apt install webp` |
| AVIF | thumbnail + medium | `avifenc` (libavif) on the `PATH`, otherwise `sips` on macOS 13+ | `brew install libavif` / `apt install libavif-bin` |
| HEIC (input) | uploads, also inside zips | `heif-dec` or `heif-convert` (libheif) on the `PATH`, otherwise `sips` on macOS | `brew install libheif` / `apt install libheif-examples` |

Besides the `PATH`, `/opt/homebrew/bin` and `/usr/local/bin` are searched (an app started from IntelliJ often lacks Homebrew's `PATH`). Each encoder is checked with a tiny test encode at startup; one that does not work on the system is not used. GET `/actuator/info` shows the result (`"imageFormats": {"webp": true, "avif": true, "heic": true}`).

**A missing tool never breaks anything:** that format is simply not produced (or, for HEIC, not accepted); if an encoder fails for one image, a warning is logged and the upload still succeeds with the JPEG/PNG versions.

**Content negotiation** (`size=thumbnail` and `size=medium`): browsers send an `Accept` header for images, e.g. `image/avif,image/webp,image/apng,*/*;q=0.8`. The server serves:

1. AVIF if `image/avif` is in `Accept` and the AVIF version exists,
2. otherwise WebP if `image/webp` is in `Accept` and the WebP version exists,
3. otherwise the regular JPEG/PNG.

Only explicitly named types count (`*/*` or `image/*` gets JPEG/PNG; `q=0` refuses a type). These responses carry `Vary: Accept`, and the long-lived caching with `?v=...` keeps working. The URLs in the API (`thumbnailUrl`, `mediumUrl`) are unchanged, so `<img src>` gets the smallest format automatically. The original (`size=original`) is always served as stored.

**`format=avif|webp|original`** overrides the negotiation (no `Vary: Accept` then). If the requested version does not exist, the regular JPEG/PNG is served instead of a 404, so the URL always shows an image. Any other value is a `400`.

```bash
curl -H 'Accept: image/avif,image/webp,*/*' -o thumb.avif 'http://localhost:8080/api/images/<id>/file?size=thumbnail'
curl -o medium.webp 'http://localhost:8080/api/images/<id>/file?size=medium&format=webp'
curl -OJ 'http://localhost:8080/api/images/<id>/file?download=true'   # saves under the original name
```

**Existing images:** at startup the server creates the missing WebP/AVIF versions in the background (one image at a time, progress in the log); until then the JPEG/PNG is served. Images where this fails are tried again at the next start. Installing an encoder later (e.g. `apt install libavif-bin` on a Linux server) and restarting is enough to get the new format for all images.

**HEIC uploads:** a HEIC/HEIF file (recognized by its `ftyp` brand: `heic`, `heix`, `mif1`, `msf1`, ...) is converted to a **full-size JPEG**, which is stored as the original; the HEIC itself is **not kept**. Reasons: browsers cannot show HEIC, and the location cannot be removed from a HEIC file with the libraries used, while the app promises that GPS data is removed. The JPEG keeps the EXIF data (date taken, camera, orientation) but not the location, exactly like an uploaded JPEG. So for a HEIC upload: `contentType` is `image/jpeg`, `url` shows the JPEG, `originalFilename` stays `IMG_1234.HEIC`, and `download=true` saves it as `IMG_1234.jpg`. Duplicate detection uses the hash of the uploaded HEIC. Without a decoder the upload fails with `400` "HEIC images are not supported on this server (install libheif)" (in a zip: that file is reported as failed).

### Monitoring (Spring Boot Actuator)

| Method | Path | Access | Description |
|---|---|---|---|
| GET | `/actuator/health` | everyone | `{"status":"UP"}` (`503` with `DOWN` when something is wrong). Administrators also get the components with details: `db`, `diskSpace`, `imageStorage` (storage folder exists and is writable, number of stored files, free space), `ping`, `ssl` |
| GET | `/actuator/info` | everyone | App name, build (version from the pom, build time), Java version, available image formats |
| GET | `/actuator/metrics` | admin | Names of all metrics |
| GET | `/actuator/metrics/{name}` | admin | One metric, e.g. `images.count`, `images.uploaded?tag=source:bulk` |
| GET | `/actuator/prometheus` | admin | All metrics in Prometheus format |

Only these endpoints are exposed: `env`, `beans`, `heapdump`, etc. return `401` (anonymous) or `404` (administrator). Not logged in → `401`, logged in without the admin role → `403` (Problem Details, like the rest of the API).

Custom metrics:

| Metric | Type | Meaning |
|---|---|---|
| `images.uploaded` | counter, tag `source=single\|bulk` | Images created (single upload or zip) |
| `images.deleted` | counter | Images deleted |
| `images.count` | gauge | Total number of images in the database |
| `images.processing` | timer, tag `operation=upload\|replace\|reprocess\|variants` | Time to analyze an image and create its versions (including WebP/AVIF) |

```json
// GET /actuator/health (anonymous)
{"status":"UP"}

// GET /actuator/health (admin, shortened)
{"status":"UP","components":{
  "db":{"status":"UP","details":{"database":"MySQL","validationQuery":"isValid()"}},
  "diskSpace":{"status":"UP","details":{"total":1995165736960,"free":1815052267520,"threshold":10485760,"exists":true}},
  "imageStorage":{"status":"UP","details":{"location":"/.../storage/images","files":791,"freeBytes":1815052267520}},
  "ping":{"status":"UP"}}}

// GET /actuator/info
{"app":{"name":"image-server","description":"REST service for storing and serving images"},
 "build":{"artifact":"image-server","name":"image-server","version":"0.0.1-SNAPSHOT","group":"com.example","time":"2026-11-25T00:37:24.352Z"},
 "java":{"version":"25.0.5","vendor":{"name":"Azul Systems, Inc."},"runtime":{...},"jvm":{...}},
 "imageFormats":{"webp":true,"avif":true,"heic":true}}

// GET /actuator/metrics/images.count (admin)
{"name":"images.count","description":"Total number of images","measurements":[{"statistic":"VALUE","value":113.0}],"availableTags":[]}
```

### Characters

| Method | Path | Description |
|---|---|---|
| GET | `/api/characters` | List: `search` (name **or** alias contains, case-insensitive), `page`, `size`, `sort` (`name` (default `name,asc`) or `createdAt`) |
| GET | `/api/characters/{id}` | A single character |
| GET | `/api/characters/{id}/images` | Images showing this character (same options as `/api/images`) |
| POST | `/api/characters` | Create (JSON, see below); `201` with `Location` |
| PUT | `/api/characters/{id}` | Update (replaces everything) |
| DELETE | `/api/characters/{id}` | Delete (`204`); the images stay, only the links are removed |

```json
// POST /api/characters
{ "name": "Bruce Wayne", "description": "Lives in Gotham", "aliases": ["Batman", "The Dark Knight"], "profileImageId": "019a8f3e-7c2b-7d41-9a3e-5b6c7d8e9f01" }

// response
{
  "id": "019a8f40-1b2c-7d3e-8f40-5a6b7c8d9e0f",
  "name": "Bruce Wayne",
  "description": "Lives in Gotham",
  "aliases": ["Batman", "The Dark Knight"],
  "profileImage": {
    "id": "019a8f3e-7c2b-7d41-9a3e-5b6c7d8e9f01", "name": "Portrait",
    "thumbnailUrl": "http://localhost:8080/api/images/019a8f3e-.../file?size=thumbnail&v=575dffd8",
    "mediumUrl": "http://localhost:8080/api/images/019a8f3e-.../file?size=medium&v=575dffd8",
    "width": 3024, "height": 4032, "dominantColor": "#5a4b3c", "blurhash": "LKFHDROvOl%32zxCG@I]Yyo]-zx?"
  },
  "imageCount": 0,
  "createdAt": "2026-11-27T21:00:00Z", "updatedAt": "2026-11-27T21:00:00Z"
}
```

- `name` is required (max 100), `description` max 2000. `profileImageId` must be an existing image (otherwise `400`); `null`/omitted = no profile image.
- A name that already exists (case-insensitive) gives `409`: `A character named 'x' already exists`.

### Home page

| Method | Path | Description |
|---|---|---|
| GET | `/api/home` | The images of all home page slots |
| PUT | `/api/home/slots/{slot}` | Choose the image of a slot (`intro` or `featured`); JSON `{ "imageId": "<uuid>" }`, `null` clears it. Returns the same body as `GET /api/home` |

```json
// GET /api/home: every slot is always present, null when empty
{ "slots": { "intro": { "id": "019a8f3e-...", "name": "Sunset", "characters": [], "thumbnailUrl": "...", "...": "..." }, "featured": null } }
```

- The value of a slot is a full image (same shape as `GET /api/images/{id}`), so the client can use `blurhash`, `width`/`height`, etc.
- Unknown slot: `404` (`Unknown home slot 'x'. Allowed: intro, featured`); unknown image: `400`.
- Deleting an image empties every slot that showed it.

### Tags

| Method | Path | Description |
|---|---|---|
| GET | `/api/tags` | Tags with image count, most used first (`search`, `limit`), handy for autocomplete |

### Visitor statistics (admin dashboard)

The web client reports every page view and every image opened in the viewer; administrators see
the results on the **Dashboard** page (`/dashboard`, only in the menu for administrators).

| Method | Path | Description |
|---|---|---|
| POST | `/api/visits` | Record a visit: `{"type":"PAGE","path":"/gallery","referrer":"..."}` or `{"type":"IMAGE","path":"/gallery","imageId":"..."}`. Public (CSRF token required), always `204` |
| GET | `/api/analytics` | Statistics per period (`from`, `to` as `YYYY-MM-DD`, default the last 30 days, at most 366): totals, every day, top pages and images, referrers, browsers, operating systems, devices. **Administrators only** |

Privacy by design, so no cookie banner is needed:

- **No cookies, no IP addresses.** A visitor is a SHA-256 hash of IP address + browser + a random
  secret that only lives in memory and is replaced every day. Unique visitors are therefore counted
  per day, and nobody can be followed across days. (After a restart the secret is new too, so a
  visitor from earlier that day counts once more.)
- Only the path is stored (no query string), only the **host** of the referring site, and only
  coarse browser/OS/device categories (never the full User-Agent).
- **Not counted:** bots and HTTP tools, logged-in administrators, and visitors with Do Not Track or
  Global Privacy Control. At most `app.analytics.max-events-per-minute` per IP address.
- Visits are **deleted after 90 days** (every night at 03:30 and on startup).
- Behind a reverse proxy, set `server.forward-headers-strategy: native` (or `framework`) so the
  visitor's address is used instead of the proxy's.

### Comments

Anyone can comment on an image with a name (no account needed); comments are visible right away.
Administrators can delete any comment, and their own comments get an administrator badge.

| Method | Path | Description |
|---|---|---|
| GET | `/api/images/{id}/comments` | Comments on an image, oldest first (at most 500) |
| POST | `/api/images/{id}/comments` | `{"name":"Sam","text":"Nice!"}` → `201`. Public (CSRF token required). The name may be empty for an administrator (the username is used). Name at most 50, text at most 2000 characters |
| DELETE | `/api/comments/{id}` | Delete a comment, `204`. **Administrators only** |

Spam protection: per IP address at most `app.comments.max-per-minute` and `max-per-hour` comments
(`429` above that; administrators are not limited), and a hidden `website` field that only bots fill
in (such a comment is answered with `201` but not stored). Comments are deleted with their image.

### Searching, filtering and sorting (`GET /api/images` and `/api/images/random`)

| Parameter | Example | Meaning |
|---|---|---|
| `page` | `0` | Page number (starts at 0) |
| `size` | `24` | Items per page (default 20, max 100) |
| `search` | `sunset` | Name contains (case-insensitive) |
| `artist` | `gogh` | Artist contains |
| `camera` | `iphone` | Camera make or model contains (EXIF) |
| `characterId` | `019a8f3d-1e2f-7a40-8b1c-2d3e4f5a6b7c` | Images showing **any** of the given characters; repeatable (`characterId=a&characterId=b`) |
| `noCharacter` | `true` | Only images without any character |
| `tags` | `sea,evening` | Image has **all** given tags |
| `favorite` | `true` | Favorites only |
| `createdFrom` / `createdTo` | `2026-01-01` | Uploaded between these dates (inclusive) |
| `takenFrom` / `takenTo` | `2024-07-01` | Taken between these dates (EXIF, inclusive) |
| `sort` | `name,asc` | See below |

Sorting with `sort`:

- `name,asc`: A → Z
- `name,desc`: Z → A
- `createdAt,desc`: newest first (default)
- `takenAt,desc`: by date taken
- also: `createdAt,asc`, `artist,asc`, `updatedAt,desc`

Example:

```bash
curl "http://localhost:8080/api/images?tags=sea&takenFrom=2024-01-01&sort=takenAt,desc&size=12"
# images showing Ariel or Eric
curl "http://localhost:8080/api/images?characterId=019a8f3d-1e2f-7a40-8b1c-2d3e4f5a6b7c&characterId=019a8f3d-2a3b-7c4d-8e5f-6a7b8c9d0e1f"
```

`characters` is always present (sorted by name, possibly empty).

Response (abridged):

```json
{
  "content": [{
    "id": "019a8f3e-7c2b-7d41-9a3e-5b6c7d8e9f01",
    "name": "Sunset",
    "characters": [{ "id": "019a8f3d-1e2f-7a40-8b1c-2d3e4f5a6b7c", "name": "Ariel" }],
    "tags": ["evening", "sea"],
    "favorite": true,
    "url": "http://localhost:8080/api/images/019a8f3e-.../file?v=575dffd8",
    "mediumUrl": "http://localhost:8080/api/images/019a8f3e-.../file?size=medium&v=575dffd8",
    "thumbnailUrl": "http://localhost:8080/api/images/019a8f3e-.../file?size=thumbnail&v=575dffd8",
    "width": 4032, "height": 3024,
    "dominantColor": "#84acf0",
    "blurhash": "LKFHDROvOl%32zxCG@I]Yyo]-zx?",
    "takenAt": "2024-07-14T21:35:10",
    "cameraMake": "Apple", "cameraModel": "iPhone 15"
  }],
  "page": 0, "size": 12, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

`takenAt` is the camera's local time, without a time zone; EXIF does not store a time zone. `createdAt` and `updatedAt` are in UTC.

### Errors

All errors are [RFC 9457 Problem Details](https://www.rfc-editor.org/rfc/rfc9457) JSON:

```json
{ "status": 400, "title": "Validation failed", "detail": "One or more fields are invalid", "errors": { "name": "Name is required" } }
```

Status codes:

- `400`: invalid input, including an invalid UUID, an unknown `characterIds`/`profileImageId`/`imageId` in a request body, a corrupt image, an unknown `size`/`format`, or a HEIC upload on a server without a HEIC decoder
- `401`: not logged in, see [Authentication](#authentication)
- `403`: not an administrator, or missing CSRF token
- `404`: not found (also an unknown home slot)
- `409`: character name already exists, or the image already exists (with `existingImageId`)
- `413`: file too large (a single image over 10 MB, or a zip over 10 GB)

## Ready for the Vue 3 client

- **CORS** is open to the Vite dev server (`http://localhost:5173`). Configurable via `app.cors.allowed-origins` in `application.yml`.
- **Fast grids**: use `thumbnailUrl` in lists and `mediumUrl` on detail pages. The original (`url`) is only needed for downloading or zooming in.
- **Long caching is fine**: the `?v=` in the URLs only changes when the file is replaced. So the browser can cache the files for a year without showing stale images.
- **No layout shift**: with `width` and `height` you reserve the right space up front, for example with `aspect-ratio: width / height`. While loading, show `dominantColor` as the background, or a blurry preview from `blurhash` (npm package `blurhash`):
  ```js
  import { decode } from 'blurhash'
  const pixels = decode(image.blurhash, 32, 32)  // draw on a 32x32 <canvas>, scale with CSS
  ```
- **Fixed page structure** (`content`, `page`, `totalPages`, ...) for pagination in the UI.
- **OpenAPI spec** at `/v3/api-docs`: use it to generate a typed TypeScript client, for example:
  ```bash
  npx openapi-typescript http://localhost:8080/v3/api-docs -o src/api/schema.d.ts
  ```
- Uploading from Vue:
  ```js
  const form = new FormData()
  form.append('file', fileInput.files[0])
  form.append('name', 'My image')
  form.append('characterIds', hero.id)     // UUID; repeat the field for more characters
  form.append('characterIds', sidekick.id)
  form.append('tags', 'sea, evening')
  // requires an admin session + the X-XSRF-TOKEN header (see Authentication)
  const res = await fetch('/api/images', { method: 'POST', body: form, headers: { 'X-XSRF-TOKEN': xsrfToken } })
  if (res.status === 409) {
    const { existingImageId } = await res.json() // "this image already exists"
  }
  ```

## Configuration

| Setting (`application.yml`) | Default | Meaning |
|---|---|---|
| `app.images.thumbnail-size` | `400` | Longest side of the thumbnail (px) |
| `app.images.medium-size` | `1200` | Longest side of the medium-sized version (px) |
| `app.images.max-pixels` | `60000000` | Maximum number of pixels per upload |
| `app.images.max-file-size` | `10MB` | Maximum size per image (also inside a zip) |
| `app.images.formats.webp` | `true` | Store WebP versions (when an encoder is found) |
| `app.images.formats.avif` | `true` | Store AVIF versions (when an encoder is found) |
| `app.images.formats.heic` | `true` | Accept HEIC uploads (when a decoder is found) |
| `app.images.formats.webp-quality` | `80` | WebP quality (0-100) |
| `app.images.formats.avif-quality` | `60` | AVIF quality (0-100) |
| `app.images.formats.heic-jpeg-quality` | `92` | Quality of the JPEG that replaces an uploaded HEIC |
| `app.images.formats.tool-timeout` | `60s` | Maximum run time of one encoder/decoder call |
| `app.images.formats.extra-tool-paths` | `/opt/homebrew/bin,/usr/local/bin` | Folders searched for the tools besides the `PATH` |
| `spring.servlet.multipart.max-file-size` / `max-request-size` | `10GB` | Largest zip (and largest upload request) |
| `app.bulk.max-entries` | `5000` | Maximum number of files per zip |
| `app.bulk.max-total-uncompressed` | `20GB` | Maximum total size after extraction |
| `app.bulk.parallel-jobs` | `2` | Number of zips processed at the same time |
| `app.bulk.queue-capacity` | `10` | Maximum number of zips in the queue |
| `app.bulk.keep-finished-jobs` | `1h` | How long the result of an upload remains available |
| `app.storage.location` | `./storage/images` | Folder for the files |
| `app.security.admin.username` | `admin` (`APP_ADMIN_USERNAME`) | Username of the administrator |
| `app.security.admin.password` | _(empty)_ (`APP_ADMIN_PASSWORD`) | Password of the administrator; empty = generate once |
| `app.analytics.enabled` | `true` (`APP_ANALYTICS_ENABLED`) | Record visits (the dashboard keeps showing older data) |
| `app.analytics.retention` | `90d` | Visits older than this are deleted |
| `app.analytics.max-events-per-minute` | `120` | Per IP address; more are dropped |
| `app.analytics.time-zone` | _(server's time zone)_ | Time zone of the dashboard's days |
| `app.comments.max-per-minute` | `3` | Comments per IP address per minute |
| `app.comments.max-per-hour` | `20` | Comments per IP address per hour |
| `app.cors.allowed-origins` | `http://localhost:5173,...` | Allowed origins for the browser |
| `management.endpoints.web.exposure.include` | `health, info, metrics, prometheus` | Exposed actuator endpoints (nothing else) |
| `management.endpoint.health.show-details` | `when-authorized` (role `ADMIN`) | Health details only for administrators |

## Project structure (server)

```
server/src/main/java/com/example/imageserver/
├── character/   Character entity (aliases, profile image), repository, service, controller, DTOs
├── home/        Home page slots (intro, featured): entity, service, controller
├── image/       Image entity, search filters, service, controller, DTOs, backfill,
│                format negotiation (Accept / format=), custom metrics
├── tag/         Tag entity, repository, service, controller
├── analytics/   Visitor statistics: recording visits, anonymous visitor hash, dashboard API, retention
├── bulk/        Bulk upload: extract the zip and process each image
├── processing/  Image processing: thumbnails, EXIF, GPS removal, blurhash, type detection,
│                optional WebP/AVIF encoders and HEIC decoder (ImageCodecs, external tools)
├── storage/     Storing files on disk, imageStorage health indicator
├── auth/        Security configuration (incl. actuator access), login/logout endpoints, CSRF, error responses
├── user/        User entity, admin account created at startup
├── common/      Pagination, sort whitelist, error handling
└── config/      CORS, validation, OpenAPI
server/src/main/resources/db/migration/   Flyway SQL migrations
```

## Future extensions

- **Per-user favorites**: there is now one administrator; with more users, favorites could become per user.
- **The app itself in Docker** too, so `docker compose up` starts the server and the client as well as MySQL.
- **Albums**, a **trash bin** (soft delete), or **AI suggestions** for description and tags.
