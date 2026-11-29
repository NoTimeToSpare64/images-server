<script setup lang="ts">
import { ref, watch } from 'vue'

import type { Character } from '@/api/client'
import { useDeleteCharacter } from '@/api/queries'
import { useNotifications } from '@/stores/notifications'

/** Confirmation before deleting a character (administrators only). */
const props = defineProps<{ character: Character | null }>()
const open = defineModel<boolean>({ required: true })

const notifications = useNotifications()
const remove = useDeleteCharacter()
const error = ref<string | null>(null)

watch(open, (isOpen) => {
  if (isOpen) error.value = null
})

async function confirm() {
  const character = props.character
  if (!character || remove.isPending.value) return
  error.value = null
  try {
    await remove.mutateAsync(character)
    open.value = false
    notifications.success(`“${character.name}” deleted`)
  } catch (e) {
    error.value = (e as Error).message
  }
}
</script>

<template>
  <v-dialog v-model="open" max-width="460" :persistent="remove.isPending.value">
    <v-card title="Delete character">
      <v-card-text>
        <p class="question">
          Delete “{{ character?.name }}”? The images stay; only the link is removed.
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
