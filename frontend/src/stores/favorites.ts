import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '@/api/client'
import type { Favorite } from '@/api/types'
import { useAuthStore } from './auth'
import { useToastStore } from './toast'

export type FavoriteToggleResult = 'added' | 'removed' | 'error' | 'need-login'

/**
 * 收藏状态单一来源：登录后从后端 GET /api/favorites 拉取，登出（或 401）清空。
 * 状态只来自落库的收藏表，刷新页面后由 App.vue 重新拉取，不依赖 localStorage 假持久化。
 * 卡片 / 详情 / 我的收藏三处都读写同一 store，状态天然一致。
 */
export const useFavoritesStore = defineStore('favorites', () => {
  const items = ref<Favorite[]>([])
  const loading = ref(false)
  const ids = computed(() => new Set(items.value.map((f) => f.book.id)))
  const count = computed(() => items.value.length)
  const isFavorited = (bookId: string) => ids.value.has(bookId)

  function clear() {
    items.value = []
  }

  async function refresh() {
    if (!useAuthStore().isAuthenticated) {
      clear()
      return
    }
    loading.value = true
    try {
      items.value = await api.favorites()
    } catch {
      // 非阻塞：失败时保留已有状态，不白屏；401 由统一 unauthorized 事件清理登录态。
    } finally {
      loading.value = false
    }
  }

  async function add(bookId: string): Promise<FavoriteToggleResult> {
    if (!useAuthStore().isAuthenticated) return 'need-login'
    const toast = useToastStore()
    try {
      const added = await api.addFavorite(bookId)
      if (isFavorited(bookId)) {
        items.value = items.value.map((f) => (f.book.id === bookId ? added : f))
      } else {
        items.value = [added, ...items.value]
      }
      toast.show('已加入收藏')
      return 'added'
    } catch (e) {
      toast.show(e instanceof Error ? e.message : '收藏失败，请稍后重试', 'error')
      return 'error'
    }
  }

  async function remove(bookId: string): Promise<FavoriteToggleResult> {
    if (!useAuthStore().isAuthenticated) return 'need-login'
    const toast = useToastStore()
    try {
      await api.removeFavorite(bookId)
      items.value = items.value.filter((f) => f.book.id !== bookId)
      toast.show('已取消收藏')
      return 'removed'
    } catch (e) {
      toast.show(e instanceof Error ? e.message : '取消收藏失败，请稍后重试', 'error')
      return 'error'
    }
  }

  async function toggle(bookId: string): Promise<FavoriteToggleResult> {
    if (!useAuthStore().isAuthenticated) return 'need-login'
    return isFavorited(bookId) ? remove(bookId) : add(bookId)
  }

  return { items, loading, count, isFavorited, clear, refresh, add, remove, toggle }
})
