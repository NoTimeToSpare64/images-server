<script setup lang="ts">
import {
  mdiAccountCircle,
  mdiAccountGroupOutline,
  mdiChartBar,
  mdiHomeOutline,
  mdiLogin,
  mdiLogout,
  mdiUpload,
  mdiViewDashboardOutline,
  mdiWeatherNight,
  mdiWeatherSunny,
} from '@mdi/js'
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { RouterLink, RouterView } from 'vue-router'
import { useTheme } from 'vuetify'

import AppFooter from '@/components/AppFooter.vue'
import { useAuth } from '@/stores/auth'
import { useBulkUpload } from '@/stores/bulkUpload'
import { useDisplayPrefs } from '@/stores/displayPrefs'
import { useNotifications } from '@/stores/notifications'

// Dialogs are only downloaded the first time they are opened (smaller first load).
// The upload state lives in the bulkUpload store, so the progress button in the
// app bar works without the dialog being loaded.
const LoginDialog = defineAsyncComponent(() => import('@/components/LoginDialog.vue'))
const UploadDialog = defineAsyncComponent(() => import('@/components/UploadDialog.vue'))

const notifications = useNotifications()
const auth = useAuth()
const upload = useBulkUpload()
const prefs = useDisplayPrefs()

const loginOpen = ref(false)
/** Once opened, a dialog stays mounted (keeps its closing animation and form state) */
const loginUsed = ref(false)
const uploadUsed = ref(false)
watch(loginOpen, (open) => {
  if (open) loginUsed.value = true
})
watch(
  () => upload.dialogOpen,
  (open) => {
    if (open) uploadUsed.value = true
  },
  { immediate: true },
)

const theme = useTheme()
watch(
  () => prefs.theme,
  (name) => theme.change(name),
  { immediate: true },
)
function toggleTheme() {
  prefs.theme = prefs.theme === 'dark' ? 'light' : 'dark'
}

const navItems = computed(() => [
  { to: '/', label: 'Home', icon: mdiHomeOutline },
  { to: '/gallery', label: 'Gallery', icon: mdiViewDashboardOutline },
  { to: '/characters', label: 'Characters', icon: mdiAccountGroupOutline },
  // visitor statistics: administrators only
  ...(auth.admin ? [{ to: '/dashboard', label: 'Dashboard', icon: mdiChartBar }] : []),
])
</script>

<template>
  <v-app>
    <v-app-bar flat border="b" density="comfortable">
      <!-- same width as the page content below -->
      <div class="bar-inner">
        <RouterLink to="/" class="brand">
          <img src="/favicon.ico" alt="" class="brand-logo" width="32" height="32" />
          <span>Image Server</span>
        </RouterLink>
        <nav class="nav" aria-label="Main">
          <v-btn
            v-for="item in navItems"
            :key="item.to"
            :to="item.to"
            :prepend-icon="item.icon"
            :aria-label="item.label"
            variant="text"
            :exact="item.to === '/'"
            class="nav-link"
          >
            <span class="nav-label">{{ item.label }}</span>
          </v-btn>
        </nav>
        <v-spacer />
        <div class="actions">
          <!-- Uploading is for administrators only -->
          <template v-if="auth.admin">
            <!-- During an upload: progress; clicking reopens the dialog -->
            <v-btn
              v-if="upload.busy"
              color="primary"
              variant="tonal"
              :aria-label="`Upload in progress, ${upload.percent}%`"
              @click="upload.dialogOpen = true"
            >
              <template #prepend>
                <v-progress-circular
                  :model-value="upload.percent"
                  :indeterminate="upload.job?.status === 'QUEUED'"
                  size="18"
                  width="2"
                />
              </template>
              <template v-if="upload.phase === 'uploading'">Sending {{ upload.percent }}%</template>
              <template v-else-if="upload.job">
                {{ upload.job.processed }} / {{ upload.job.total }}
              </template>
            </v-btn>
            <v-btn
              v-else
              :prepend-icon="mdiUpload"
              class="upload"
              aria-label="Upload"
              color="primary"
              variant="tonal"
              @click="upload.dialogOpen = true"
            >
              <span class="upload-label">Upload</span>
            </v-btn>
          </template>

          <v-btn
            :icon="prefs.theme === 'dark' ? mdiWeatherSunny : mdiWeatherNight"
            :aria-label="prefs.theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'"
            :title="prefs.theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'"
            @click="toggleTheme"
          />

          <!-- Account: shown once we know who is logged in (no flicker of the login button) -->
          <template v-if="auth.loaded">
            <v-menu v-if="auth.authenticated" location="bottom end">
              <template #activator="{ props: menuProps }">
                <v-btn v-bind="menuProps" :icon="mdiAccountCircle" aria-label="Account" />
              </template>
              <v-list density="compact" min-width="200">
                <v-list-item :prepend-icon="mdiAccountCircle" :title="auth.username ?? ''">
                  <template #subtitle>{{ auth.admin ? 'Administrator' : 'Logged in' }}</template>
                </v-list-item>
                <v-divider class="my-1" />
                <v-list-item :prepend-icon="mdiLogout" title="Log out" @click="auth.logout()" />
              </v-list>
            </v-menu>
            <v-btn
              v-else
              :prepend-icon="mdiLogin"
              aria-label="Log in"
              variant="text"
              class="nav-link"
              @click="loginOpen = true"
            >
              <span class="nav-label">Log in</span>
            </v-btn>
          </template>
        </div>
      </div>
    </v-app-bar>

    <!-- v-main grows (flex: 1 0 auto), so the footer stays at the bottom on short pages -->
    <v-main>
      <div class="page">
        <RouterView />
      </div>
    </v-main>
    <AppFooter />

    <UploadDialog v-if="auth.admin && uploadUsed" />
    <LoginDialog v-if="loginUsed" v-model="loginOpen" />
    <!-- above the full-screen image viewer (z-index 3000) and its dialogs -->
    <v-snackbar-queue v-model="notifications.queue" location="bottom right" :z-index="3200" />
  </v-app>
</template>

<style scoped>
/* Header, page content and footer share one maximum width (--content-width in main.css) */
.bar-inner {
  display: flex;
  align-items: center;
  width: 100%;
  max-width: var(--content-width);
  margin: 0 auto;
  padding-inline: var(--content-padding);
}

.brand-logo {
  display: block;
  border-radius: 50%;
}

.brand {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  margin-inline-end: 1rem;
  font-family: var(--brand-font) !important;
  font-weight: 700;
  font-size: 1.6rem;
  color: inherit;
  text-decoration: none;
}

.nav {
  display: flex;
  gap: 0.25rem;
}

/* active page: green text with a subtle background */
.nav-link.v-btn--active {
  color: rgb(var(--v-theme-primary));
}

.actions {
  display: flex;
  align-items: center;
  gap: 0.25rem;
}

.page {
  max-width: var(--content-width);
  margin: 0 auto;
  padding: 1.5rem var(--content-padding) 3rem;
}

/* small screens: icons only, and no brand text */
@media (max-width: 720px) {
  .brand span {
    display: none;
  }

  .brand {
    margin-inline-end: 0.5rem;
  }

  .nav-link {
    min-width: 0;
    padding-inline: 0.6rem;
  }

  .nav-link :deep(.v-btn__prepend) {
    margin-inline-end: 0;
  }

  .nav-label,
  .upload-label {
    display: none;
  }

  /* upload: icon only, so the admin's extra Dashboard link still fits on a phone */
  .upload {
    min-width: 0;
    padding-inline: 0.6rem;
  }

  .upload :deep(.v-btn__prepend) {
    margin-inline-end: 0;
  }
}
</style>
