<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { api, formatPrice, orderBadgeClass, orderEffectiveStatus, orderStatusLabel } from '@/api/client'
import type { Order } from '@/api/types'
import EmptyState from '@/components/EmptyState.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

const auth = useAuthStore()
const toast = useToastStore()
const orders = ref<Order[]>([])
const loading = ref(false)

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

onMounted(load)
watch(() => auth.token, load)
</script>

<template>
  <div>
    <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Order History</p>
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

    <div v-else class="mt-8 space-y-4 animate-in">
      <RouterLink
        v-for="order in orders"
        :key="order.id"
        :to="`/orders/${order.id}`"
        class="card-surface p-5 sm:p-6 flex flex-col sm:flex-row sm:items-center gap-4 hover:border-accent/50 hover:shadow-lift transition"
      >
        <div class="flex-1 min-w-0">
          <div class="flex flex-wrap items-center gap-3">
            <span class="font-display font-semibold text-sm truncate">订单 {{ order.id.slice(0, 14) }}…</span>
            <span class="rounded-full px-2.5 py-0.5 text-[11px] font-medium shrink-0" :class="orderBadgeClass(orderEffectiveStatus(order))">
              {{ orderStatusLabel(order) }}
            </span>
          </div>
          <p class="text-xs text-muted mt-2">{{ new Date(order.ordertime).toLocaleString('zh-CN') }} · 共 {{ order.items.reduce((n, i) => n + i.quantity, 0) }} 本</p>
          <p class="text-xs text-muted mt-1 truncate">{{ order.items.map(i => `《${i.bookName}》`).join('、') }}</p>
        </div>
        <div class="flex items-center justify-between sm:justify-end gap-5">
          <div class="text-right">
            <p class="text-[11px] text-muted">订单金额</p>
            <p class="font-display text-xl font-semibold text-accent">¥{{ formatPrice(order.price) }}</p>
          </div>
          <span class="text-xs text-accent">查看详情 →</span>
        </div>
      </RouterLink>
    </div>
  </div>
</template>
