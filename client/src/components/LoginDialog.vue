<script setup lang="ts">
import { mdiEyeOffOutline, mdiEyeOutline } from '@mdi/js'
import { ref, watch } from 'vue'

import { useAuth } from '@/stores/auth'
import { useNotifications } from '@/stores/notifications'

/** Login for administrators (everyone else can browse without logging in). */
const open = defineModel<boolean>({ required: true })

const auth = useAuth()
const notifications = useNotifications()

const username = ref('')
const password = ref('')
const showPassword = ref(false)
const loading = ref(false)
const error = ref<string | null>(null)

// Start clean every time (the username is kept for convenience)
watch(open, (isOpen) => {
  if (isOpen) {
    password.value = ''
    showPassword.value = false
    error.value = null
  }
})

async function submit() {
  if (loading.value) return
  if (!username.value.trim() || !password.value) {
    error.value = 'Enter your username and password.'
    return
  }
  loading.value = true
  error.value = null
  try {
    await auth.login(username.value.trim(), password.value)
    open.value = false
    password.value = ''
    notifications.success(`Logged in as ${auth.username ?? username.value.trim()}`)
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <v-dialog v-model="open" max-width="420" :persistent="loading">
    <v-card title="Log in">
      <form novalidate @submit.prevent="submit">
        <v-card-text class="fields">
          <p class="hint">Only administrators need to log in; everyone can browse the images.</p>
          <v-text-field
            v-model="username"
            label="Username"
            name="username"
            autocomplete="username"
            autocapitalize="none"
            spellcheck="false"
            autofocus
            :disabled="loading"
          />
          <v-text-field
            v-model="password"
            label="Password"
            name="password"
            :type="showPassword ? 'text' : 'password'"
            autocomplete="current-password"
            :disabled="loading"
          >
            <template #append-inner>
              <v-btn
                :icon="showPassword ? mdiEyeOffOutline : mdiEyeOutline"
                :aria-label="showPassword ? 'Hide password' : 'Show password'"
                :aria-pressed="showPassword"
                variant="text"
                size="small"
                density="comfortable"
                @click="showPassword = !showPassword"
              />
            </template>
          </v-text-field>
          <v-alert v-if="error" type="error" variant="tonal" density="compact" :text="error" />
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" :disabled="loading" @click="open = false">Cancel</v-btn>
          <v-btn type="submit" color="primary" variant="flat" :loading="loading">Log in</v-btn>
        </v-card-actions>
      </form>
    </v-card>
  </v-dialog>
</template>

<style scoped>
.fields {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.hint {
  margin: 0;
  font-size: 0.85rem;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}
</style>
