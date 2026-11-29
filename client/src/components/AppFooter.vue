<script setup lang="ts">
import { mdiButterfly } from '@mdi/js'
import { useQuery } from '@tanstack/vue-query'
import { computed } from 'vue'

/**
 * Footer on every page: copyright, links to external websites, a link to the API docs (Swagger UI)
 * and a small indicator whether the server is reachable.
 */
const year = new Date().getFullYear()

/** The X logo (24×24 SVG path, like the @mdi/js icons); Material Design Icons only has the old bird */
const iconX =
  'M18.901 1.153h3.68l-8.04 9.19L24 22.846h-7.406l-5.8-7.584-6.638 7.584H.474l8.6-9.83L0 1.154h7.594l5.243 6.932ZM17.61 20.644h2.039L6.486 3.24H4.298Z'

/** External websites: open in a new tab */
const links = [
  { href: 'https://x.com/', label: 'X (Twitter)', icon: iconX },
  { href: 'https://bsky.app/', label: 'Bluesky', icon: mdiButterfly },
]

/** true = UP; false = DOWN (Spring answers 503 with {"status":"DOWN"}); throws when unreachable */
async function fetchHealth({ signal }: { signal: AbortSignal }): Promise<boolean> {
  const response = await fetch('/actuator/health', {
    signal,
    headers: { Accept: 'application/json' },
  })
  const body = (await response.json().catch(() => null)) as { status?: string } | null
  return response.ok && body?.status === 'UP'
}

// Checked every 60 s; TanStack Query skips the interval while the tab is hidden
// (refetchIntervalInBackground is false) and checks again when you come back to it.
const health = useQuery({
  queryKey: ['health'],
  queryFn: fetchHealth,
  refetchInterval: 60_000,
  refetchOnWindowFocus: true,
  retry: false,
  staleTime: 0,
})

const status = computed<'checking' | 'online' | 'offline'>(() => {
  if (health.isPending.value) return 'checking'
  return health.data.value === true && !health.isError.value ? 'online' : 'offline'
})

const statusText = computed(
  () =>
    ({
      checking: 'Checking server…',
      online: 'Server online',
      offline: 'Server offline',
    })[status.value],
)
</script>

<template>
  <footer class="app-footer">
    <div class="footer-inner">
      <p class="copyright">© {{ year }} Image Server</p>

      <nav class="links" aria-label="Footer">
        <template v-for="(link, i) in links" :key="link.href">
          <span v-if="i > 0" class="separator" aria-hidden="true">·</span>
          <a :href="link.href" target="_blank" rel="noopener noreferrer">
            <v-icon :icon="link.icon" size="16" />
            {{ link.label }}
          </a>
        </template>
      </nav>

      <div class="end">
        <a href="/swagger-ui.html" target="_blank" rel="noopener">API docs</a>
        <span class="status" :class="status" role="status">
          <span class="dot" aria-hidden="true" />
          {{ statusText }}
        </span>
      </div>
    </div>
  </footer>
</template>

<style scoped>
.app-footer {
  border-top: thin solid rgba(var(--v-border-color), var(--v-border-opacity));
  background: rgb(var(--v-theme-surface));
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
  font-size: 0.875rem;
}

/* same width and padding as the app bar and the page content */
.footer-inner {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
  gap: 0.75rem 1.5rem;
  max-width: var(--content-width);
  margin: 0 auto;
  padding: 1rem var(--content-padding);
}

.copyright {
  margin: 0;
}

.links {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

.end {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 1.25rem;
}

a {
  color: inherit;
  text-decoration: none;
}

.links a {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
}

a:hover,
a:focus-visible {
  color: rgb(var(--v-theme-primary));
  text-decoration: underline;
}

.status {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  white-space: nowrap;
}

.dot {
  width: 0.6rem;
  height: 0.6rem;
  border-radius: 50%;
  background: rgba(var(--v-theme-on-surface), var(--v-disabled-opacity));
}

.online .dot {
  background: rgb(var(--v-theme-success));
  box-shadow: 0 0 0 3px rgba(var(--v-theme-success), 0.2);
}

.offline .dot {
  background: rgb(var(--v-theme-error));
  box-shadow: 0 0 0 3px rgba(var(--v-theme-error), 0.2);
}

/* small screens: below each other, centred */
@media (max-width: 720px) {
  .footer-inner {
    grid-template-columns: 1fr;
    justify-items: center;
    text-align: center;
  }

  .end {
    justify-content: center;
    flex-wrap: wrap;
  }
}
</style>
