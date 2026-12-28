<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { api, coverUrl, formatPrice } from '@/api/client'
import type { Order } from '@/api/types'
import EmptyState from '@/components/EmptyState.vue'
import { useToastStore } from '@/stores/toast'

const route = useRoute()
const toast = useToastStore()
const order = ref<Order | null>(null)
const loading = ref(true)

async function load() {
  loading.value = true
  try {
    order.value = await api.order(String(route.params.id))
  } catch (e) {
    order.value = null
    toast.show(e instanceof Error ? e.message : '订单加载失败', 'error')
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(() => route.params.id, load)
</script>

<template>
  <div>
    <RouterLink to="/orders" class="text-xs text-muted hover:text-accent transition">← 返回我的订单</RouterLink>

    <div v-if="loading" class="mt-8 space-y-4">
      <div class="skeleton h-24 rounded-2xl"></div>
      <div class="skeleton h-64 rounded-2xl"></div>
    </div>

    <EmptyState v-else-if="!order" title="无法查看该订单" description="订单不存在，或你不是该订单的持有人。" class="mt-8">
      <RouterLink to="/orders" class="btn-primary">返回订单列表</RouterLink>
    </EmptyState>

    <div v-else class="mt-8 space-y-6 animate-in">
      <div class="card-surface p-6 sm:p-8 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <p class="text-[11px] uppercase tracking-[0.2em] text-accent font-medium">Order Detail</p>
          <h1 class="font-display text-2xl font-semibold mt-2">订单明细</h1>
          <p class="text-xs text-muted mt-2">订单号 {{ order.id }}</p>
          <p class="text-xs text-muted mt-1">下单时间 {{ new Date(order.ordertime).toLocaleString('zh-CN') }} · 账号 {{ order.username }}</p>
        </div>
        <div class="text-left sm:text-right">
          <span class="rounded-full px-3 py-1 text-xs font-medium" :class="order.state ? 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400' : 'bg-accent-soft text-accent'">
            {{ order.stateLabel }}
          </span>
          <p class="font-display text-3xl font-semibold text-accent mt-3">¥{{ formatPrice(order.price) }}</p>
        </div>
      </div>

      <!-- 下单收货快照：历史订单（本功能上线前）为 null，显示人话提示，不编造 -->
      <div class="card-surface p-6 sm:p-8">
        <h2 class="font-display text-lg font-semibold">收货信息</h2>
        <div v-if="order.shippingAddress || order.receiverName" class="mt-4 space-y-2 text-sm">
          <div class="flex gap-2">
            <span class="text-muted w-16 shrink-0">收货人</span>
            <span class="min-w-0 break-words">{{ order.receiverName || '未记录' }}</span>
          </div>
          <div class="flex gap-2">
            <span class="text-muted w-16 shrink-0">联系电话</span>
            <span class="min-w-0 break-words">{{ order.receiverPhone || '未记录' }}</span>
          </div>
          <div class="flex gap-2">
            <span class="text-muted w-16 shrink-0">收货地址</span>
            <span class="min-w-0 break-words">{{ order.shippingAddress || '未记录' }}</span>
          </div>
          <p class="text-[11px] text-muted pt-2 leading-relaxed">
            这是下单当时保存的收货快照；之后修改或删除地址簿地址不影响本订单。运费与发货时效以订单页面和店主确认为准。
          </p>
        </div>
        <p v-else class="text-sm text-muted mt-3 leading-relaxed">
          历史订单未记录收货信息（下单时还没有收货地址簿功能）；本次不补填、不编造，如需核对收货信息请联系店主。
        </p>
      </div>

      <div class="card-surface divide-y divide-line">
        <div v-for="item in order.items" :key="item.id" class="p-5 flex gap-4 items-center">
          <div class="w-14 h-[4.6rem] rounded-lg overflow-hidden bg-accent-soft shrink-0">
            <img v-if="coverUrl(item.image)" :src="coverUrl(item.image)" :alt="item.bookName" class="w-full h-full object-cover" />
            <div v-else class="w-full h-full flex items-center justify-center font-display text-accent">书</div>
          </div>
          <div class="flex-1 min-w-0">
            <RouterLink v-if="item.bookId" :to="`/books/${item.bookId}`" class="font-display font-medium hover:text-accent transition truncate block">{{ item.bookName }}</RouterLink>
            <p v-else class="font-display font-medium truncate">{{ item.bookName }}</p>
            <p class="text-xs text-muted mt-1">{{ item.author }} · ¥{{ formatPrice(item.unitPrice) }} × {{ item.quantity }}</p>
          </div>
          <p class="font-display font-semibold text-accent">¥{{ formatPrice(item.subtotal) }}</p>
        </div>
      </div>

      <p class="text-xs text-muted leading-relaxed">
        说明：运费与退换货规则以订单页面和店主确认为准，本店知识库未维护固定标准；库存以书目页面显示为准（未维护时显示「库存未知」）。
      </p>
    </div>
  </div>
</template>
