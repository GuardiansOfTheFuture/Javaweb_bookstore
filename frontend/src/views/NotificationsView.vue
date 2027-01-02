<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, formatDateTime, parseBookstoreDate } from '@/api/client'
import type { Notification } from '@/api/types'
import EmptyState from '@/components/EmptyState.vue'
import PaginationBar from '@/components/PaginationBar.vue'
import { useNotificationsStore } from '@/stores/notifications'
import { useToastStore } from '@/stores/toast'

const PAGE_SIZE = 10

const route = useRoute()
const router = useRouter()
const toast = useToastStore()
const unreadStore = useNotificationsStore()

const items = ref<Notification[]>([])
const page = ref(1)
const totalPages = ref(0)
const totalElements = ref(0)
const unreadOnly = ref(false)
const keywordInput = ref('')
const appliedQ = ref('')
const loadedOnce = ref(false)
const loading = ref(false)
const loadError = ref('')
const markingAll = ref(false)
const openingId = ref<string | null>(null)

let requestSeq = 0

/** 搜索词/未读筛选/页码同步 URL query（q/unread/page），刷新可恢复、非法页码回退 1。 */
function applyQueryToState() {
  const q = typeof route.query.q === 'string' ? route.query.q.trim() : ''
  appliedQ.value = q
  keywordInput.value = q
  unreadOnly.value = route.query.unread === 'true' || route.query.unread === '1'
  const rawPage = typeof route.query.page === 'string' ? Number.parseInt(route.query.page, 10) : NaN
  page.value = Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1
}

function syncQuery() {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (key !== 'q' && key !== 'unread' && key !== 'page' && typeof value === 'string') query[key] = value
  }
  if (appliedQ.value) query.q = appliedQ.value
  if (unreadOnly.value) query.unread = 'true'
  if (page.value > 1) query.page = String(page.value)
  void router.replace({ path: route.path, query })
}

