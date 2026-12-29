import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '@/api/client'
import { useAuthStore } from './auth'
import { useToastStore } from './toast'

export type FavoriteToggleResult = 'added' | 'removed' | 'error' | 'need-login'

/**
 * 收藏按钮状态单一来源：ids 集合（登录后从后端 GET /api/favorites/ids 拉取全量 id，
 * 登出或 401 清空）。收藏列表本身走服务端分页（FavoritesView 调 favoritesPage），
 * store 只管「这本书收藏了没 + 共几本」，分页后第 2 页的书在首页也不会显示未收藏。
 * 状态只来自落库的收藏表，刷新页面后由 App.vue 重新拉取，不依赖 localStorage 假持久化。
 */
export const useFavoritesStore = defineStore('favorites', () => {
  const ids = ref<Set<string>>(new Set())
  const loading = ref(false)
  const count = computed(() => ids.value.size)
  const isFavorited = (bookId: string) => ids.value.has(bookId)

  function clear() {
    ids.value = new Set()
  }

  async function refresh() {
    if (!useAuthStore().isAuthenticated) {
      clear()
      return
    }
    loading.value = true
    try {
      ids.value = new Set(await api.favoriteIds())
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
      await api.addFavorite(bookId)
      ids.value = new Set(ids.value).add(bookId)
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
      const next = new Set(ids.value)
      next.delete(bookId)
      ids.value = next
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

  return { ids, loading, count, isFavorited, clear, refresh, add, remove, toggle }
})
