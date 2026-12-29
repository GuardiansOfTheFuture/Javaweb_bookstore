import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '@/api/client'

/**
 * 可试读图书 id 缓存：一次性拉取 /books/previewable-ids（一次请求，无前端 N+1），
 * 供首页/分类页/相关推荐书卡判断是否展示「可试读」标签。
 */
export const usePreviewStore = defineStore('preview', () => {
  const bookIds = ref<string[]>([])
  const loaded = ref(false)
  let inflight: Promise<void> | null = null

  const idSet = computed(() => new Set(bookIds.value))

  function hasPreview(bookId: string | null | undefined): boolean {
    if (!bookId) return false
    return idSet.value.has(bookId)
  }

  async function refresh(): Promise<void> {
    try {
      const ids = await api.previewableBookIds()
      bookIds.value = Array.isArray(ids) ? ids : []
    } catch {
      // 非核心标签：接口异常时静默降级为不显示「可试读」，绝不影响书目与价格展示。
    } finally {
      loaded.value = true
    }
  }

  function ensureLoaded(): Promise<void> {
    if (loaded.value) return Promise.resolve()
    if (!inflight) {
      inflight = refresh().finally(() => { inflight = null })
    }
    return inflight
  }

  return { bookIds, loaded, hasPreview, refresh, ensureLoaded }
})