async function load() {
  const seq = ++requestSeq
  loading.value = true
  try {
    const res = await api.notifications({
      page: page.value,
      size: PAGE_SIZE,
      unreadOnly: unreadOnly.value,
      q: appliedQ.value || undefined,
    })
    if (seq !== requestSeq) return
    if (res.totalElements > 0 && res.items.length === 0 && page.value > res.totalPages) {
      page.value = Math.max(1, res.totalPages)
      syncQuery()
      await load()
      return
    }
    items.value = res.items
    totalElements.value = res.totalElements
    totalPages.value = res.totalPages
    loadedOnce.value = true
    loadError.value = ''
  } catch (e) {
    if (seq !== requestSeq) return
    // 失败保留旧列表/旧总数；常驻 loadError 明示（首载走整页错误态，刷新失败上方提示+重试，不只靠 toast）
    loadError.value = e instanceof Error ? e.message : '通知加载失败，请稍后重试'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function switchFilter(nextUnreadOnly: boolean) {
  if (unreadOnly.value === nextUnreadOnly) return
  unreadOnly.value = nextUnreadOnly
  page.value = 1
  syncQuery()
  void load()
}

/** 显式触发搜索（回车/点按钮，不逐键请求）：应用 q 并回第 1 页，可与未读筛选叠加。 */
function submitSearch() {
  if (loading.value) return
  appliedQ.value = keywordInput.value.trim()
  page.value = 1
  syncQuery()
  void load()
}

function clearSearch() {
  if (loading.value) return
  keywordInput.value = ''
  if (!appliedQ.value) return
  appliedQ.value = ''
  page.value = 1
  syncQuery()
  void load()
}

function goPage(target: number) {
  if (loading.value || target < 1 || target > totalPages.value || target === page.value) return
  page.value = target
  syncQuery()
  void load()
}

/** 点击一条：先标记已读（幂等），优先跳关联订单详情，其次跳通知自带的站内 link（如到货通知跳图书详情）。 */
async function openNotification(n: Notification) {
  if (openingId.value || markingAll.value) return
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
  if (markingAll.value || openingId.value || unreadStore.unreadCount === 0) return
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
    case 'ORDER_CREATED': return 'bg-accent-soft text-accent-muted'
    case 'ORDER_SHIPPED': return 'bg-mist text-secondary'
    case 'ORDER_COMPLETED': return 'bg-brand text-on-brand'
    case 'ORDER_CANCELLED': return 'bg-mist/40 text-muted'
    case 'PRICE_DROP': return 'bg-mist text-secondary'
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
  applyQueryToState()
  void load()
  void unreadStore.refreshUnreadCount()
})
</script>

<template>
  <div>
    <div class="flex flex-wrap items-end justify-between gap-3 mt-2">
      <div class="min-w-0">
        <h1 class="text-xl font-semibold">消息通知</h1>
        <p class="text-sm text-muted mt-3 leading-relaxed">
          订单提交、发货、确认收货或取消，订阅的缺货图书到货、收藏图书降价时也会在这里留下提醒；点击通知可查看对应订单或图书。
        </p>
      </div>
      <span class="text-xs text-muted shrink-0 tabular-nums" aria-live="polite">未读 {{ unreadStore.unreadCount }} 条</span>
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
      <form class="flex gap-2 flex-wrap" role="search" aria-label="搜索通知" @submit.prevent="submitSearch">
        <label for="notification-search-input" class="sr-only">搜索通知</label>
        <input
          id="notification-search-input"
          name="q"
          v-model="keywordInput"
          type="search"
          maxlength="100"
          enterkeyhint="search"
          autocomplete="off"
          class="input-field !w-52 sm:!w-64 !py-2 text-sm"
          placeholder="搜标题 / 正文 / 类型 / 订单号"
          aria-label="搜索通知"
        />
        <button type="submit" class="btn-primary !px-4 !py-2 text-xs shrink-0" :disabled="loading">搜索</button>
        <button
          v-if="keywordInput || appliedQ"
          type="button"
          class="btn-ghost !px-3 !py-2 text-xs shrink-0"
          :disabled="loading"
          @click="clearSearch"
        >清除</button>
      </form>
      <button
        type="button"
        class="btn-ghost !px-4 !py-2 text-xs sm:text-sm"
        :disabled="markingAll || openingId !== null || unreadStore.unreadCount === 0"
        :aria-busy="markingAll"
        :aria-label="`将 ${unreadStore.unreadCount} 条未读通知全部标为已读`"
        :class="(markingAll || openingId !== null || unreadStore.unreadCount === 0) ? 'opacity-50 cursor-not-allowed' : ''"
        @click="markAllRead"
      >{{ markingAll ? '处理中…' : '全部已读' }}</button>
    </div>

    <p v-if="loadedOnce && loadError" role="status" class="mt-6 text-xs text-muted leading-relaxed">
      通知列表刷新失败（{{ loadError }}），以下为上次加载的内容。
      <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="loading" @click="load">重新加载</button>
    </p>

    <div v-if="loading && !loadedOnce" class="mt-6 space-y-3" aria-busy="true"><span class="sr-only" role="status">通知加载中</span>
      <div v-for="n in 4" :key="n" class="skeleton h-24 rounded-2xl"></div>
    </div>

    <EmptyState
      v-else-if="!items.length && loadedOnce && appliedQ"
      title="没有匹配的通知"
      description="换个关键词再试，或清除搜索看全部通知。"
      class="mt-6"
    >
      <button type="button" class="btn-primary" @click="clearSearch">清除搜索</button>
    </EmptyState>

    <EmptyState
      v-else-if="!items.length && loadedOnce && unreadOnly"
      title="没有未读通知"
      description="未读通知都已处理完啦；切换到「全部」可以回看历史通知。"
      class="mt-6"
    >
      <button type="button" class="btn-primary" @click="switchFilter(false)">查看全部通知</button>
    </EmptyState>

    <EmptyState
      v-else-if="!items.length && loadedOnce"
      title="还没有通知"
      description="在这里能看到订单进度提醒和订阅图书的到货提醒。去挑几本喜欢的书看看吧。"
      class="mt-6"
    >
      <RouterLink to="/" class="btn-primary">去逛逛书目</RouterLink>
    </EmptyState>

    <EmptyState
      v-else-if="!items.length && !loading"
      title="通知加载失败"
      description="网络或服务暂时不可用，稍后再试一次。"
      class="mt-6"
    >
      <button type="button" class="btn-primary" @click="load">重新加载</button>
    </EmptyState>

    <template v-else>
      <ul class="mt-6 space-y-3">
        <li v-for="n in items" :key="n.id">
          <button
            type="button"
            class="w-full text-left card-surface p-4 sm:p-5 flex items-start gap-3 sm:gap-4 transition hover:border-accent-muted/50 disabled:opacity-70 outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
            :class="!n.isRead ? 'border-accent-muted/50 bg-canvas/50' : ''"
            :disabled="openingId !== null || markingAll"
            :aria-busy="openingId === n.id"
            :aria-label="`${n.isRead ? '已读' : '未读'}通知：${n.title}`"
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
              <svg v-else-if="n.type === 'PRICE_DROP'" class="w-5 h-5" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><path d="M12.6 3.6 21 12a2 2 0 0 1 0 2.8l-6.2 6.2a2 2 0 0 1-2.8 0L3.6 12.6A2 2 0 0 1 3 11.2V5a2 2 0 0 1 2-2h6.2a2 2 0 0 1 1.4.6Z"/><circle cx="7.5" cy="7.5" r="1.2"/></svg>
              <svg v-else class="w-5 h-5" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.7 21a2 2 0 0 1-3.4 0"/></svg>
            </span>

            <div class="flex-1 min-w-0">
              <div class="flex flex-wrap items-center gap-2">
                <h2 class="text-sm sm:text-base break-words" :class="!n.isRead ? 'font-semibold text-ink' : 'font-medium text-ink/90'">{{ n.title }}</h2>
                <span v-if="!n.isRead" class="inline-flex items-center gap-1 text-xs text-accent-muted font-medium shrink-0">
                  <span class="w-1.5 h-1.5 rounded-full bg-accent-muted"></span>未读
                </span>
              </div>
              <p class="text-xs sm:text-sm text-muted mt-1.5 leading-relaxed break-words">{{ n.content }}</p>
              <p class="text-xs text-muted mt-2 tabular-nums" :title="formatDateTime(n.createdAt)">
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

      <PaginationBar
        :page="page"
        :total-pages="totalPages"
        :total-elements="totalElements"
        unit="条通知"
        :disabled="loading"
        @change="goPage"
      />
      <p v-if="loadedOnce && totalPages <= 1" class="text-xs text-muted mt-6 tabular-nums" aria-live="polite">共 {{ totalElements }} 条通知</p>
    </template>
  </div>
</template>
