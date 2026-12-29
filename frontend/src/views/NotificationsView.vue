<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, formatDateTime, parseBookstoreDate } from '@/api/client'
import type { Notification } from '@/api/types'
import EmptyState from '@/components/EmptyState.vue'
import { useNotificationsStore } from '@/stores/notifications'
import { useToastStore } from '@/stores/toast'

const PAGE_SIZE = 10

const router = useRouter()
const toast = useToastStore()
const unreadStore = useNotificationsStore()

const items = ref<Notification[]>([])
const page = ref(1)
const totalPages = ref(0)
const totalElements = ref(0)
const unreadOnly = ref(false)
const loading = ref(false)
const markingAll = ref(false)
const openingId = ref<string | null>(null)

let requestSeq = 0

const pageNumbers = computed(() => {
  const total = totalPages.value
  if (total <= 5) return Array.from({ length: total }, (_, i) => i + 1)
  const start = Math.max(1, Math.min(page.value - 2, total - 4))
  return Array.from({ length: 5 }, (_, i) => start + i)
})

async function load() {
  const seq = ++requestSeq
  loading.value = true
  try {
    const res = await api.notifications({
      page: page.value,
      size: PAGE_SIZE,
      unreadOnly: unreadOnly.value,
    })
    if (seq !== requestSeq) return
    if (res.totalElements > 0 && res.items.length === 0 && page.value > res.totalPages) {
      page.value = Math.max(1, res.totalPages)
      await load()
      return
    }
    items.value = res.items
    totalElements.value = res.totalElements
    totalPages.value = res.totalPages
  } catch (e) {
    if (seq !== requestSeq) return
    toast.show(e instanceof Error ? e.message : '通知加载失败，请稍后重试', 'error')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function switchFilter(nextUnreadOnly: boolean) {
  if (unreadOnly.value === nextUnreadOnly) return
  unreadOnly.value = nextUnreadOnly
  page.value = 1
  void load()
}

function goPage(target: number) {
  if (loading.value || target < 1 || target > totalPages.value || target === page.value) return
  page.value = target
  void load()
}

/** 点击一条：先标记已读（幂等），优先跳关联订单详情，其次跳通知自带的站内 link（如到货通知跳图书详情）。 */
async function openNotification(n: Notification) {
  if (openingId.value) return
  openingId.value = n.id
  try {
    if (!n.isRead) {
      const updated = await api.markNotificationRead(n.id)
      items.value = items.value.map((row) => (row.id === n.id
        ? { ...row, isRead: true, readAt: updated.readAt }
        : row))
      void unreadStore.refreshUnreadCount()
    }
    if (n.relatedOrderId) {
      await router.push(`/orders/${encodeURIComponent(n.relatedOrderId)}`)
      return
    }
    if (n.link && n.link.startsWith('/')) {
      await router.push(n.link)
      return
    }
    // 无关联订单且无 link 时不跳转；若处于「未读」筛选，已读项已从筛选条件移除，重拉保持列表真实
    if (unreadOnly.value) await load()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '操作失败，请稍后重试', 'error')
  } finally {
    openingId.value = null
  }
}

async function markAllRead() {
  if (markingAll.value || unreadStore.unreadCount === 0) return
  markingAll.value = true
  try {
    const res = await api.markAllNotificationsRead()
    toast.show(res.marked > 0 ? `已将 ${res.marked} 条未读通知标记为已读` : '当前没有未读通知')
    await unreadStore.refreshUnreadCount()
    await load()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '全部已读操作失败，请稍后重试', 'error')
  } finally {
    markingAll.value = false
  }
}

function iconBadgeClass(type: string): string {
  switch (type) {
    case 'ORDER_CREATED': return 'bg-camel/20 text-ink'
    case 'ORDER_SHIPPED': return 'bg-mist text-secondary'
    case 'ORDER_COMPLETED': return 'bg-primary text-on-primary'
    case 'ORDER_CANCELLED': return 'bg-transparent text-muted border border-line'
    default: return 'bg-mist text-secondary'
  }
}

function relativeTime(value: string): string {
  const d = parseBookstoreDate(value)
  if (!d) return value || ''
  const diff = Date.now() - d.getTime()
  if (diff < 60 * 1000) return '刚刚'
  if (diff < 60 * 60 * 1000) return `${Math.max(1, Math.floor(diff / 60000))} 分钟前`
  if (diff < 24 * 60 * 60 * 1000) return `${Math.floor(diff / 3600000)} 小时前`
  if (diff < 7 * 24 * 60 * 60 * 1000) return `${Math.floor(diff / 86400000)} 天前`
  return formatDateTime(value)
}

onMounted(() => {
  void load()
  void unreadStore.refreshUnreadCount()
})
</script>

