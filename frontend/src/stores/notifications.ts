import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { api } from '@/api/client'
import { useAuthStore } from './auth'

/**
 * 导航铃铛未读数单一来源。
 * 刷新策略（轻量、无定时轮询）：仅在登录/令牌变化、路由 path 切换（不含首页筛选 query 抖动）及
 * 通知页手动操作时拉取一次 /api/notifications/unread-count；并发请求合并为同一个在途 Promise，
 * 登出或 401 立即清零，不做 setInterval 高频轮询。
 */
export const useNotificationsStore = defineStore('notifications', () => {
  const unreadCount = ref(0)
  const refreshing = ref(false)
  let inflight: Promise<void> | null = null

  /** 徽标文本：0 不显示（空串），>99 显示 99+。 */
  const badgeText = computed(() => {
    if (unreadCount.value <= 0) return ''
    return unreadCount.value > 99 ? '99+' : String(unreadCount.value)
  })

  function setCount(value: number) {
    unreadCount.value = Number.isFinite(value) && value > 0 ? Math.floor(value) : 0
  }

  function clear() {
    unreadCount.value = 0
  }

  function refreshUnreadCount(): Promise<void> {
    if (!useAuthStore().isAuthenticated) {
      clear()
      return Promise.resolve()
    }
    if (inflight) return inflight
    refreshing.value = true
    const task = api.notificationUnreadCount()
      .then((res) => setCount(Number(res?.count ?? 0)))
      .catch(() => {
        // 非阻塞：刷新失败保留当前显示值，不打断导航；401 由统一 unauthorized 事件清理登录态。
      })
      .finally(() => {
        refreshing.value = false
        inflight = null
      })
    inflight = task
    return task
  }

  return { unreadCount, refreshing, badgeText, setCount, clear, refreshUnreadCount }
})
