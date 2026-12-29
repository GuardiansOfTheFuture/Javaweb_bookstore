<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  api,
  ApiError,
  buyAgainToastText,
  formatDateTime,
  formatPrice,
  orderBadgeClass,
  orderEffectiveStatus,
  orderStatusLabel,
} from '@/api/client'
import type { BuyAgainResult, Order } from '@/api/types'
import BuyAgainResultCard from '@/components/BuyAgainResultCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { useToastStore } from '@/stores/toast'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()
const cartStore = useCartStore()
const orders = ref<Order[]>([])
const loading = ref(false)
const buyingAgainOrderId = ref<string | null>(null)
const buyAgainResult = ref<BuyAgainResult | null>(null)
const buyAgainSourceId = ref('')

async function load() {
  if (!auth.isAuthenticated) { orders.value = []; return }
  loading.value = true
  try {
    orders.value = await api.myOrders()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '订单加载失败', 'error')
  } finally {
    loading.value = false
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

onMounted(load)
watch(() => auth.token, load)
</script>

<template>
  <div>
    <p class="eyebrow">Order History</p>
    <h1 class="font-display text-3xl sm:text-4xl font-semibold mt-2">我的订单</h1>

    <EmptyState v-if="!auth.isAuthenticated" title="登录后查看订单" description="订单与个人信息仅对本人可见，请先登录。" class="mt-8">
      <RouterLink to="/login?redirect=/orders" class="btn-primary">去登录</RouterLink>
    </EmptyState>

    <div v-else-if="loading" class="mt-8 space-y-4">
      <div v-for="n in 3" :key="n" class="skeleton h-28 rounded-2xl"></div>
    </div>

    <EmptyState v-else-if="!orders.length" title="还没有订单" description="挑几本好书，下单后会在这里看到进度。" class="mt-8">
      <RouterLink to="/" class="btn-primary">去逛逛</RouterLink>
    </EmptyState>

    <template v-else>
      <div class="mt-8 space-y-4 animate-in">
        <!-- 卡片外层改为 div 避免按钮嵌套在 RouterLink 内触发跳转；订单信息与金额仍可点进详情 -->
        <div
          v-for="order in orders"
          :key="order.id"
          class="card-surface p-5 sm:p-6 flex flex-col sm:flex-row sm:items-center gap-4 hover:border-accent-muted/50 transition"
        >
          <RouterLink :to="`/orders/${order.id}`" class="flex-1 min-w-0">
            <div class="flex flex-wrap items-center gap-3">
              <span class="font-display font-semibold text-sm truncate">订单 {{ order.id.slice(0, 14) }}…</span>
              <span class="rounded-full px-2.5 py-0.5 text-[11px] font-medium shrink-0" :class="orderBadgeClass(orderEffectiveStatus(order))">
                {{ orderStatusLabel(order) }}
              </span>
            </div>
            <p class="text-xs text-muted mt-2">{{ formatDateTime(order.ordertime) }} · 共 {{ order.items.reduce((n, i) => n + i.quantity, 0) }} 本</p>
            <p class="text-xs text-muted mt-1 truncate">{{ order.items.map(i => `《${i.bookName}》`).join('、') }}</p>
          </RouterLink>
          <div class="flex flex-wrap items-center justify-between sm:justify-end gap-3 sm:gap-5">
            <RouterLink :to="`/orders/${order.id}`" class="text-right">
              <p class="text-[11px] text-muted">订单金额</p>
              <p class="font-display text-xl font-semibold text-ink">¥{{ formatPrice(order.price) }}</p>
            </RouterLink>
            <div class="flex items-center gap-3">
              <button
                type="button"
                :disabled="buyingAgainOrderId !== null"
                :aria-busy="buyingAgainOrderId === order.id"
                @click="buyAgain(order)"
                class="btn-wine-line"
              >{{ buyingAgainOrderId === order.id ? '加入中…' : '再次购买' }}</button>
              <RouterLink :to="`/orders/${order.id}`" class="text-xs text-accent-muted">查看详情 →</RouterLink>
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
    </template>
  </div>
</template>