<template>
  <div>
    <p class="eyebrow">Notifications</p>
    <div class="flex flex-wrap items-end justify-between gap-3 mt-2">
      <div class="min-w-0">
        <h1 class="font-display text-3xl sm:text-4xl font-semibold">消息通知</h1>
        <p class="text-sm text-muted mt-3 leading-relaxed">
          订单提交、发货、确认收货或取消，以及订阅的缺货图书到货时都会在这里留下提醒；点击通知可查看对应订单或图书。
        </p>
      </div>
      <span class="text-xs text-muted shrink-0">未读 {{ unreadStore.unreadCount }} 条</span>
    </div>

    <div class="mt-6 flex flex-wrap items-center justify-between gap-3">
      <div class="flex flex-wrap items-center gap-2" role="tablist" aria-label="通知筛选">
        <button
          type="button"
          class="pill"
          :class="!unreadOnly ? 'pill-active' : ''"
          role="tab"
          :aria-selected="!unreadOnly"
          @click="switchFilter(false)"
        >全部</button>
        <button
          type="button"
          class="pill"
          :class="unreadOnly ? 'pill-active' : ''"
          role="tab"
          :aria-selected="unreadOnly"
          @click="switchFilter(true)"
        >未读{{ unreadStore.unreadCount > 0 ? `（${unreadStore.badgeText}）` : '' }}</button>
      </div>
      <button
        type="button"
        class="btn-ghost !px-4 !py-2 text-xs sm:text-sm"
        :disabled="markingAll || unreadStore.unreadCount === 0"
        :class="(markingAll || unreadStore.unreadCount === 0) ? 'opacity-50 cursor-not-allowed' : ''"
        @click="markAllRead"
      >{{ markingAll ? '处理中…' : '全部已读' }}</button>
    </div>

    <div v-if="loading && !items.length" class="mt-6 space-y-3">
      <div v-for="n in 4" :key="n" class="skeleton h-24 rounded-2xl"></div>
    </div>

    <EmptyState
      v-else-if="!items.length && unreadOnly"
      title="没有未读消息"
      description="未读通知都已处理完啦；切换到「全部」可以回看历史通知。"
      class="mt-6"
    >
      <button type="button" class="btn-primary" @click="switchFilter(false)">查看全部通知</button>
    </EmptyState>

    <EmptyState
      v-else-if="!items.length"
      title="还没有消息通知"
      description="在这里能看到订单进度提醒和订阅图书的到货提醒。去挑几本喜欢的书看看吧。"
      class="mt-6"
    >
      <RouterLink to="/" class="btn-primary">去逛逛书目</RouterLink>
    </EmptyState>

    <template v-else>
      <ul class="mt-6 space-y-3 animate-in">
        <li v-for="n in items" :key="n.id">
          <button
            type="button"
            class="w-full text-left card-surface p-4 sm:p-5 flex items-start gap-3 sm:gap-4 transition hover:border-accent-muted/50 disabled:opacity-70"
            :class="!n.isRead ? 'border-accent-muted/50 bg-canvas/50' : ''"
            :disabled="openingId === n.id"
            @click="openNotification(n)"
          >
            <span
              class="w-10 h-10 rounded-xl flex items-center justify-center shrink-0"
              :class="iconBadgeClass(n.type)"
            >
              <svg v-if="n.type === 'ORDER_CREATED'" class="w-5 h-5" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><path d="M9 4h6a1 1 0 0 1 1 1v1h2a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h2V5a1 1 0 0 1 1-1Z"/><path d="M9 6h6M9 12h6M9 16h4"/></svg>
              <svg v-else-if="n.type === 'ORDER_SHIPPED'" class="w-5 h-5" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><path d="M3 6h11v10H3zM14 9h4l3 3v4h-7z"/><circle cx="7" cy="18" r="2"/><circle cx="17" cy="18" r="2"/></svg>
              <svg v-else-if="n.type === 'ORDER_COMPLETED'" class="w-5 h-5" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="m8.5 12.5 2.5 2.5 4.5-5"/></svg>
              <svg v-else-if="n.type === 'ORDER_CANCELLED'" class="w-5 h-5" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="m9 9 6 6m0-6-6 6"/></svg>
              <svg v-else class="w-5 h-5" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.7 21a2 2 0 0 1-3.4 0"/></svg>
            </span>

            <div class="flex-1 min-w-0">
              <div class="flex flex-wrap items-center gap-2">
                <h2 class="text-sm sm:text-base break-words" :class="!n.isRead ? 'font-semibold text-ink' : 'font-medium text-ink/90'">{{ n.title }}</h2>
                <span v-if="!n.isRead" class="inline-flex items-center gap-1 text-[11px] text-accent-muted font-medium shrink-0">
                  <span class="w-1.5 h-1.5 rounded-full bg-accent-muted"></span>未读
                </span>
              </div>
              <p class="text-xs sm:text-sm text-muted mt-1.5 leading-relaxed break-words">{{ n.content }}</p>
              <p class="text-[11px] sm:text-xs text-muted mt-2" :title="formatDateTime(n.createdAt)">
                {{ relativeTime(n.createdAt) }}<span class="hidden sm:inline"> · {{ formatDateTime(n.createdAt) }}</span>
              </p>
            </div>

            <div class="shrink-0 flex flex-col items-end gap-1 self-center pl-1">
              <span v-if="n.relatedOrderId" class="text-xs text-accent-muted whitespace-nowrap">查看订单</span>
              <span v-else-if="n.link" class="text-xs text-accent-muted whitespace-nowrap">查看图书</span>
              <span class="text-muted text-xs" aria-hidden="true">›</span>
            </div>
          </button>
        </li>
      </ul>

      <div v-if="totalPages > 1" class="mt-8 flex flex-wrap items-center justify-between gap-4">
        <span class="text-xs text-muted">第 {{ page }} / {{ totalPages }} 页 · 共 {{ totalElements }} 条通知</span>
        <div class="flex flex-wrap items-center gap-2">
          <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="page <= 1 || loading" @click="goPage(page - 1)">上一页</button>
          <button
            v-for="p in pageNumbers"
            :key="p"
            type="button"
            class="w-8 h-8 rounded-md text-xs transition"
            :class="p === page ? 'bg-primary text-on-primary border border-primary' : 'border border-line text-muted hover:border-accent-muted hover:text-accent-muted'"
            @click="goPage(p)"
          >{{ p }}</button>
          <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="page >= totalPages || loading" @click="goPage(page + 1)">下一页</button>
        </div>
      </div>
    </template>
  </div>
</template>
