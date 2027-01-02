<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  api,
  ApiError,
  buyAgainToastText,
  formatDateTime,
  formatPrice,
  ORDER_STATUS_LABELS,
  orderBadgeClass,
  orderEffectiveStatus,
  orderStatusLabel,
} from '@/api/client'
import type { BuyAgainResult, Order, OrderStatus } from '@/api/types'
import BuyAgainResultCard from '@/components/BuyAgainResultCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import PaginationBar from '@/components/PaginationBar.vue'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { useToastStore } from '@/stores/toast'

const PAGE_SIZE = 10
const STATUS_TABS: Array<{ key: OrderStatus | ''; label: string }> = [
  { key: '', label: '全部' },
  { key: 'PENDING', label: ORDER_STATUS_LABELS.PENDING },
  { key: 'SHIPPED', label: ORDER_STATUS_LABELS.SHIPPED },
  { key: 'COMPLETED', label: ORDER_STATUS_LABELS.COMPLETED },
  { key: 'CANCELLED', label: ORDER_STATUS_LABELS.CANCELLED },
]

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()
const cartStore = useCartStore()
const orders = ref<Order[]>([])
const loading = ref(false)
const loadedOnce = ref(false)
const loadFailed = ref(false)
const loadError = ref('')
const page = ref(1)
const totalElements = ref(0)
const totalPages = ref(0)
const statusFilter = ref<OrderStatus | ''>('')
const keywordInput = ref('')
const appliedQ = ref('')
const exporting = ref(false)
const buyingAgainOrderId = ref<string | null>(null)
const buyAgainResult = ref<BuyAgainResult | null>(null)
const buyAgainSourceId = ref('')

let requestSeq = 0

const hasFilter = computed(() => statusFilter.value !== '' || appliedQ.value !== '')

/** URL query 解析：非法 status/page 一律兜底回默认（全部/第 1 页），不崩、不把非法值发给后端。 */
function parseQuery() {
  const rawStatus = typeof route.query.status === 'string' ? route.query.status : ''
  const status: OrderStatus | '' =
    rawStatus === 'PENDING' || rawStatus === 'SHIPPED' || rawStatus === 'COMPLETED' || rawStatus === 'CANCELLED'
      ? rawStatus
      : ''
  const q = typeof route.query.q === 'string' ? route.query.q.trim() : ''
  const rawPage = typeof route.query.page === 'string' ? Number.parseInt(route.query.page, 10) : NaN
  return { status, q, page: Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1 }
}

function applyQueryToState() {
  const parsed = parseQuery()
  statusFilter.value = parsed.status
  appliedQ.value = parsed.q
  keywordInput.value = parsed.q
  page.value = parsed.page
}

/** 筛选状态同步 URL query（默认值省略），刷新或从订单详情返回不丢筛选。 */
function syncQuery() {
  const query: Record<string, string> = {}
  if (statusFilter.value) query.status = statusFilter.value
  if (appliedQ.value) query.q = appliedQ.value
  if (page.value > 1) query.page = String(page.value)
  void router.replace({ path: route.path, query })
}

