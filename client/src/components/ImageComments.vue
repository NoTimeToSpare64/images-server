<script setup lang="ts">
import { mdiDeleteOutline, mdiSend, mdiShieldAccountOutline } from '@mdi/js'
import { computed, ref, watch } from 'vue'

import type { Comment } from '@/api/client'
import { useAddComment, useComments, useDeleteComment } from '@/api/queries'
import { useAuth } from '@/stores/auth'

/**
 * Comments under an image (in the viewer's details panel). Anyone can comment with a name; the name
 * is remembered in this browser. Comments by an administrator get a badge, and administrators can
 * delete any comment. Follows the surrounding theme (the viewer wraps it in the dark theme).
 */
const props = defineProps<{ imageId: string }>()

const auth = useAuth()
const { data: comments, isPending, isError } = useComments(() => props.imageId)
const add = useAddComment()
const remove = useDeleteComment()

// ---------- form ----------
const NAME_KEY = 'image-server:comment-name'
function savedName() {
  try {
    return localStorage.getItem(NAME_KEY) ?? ''
  } catch {
    return ''
  }
}
const name = ref(savedName())
const text = ref('')
/** Spam trap: hidden from people, only bots fill it in */
const website = ref('')
const error = ref<string | null>(null)

// another image: start with an empty comment (the name stays)
watch(
  () => props.imageId,
  () => {
    text.value = ''
    error.value = null
  },
)

const nameRequired = computed(() => !auth.admin)
const canSend = computed(
  () => !!text.value.trim() && (!nameRequired.value || !!name.value.trim()) && !add.isPending.value,
)

async function send() {
  if (!canSend.value) return
  error.value = null
  try {
    await add.mutateAsync({
      imageId: props.imageId,
      body: { name: name.value, text: text.value, website: website.value },
    })
    text.value = ''
    try {
      if (name.value.trim()) localStorage.setItem(NAME_KEY, name.value.trim())
    } catch {
      // no storage: the name is just not remembered
    }
  } catch (e) {
    error.value = (e as Error).message
  }
}

/** Ctrl/Cmd + Enter sends; Enter alone is a new line */
function onTextKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
    event.preventDefault()
    void send()
  }
}

async function deleteComment(comment: Comment) {
  if (!window.confirm(`Delete the comment by ${comment.name}?`)) return
  try {
    await remove.mutateAsync(comment)
  } catch (e) {
    error.value = (e as Error).message
  }
}

const dateFormat = new Intl.DateTimeFormat('en-GB', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
})
</script>

<template>
  <section class="comments" aria-labelledby="comments-title">
    <h2 id="comments-title">
      Comments<span v-if="comments?.length" class="count"> ({{ comments.length }})</span>
    </h2>

    <p v-if="isPending" class="muted">Loading…</p>
    <p v-else-if="isError" class="muted">Comments could not be loaded.</p>
    <p v-else-if="!comments?.length" class="muted">No comments yet. Be the first!</p>
    <ol v-else class="list">
      <li v-for="c in comments" :key="c.id" class="comment">
        <div class="meta">
          <span class="author">{{ c.name }}</span>
          <v-icon
            v-if="c.admin"
            :icon="mdiShieldAccountOutline"
            size="14"
            class="badge"
            aria-label="Administrator"
            title="Administrator"
          />
          <button
            v-if="auth.admin"
            type="button"
            class="delete"
            :aria-label="`Delete the comment by ${c.name}`"
            title="Delete"
            @click="deleteComment(c)"
          >
            <v-icon :icon="mdiDeleteOutline" size="16" />
          </button>
        </div>
        <time :datetime="c.createdAt">{{ dateFormat.format(new Date(c.createdAt)) }}</time>
        <p class="text">{{ c.text }}</p>
      </li>
    </ol>

    <form class="form" @submit.prevent="send">
      <v-text-field
        v-model="name"
        :label="nameRequired ? 'Your name' : 'Name (optional)'"
        :placeholder="nameRequired ? undefined : (auth.username ?? undefined)"
        :persistent-placeholder="!nameRequired"
        maxlength="50"
        autocomplete="nickname"
        density="compact"
        variant="outlined"
        hide-details
      />
      <!-- spam trap: invisible to people and screen readers -->
      <input
        v-model="website"
        class="trap"
        type="text"
        name="website"
        tabindex="-1"
        autocomplete="off"
        aria-hidden="true"
      />
      <v-textarea
        v-model="text"
        label="Write a comment"
        maxlength="2000"
        rows="2"
        auto-grow
        max-rows="8"
        density="compact"
        variant="outlined"
        :counter="text.length > 1800 ? 2000 : undefined"
        :hide-details="text.length <= 1800"
        @keydown="onTextKeydown"
      />
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div class="actions">
        <span class="muted hint">Visible to everyone</span>
        <v-btn
          type="submit"
          class="send"
          color="primary"
          variant="flat"
          size="small"
          :prepend-icon="mdiSend"
          :loading="add.isPending.value"
          :disabled="!canSend"
        >
          Send
        </v-btn>
      </div>
    </form>
  </section>
</template>

<style scoped>
.comments {
  display: flex;
  flex-direction: column;
  gap: 0.6rem;
  padding-top: 0.8rem;
  border-top: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
}

h2 {
  margin: 0;
  font-size: 0.95rem;
  font-weight: 500;
}

.count,
.muted,
time {
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.muted {
  margin: 0;
}

.list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

/* every comment in its own box (the image page sets --comment-bg, --comment-text and --comment-border) */
.comment {
  padding: 0.6rem 0.8rem;
  border-radius: 5px;
  background: var(--comment-bg, transparent);
  color: var(--comment-text, inherit);
}

.meta {
  display: flex;
  align-items: center;
  gap: 0.4rem;
}

/* the name stands out; the date goes small below it */
.author {
  font-size: 1.75rem;
  font-weight: 800;
  line-height: 1.3;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.badge {
  color: rgb(var(--v-theme-primary));
}

.delete {
  all: unset;
  margin-inline-start: auto;
  display: grid;
  place-items: center;
  width: 1.6rem;
  height: 1.6rem;
  border-radius: 50%;
  cursor: pointer;
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity));
}

.delete:hover,
.delete:focus-visible {
  background: rgba(var(--v-theme-on-surface), 0.12);
  color: rgb(var(--v-theme-error));
}

time {
  display: block;
  font-size: 0.75rem;
}

.text {
  margin: 0.35rem 0 0;
  line-height: 1.45;
  white-space: pre-line;
  overflow-wrap: anywhere;
}

.form {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  margin-top: 0.25rem;
}

.trap {
  position: absolute;
  left: -10000px;
  width: 1px;
  height: 1px;
  opacity: 0;
}

.error {
  margin: 0;
  color: rgb(var(--v-theme-error));
}

.actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.hint {
  font-size: 0.75rem;
}
</style>
