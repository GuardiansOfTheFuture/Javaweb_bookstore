<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useFavoritesStore } from '@/stores/favorites'
import { useToastStore } from '@/stores/toast'

const props = withDefaults(defineProps<{ bookId: string; bookName?: string; variant?: 'icon' | 'label' }>(), {
  variant: 'icon',
})

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const favorites = useFavoritesStore()
const toast = useToastStore()
// pending 以 store 互斥标记为准：同书多卡同步禁用，本书 aria-busy。
const busy = computed(() => favorites.togglingBookId === props.bookId)
const anyToggling = computed(() => favorites.togglingBookId !== null)

const active = computed(() => favorites.isFavorited(props.bookId))
const rootClass = computed(() => [
  'transition-all duration-200 active:scale-95 outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50 disabled:opacity-60 disabled:cursor-not-allowed',
  props.variant === 'icon'
    ? 'w-9 h-9 rounded-full backdrop-blur inline-flex items-center justify-center shadow-sm'
    : 'inline-flex items-center justify-center gap-2 rounded-md border px-5 py-2.5 text-sm font-medium tracking-wide',
  active.value
    ? 'text-ink border-accent-muted/50 bg-accent-soft'
    : props.variant === 'icon'
      ? 'text-muted bg-surface/90 hover:text-ink'
      : 'text-muted border-line/60 bg-transparent hover:text-accent-muted hover:border-accent-muted/50',
])

async function onClick() {
  if (!auth.isAuthenticated) {
    toast.show('请先登录后再收藏')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (anyToggling.value) return
  await favorites.toggle(props.bookId)
}
</script>

<template>
  <button
    type="button"
    :class="rootClass"
    :aria-pressed="active"
:aria-label="bookName ? (active ? `取消收藏《${bookName}》` : `收藏《${bookName}》`) : (active ? '取消收藏' : '加入收藏')"
:title="bookName ? (active ? `取消收藏《${bookName}》` : `收藏《${bookName}》`) : (active ? '取消收藏' : '加入收藏')"
    :disabled="anyToggling"
    :aria-busy="busy"
    @click="onClick"
  >
    <svg
      class="w-[18px] h-[18px] transition-transform duration-200"
      :class="active ? 'scale-110' : ''"
      viewBox="0 0 24 24"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linecap="round"
      stroke-linejoin="round"
      :fill="active ? 'currentColor' : 'none'"
      aria-hidden="true"
    >
      <path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z" />
    </svg>
    <span v-if="variant === 'label'">{{ active ? '已收藏' : '收藏' }}</span>
  </button>
</template>
