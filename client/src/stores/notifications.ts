import { defineStore } from 'pinia'
import { ref } from 'vue'

interface Notification {
  text: string
  color: 'error' | 'success'
  timeout: number
}

/** Notifications at the bottom of the screen (shown by <v-snackbar-queue> in App.vue). */
export const useNotifications = defineStore('notifications', () => {
  const queue = ref<Notification[]>([])

  function error(text: string) {
    queue.value.push({ text, color: 'error', timeout: 5000 })
  }

  function success(text: string) {
    queue.value.push({ text, color: 'success', timeout: 3000 })
  }

  return { queue, error, success }
})