async function load() {
  if (!auth.isAuthenticated) {
    orders.value = []
    totalElements.value = 0
    totalPages.value = 0
    loadedOnce.value = false
    return
  }
  const seq = ++requestSeq
  loading.value = true
  try {
    const res = await api.myOrders({
      page: page.value,
      size: PAGE_SIZE,
      status: statusFilter.value,
      q: appliedQ.value,
    })
    if (seq !== requestSeq) return
    // 页码超出总页数（如订单被取消后总数变少）：回退到最后一页重拉，不停在空页
    if (res.totalElements > 0 && res.items.length === 0 && page.value > res.totalPages) {
      page.value = Math.max(1, res.totalPages)
      syncQuery()
      await load()
      return
    }
    orders.value = res.items
    totalElements.value = res.totalElements
    totalPages.value = res.totalPages
    loadedOnce.value = true
    loadFailed.value = false
    loadError.value = ''
  } catch (e) {
    if (seq !== requestSeq) return
    // 失败保留旧列表不白屏；常驻 loadError 明示（首载走整页错误态，刷新失败上方提示+重试，不只靠 toast）
    loadFailed.value = true
    loadError.value = e instanceof Error ? e.message : '订单加载失败，请稍后重试'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function selectStatus(status: OrderStatus | '') {
  if (loading.value || statusFilter.value === status) return
  statusFilter.value = status
  page.value = 1
  syncQuery()
  void load()
}

/** 显式触发搜索（回车/点按钮，与首页搜索口径一致，不做逐键请求）：回第 1 页。 */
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

function clearFilters() {
  if (loading.value) return
  statusFilter.value = ''
  keywordInput.value = ''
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

/** 导出本人订单 CSV：按当前已应用的 status 筛选与搜索关键词，导出中禁用防重复点击。 */
async function exportOrders() {
  if (exporting.value) return
  exporting.value = true
  try {
    const res = await api.exportMyOrders({
      ...(statusFilter.value ? { status: statusFilter.value } : {}),
      ...(appliedQ.value ? { q: appliedQ.value } : {}),
    })
    const url = URL.createObjectURL(res.blob)
    const link = document.createElement('a')
    link.href = url
    link.download = res.filename || 'my-orders.csv'
    document.body.appendChild(link)
    link.click()
    link.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    toast.show(res.truncated ? '订单较多，仅导出前 5000 单，请缩小筛选范围' : '订单 CSV 导出完成')
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '订单导出失败，请稍后重试', 'error')
  } finally {
    exporting.value = false
  }
}

/** 一键复购：所有状态订单均可点；请求期间全部再次购买按钮禁用防连点，合并结果刷新 cart store 徽标。 */
async function buyAgain(order: Order) {
  if (buyingAgainOrderId.value !== null) return
  buyingAgainOrderId.value = order.id
  try {
    const result = await cartStore.buyAgain(order.id)
    buyAgainResult.value = result
    buyAgainSourceId.value = `再次购买 · 订单 ${order.id.slice(0, 14)}…`
    toast.show(buyAgainToastText(result), result.addedTotalQuantity > 0 ? 'success' : 'error')
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) {
      toast.show(e.message || '请先登录后再操作', 'error')
      router.push({ path: '/login', query: { redirect: route.fullPath } })
      return
    }
    toast.show(e instanceof Error ? e.message : '再次购买失败，请稍后重试', 'error')
  } finally {
    buyingAgainOrderId.value = null
  }
}

onMounted(() => {
  applyQueryToState()
  void load()
})
watch(() => auth.token, () => { void load() })
// 浏览器前进/后退等外部 query 变化时同步状态重拉；与当前状态一致（自家 syncQuery 触发）则跳过防循环
watch(
  () => route.query,
  () => {
    if (route.path !== '/orders') return
    const parsed = parseQuery()
    if (parsed.status === statusFilter.value && parsed.q === appliedQ.value && parsed.page === page.value) return
    applyQueryToState()
    void load()
  },
)
</script>

<template>
  <div>
    <h1 class="text-xl font-semibold mt-1">我的订单</h1>

    <EmptyState v-if="!auth.isAuthenticated" title="登录后查看订单" description="订单与个人信息仅对本人可见，请先登录。" class="mt-5">
      <RouterLink to="/login?redirect=/orders" class="btn-primary">去登录</RouterLink>
    </EmptyState>

    <template v-else>
      <!-- 状态筛选胶囊 + 关键词搜索：切换/搜索均回第 1 页，状态同步 URL query -->
      <div class="mt-5 flex flex-col gap-4">
        <div class="flex flex-wrap items-center gap-2">
          <button
            v-for="tab in STATUS_TABS"
            :key="tab.key || 'all'"
            type="button"
            :disabled="loading"
            class="pill whitespace-nowrap disabled:opacity-50 disabled:cursor-not-allowed"
            :class="statusFilter === tab.key ? 'pill-active' : ''"
            :aria-pressed="statusFilter === tab.key"
            @click="selectStatus(tab.key)"
          >{{ tab.label }}</button>
          <span v-if="loadedOnce" class="text-xs text-muted ml-1 tabular-nums" aria-live="polite">共 {{ totalElements }} 笔</span>
          <button
            type="button"
            :disabled="exporting"
            class="btn-ghost shrink-0 ml-auto disabled:opacity-50 disabled:cursor-not-allowed"
            @click="exportOrders"
          >{{ exporting ? '导出中…' : '导出 CSV' }}</button>
        </div>
        <form class="flex flex-col sm:flex-row gap-2.5 max-w-lg" role="search" aria-label="搜索我的订单" @submit.prevent="submitSearch">
          <label for="order-search-input" class="sr-only">搜索订单号或书名</label>
          <input
            id="order-search-input"
            name="q"
            v-model="keywordInput"
            type="search"
            maxlength="100"
            enterkeyhint="search"
            autocomplete="off"
            placeholder="搜索订单号或书名…"
            class="input-field flex-1 min-w-0"
          />
          <button type="submit" :disabled="loading" class="btn-primary !px-6 shrink-0">搜索</button>
          <button
            v-if="keywordInput || appliedQ"
            type="button"
            :disabled="loading"
            class="btn-ghost shrink-0"
            @click="clearSearch"
          >清除</button>
        </form>
      </div>

<p v-if="loadedOnce && loadError" role="status" class="mt-5 text-xs text-muted leading-relaxed">
        订单列表刷新失败（{{ loadError }}），以下为上次加载的内容。
        <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="loading" @click="load">重新加载</button>
      </p>

      <div v-if="loading && !loadedOnce" class="mt-5 space-y-4" aria-busy="true"><span class="sr-only" role="status">订单加载中</span>
        <div v-for="n in 3" :key="n" class="skeleton h-28 rounded-2xl"></div>
      </div>

      <EmptyState
        v-else-if="loadFailed && !loadedOnce"
        title="订单加载失败"
        description="网络或服务暂时不可用，请稍后重试。"
        class="mt-5"
      >
        <button type="button" class="btn-primary" @click="load">重新加载</button>
      </EmptyState>

      <EmptyState
        v-else-if="loadedOnce && totalElements === 0 && hasFilter"
        title="没有符合条件的订单"
        description="换个状态或关键词试试，或清除筛选查看全部订单。"
        class="mt-5"
      >
        <button type="button" class="btn-primary" @click="clearFilters">清除筛选</button>
      </EmptyState>

      <EmptyState v-else-if="loadedOnce && totalElements === 0" title="还没有订单" description="挑几本好书，下单后会在这里看到进度。" class="mt-5">
        <RouterLink to="/" class="btn-primary">去逛逛</RouterLink>
      </EmptyState>

      <template v-else-if="orders.length">
        <div class="mt-5 space-y-4">
          <!-- 卡片外层改为 div 避免按钮嵌套在 RouterLink 内触发跳转；订单信息与金额仍可点进详情 -->
          <div
            v-for="order in orders"
            :key="order.id"
            class="card-surface p-5 sm:p-6 flex flex-col sm:flex-row sm:items-center gap-4 hover:border-accent-muted/50 transition"
          >
            <RouterLink :to="`/orders/${order.id}`" class="flex-1 min-w-0 rounded-md outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
              <div class="flex flex-wrap items-center gap-3">
                <span class="font-display font-semibold text-sm truncate tabular-nums">订单 {{ order.id.slice(0, 14) }}…</span>
                <span class="rounded-full px-2.5 py-0.5 text-xs font-medium shrink-0" :class="orderBadgeClass(orderEffectiveStatus(order))">
                  {{ orderStatusLabel(order) }}
                </span>
              </div>
              <p class="text-xs text-muted mt-2 tabular-nums">{{ formatDateTime(order.ordertime) }} · 共 {{ order.items.reduce((n, i) => n + i.quantity, 0) }} 本</p>
              <p class="text-xs text-muted mt-1 truncate">{{ order.items.map(i => `《${i.bookName}》`).join('、') }}</p>
            </RouterLink>
            <div class="flex flex-wrap items-center justify-between sm:justify-end gap-3 sm:gap-5">
              <RouterLink :to="`/orders/${order.id}`" class="text-right rounded-md outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                <p class="text-xs text-muted">订单金额</p>
                <p class="font-display text-xl font-semibold text-ink tabular-nums">¥{{ formatPrice(order.price) }}</p>
              </RouterLink>
              <div class="flex items-center gap-3">
                <button
                  type="button"
                  :disabled="buyingAgainOrderId !== null"
                  :aria-busy="buyingAgainOrderId === order.id"
                  :aria-label="`再次购买订单 ${order.id} 的图书`"
                  @click="buyAgain(order)"
                  class="btn-wine-line"
                >{{ buyingAgainOrderId === order.id ? '加入中…' : '再次购买' }}</button>
                <RouterLink :to="`/orders/${order.id}`" :aria-label="`查看订单 ${order.id} 详情`" class="text-xs text-accent-muted hover:underline underline-offset-2 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">查看详情 →</RouterLink>
              </div>
            </div>
          </div>
        </div>
        <BuyAgainResultCard
          v-if="buyAgainResult"
          :result="buyAgainResult"
          :caption="buyAgainSourceId"
          class="mt-4"
          @close="buyAgainResult = null"
        />
        <PaginationBar
          :page="page"
          :total-pages="totalPages"
          :total-elements="totalElements"
          unit="笔"
          :disabled="loading"
          @change="goPage"
        />
      </template>
    </template>
  </div>
</template>
