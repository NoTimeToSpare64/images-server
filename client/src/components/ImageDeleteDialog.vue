<script setup lang="ts">
import { ref, watch } from 'vue'

import type { Image } from '@/api/client'
import { useDeleteImage } from '@/api/queries'
import { useNotifications } from '@/stores/notifications'

/** Confirmation before deleting an image (administrators only). */
const props = defineProps<{
  image: Image | null
  /** z-index, so the dialog can be shown above the full-screen viewer */
  zIndex?: number
}>()
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ deleted: [image: Image] }>()

const notifications = useNotifications()
const remove = useDeleteImage()
const error = ref<string | null>(null)

watch(open, (isOpen) => {
  if (isOpen) error.value = null
})

async function confirm() {
  const image = props.image
  if (!image || remove.isPending.value) return
  error.value = null
  try {
    await remove.mutateAsync(image)
    open.value = false
    emit('deleted', image)
    notifications.success('Image deleted')
  } catch (e) {
    error.value = (e as Error).message
  }
}
</script>

<template>
  <v-dialog v-model="open" max-width="460" :persistent="remove.isPending.value" :z-index="zIndex">
    <v-card title="Delete image">
      <v-card-text>
        <p class="question">
          Delete “{{ image?.name }}”? This removes the image and its files permanently.
        </p>
        <v-alert
          v-if="error"
          class="mt-3"
          type="error"
          variant="tonal"
          density="compact"
          :text="error"
        />
      </v-card-text>
      <v-card-actions>
        <v-spacer />
        <v-btn variant="text" :disabled="remove.isPending.value" @click="open = false">
          Cancel
        </v-btn>
        <v-btn color="error" variant="flat" :loading="remove.isPending.value" @click="confirm">
          Delete
        </v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<style scoped>
.question {
  margin: 0;
  overflow-wrap: anywhere;
}
</style>
