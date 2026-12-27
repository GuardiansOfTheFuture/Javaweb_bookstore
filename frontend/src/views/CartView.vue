<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, coverUrl, formatPrice } from '@/api/client'
import EmptyState from '@/components/EmptyState.vue'
import StockBadge from '@/components/StockBadge.vue'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { useToastStore } from '@/stores/toast'

const router = useRouter()
const cart = useCartStore()
const auth = useAuthStore()
const toast = useToastStore()
const submitting = ref(false)

onMounted(() => cart.refresh())

async function checkout() {
  if (!auth.isAuthenticated) {
    toast.show('请先登录后再提交订单')
    router.push({ path: '/login', query: { redirect: '/cart' } })
    return
  }
  submitting.value = true
  try {
    const order = await api.createOrder(cart.cart?.cartToken)
    await cart.refresh()
    toast.show('下单成功')
    router.push(`/orders/${order.id}`)
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '下单失败', 'error')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div>
    <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Your Basket</p>
    <h1 class="font-display text-3xl sm:text-4xl font-semibold mt-2">购物车</h1>

    <div v-if="cart.loading" class="mt-8 space-y-3">
      <div v-for="n in 3" :key="n" class="skeleton h-28 rounded-2xl"></div>
    </div>

    <EmptyState v-else-if="!cart.cart?.items.length" title="购物车还是空的" description="去挑一本喜欢的书，开启一段安静的阅读。" class="mt-8">
      <RouterLink to="/" class="btn-primary">去选书</RouterLink>
    </EmptyState>

    <div v-else class="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-start animate-in">
      <div class="lg:col-span-8 space-y-3">
        <div
          v-if="cart.cart.warnings?.length"
          class="rounded-2xl border border-amber-500/30 bg-amber-500/10 px-5 py-3.5 text-xs text-amber-800 dark:text-amber-300 space-y-1"
        >
          <p v-for="(w, idx) in cart.cart.warnings" :key="idx">{{ w }}</p>
        </div>
        <div
          v-for="item in cart.cart.items"
          :key="item.bookId"
          class="card-surface p-4 sm:p-5 flex gap-4 items-center"
        >
          <div class="w-16 sm:w-20 shrink-0 aspect-[3/4] rounded-lg overflow-hidden bg-accent-soft">
            <img v-if="coverUrl(item.image)" :src="coverUrl(item.image)" :alt="item.name" class="w-full h-full object-cover" />
            <div v-else class="w-full h-full flex items-center justify-center font-display text-accent">书</div>
          </div>
          <div class="flex-1 min-w-0">
            <RouterLink :to="`/books/${item.bookId}`" class="font-display font-semibold text-base hover:text-accent transition truncate block">{{ item.name }}</RouterLink>
            <div class="flex flex-wrap items-center gap-2 mt-1">
              <p class="text-xs text-muted">{{ item.author }} · 单价 ¥{{ formatPrice(item.unitPrice) }}</p>
              <StockBadge :stock="item.stock" />
            </div>
            <div class="flex items-center gap-3 mt-3">
              <div class="flex items-center rounded-full border border-line bg-canvas/60">
                <button @click="cart.update(item.bookId, item.quantity - 1)" class="w-8 h-8 text-muted hover:text-accent" aria-label="减少">−</button>
                <span class="w-7 text-center text-xs">{{ item.quantity }}</span>
                <button
                  @click="cart.update(item.bookId, item.quantity + 1)"
                  :disabled="item.stock !== null && item.quantity >= item.stock"
                  class="w-8 h-8 text-muted hover:text-accent disabled:opacity-40 disabled:cursor-not-allowed"
                  aria-label="增加"
                >+</button>
              </div>
              <button @click="cart.remove(item.bookId)" class="text-xs text-muted hover:text-red-500 transition">移除</button>
            </div>
            <p v-if="item.stock !== null && item.quantity > item.stock" class="text-[11px] text-amber-700 dark:text-amber-400 mt-2">
              《{{ item.name }}》当前库存只有 {{ item.stock }} 本，请调整数量后再下单。
            </p>
          </div>
          <div class="text-right shrink-0">
            <p class="text-[11px] text-muted">小计</p>
            <p class="font-display text-lg font-semibold text-accent">¥{{ formatPrice(item.subtotal) }}</p>
          </div>
        </div>
      </div>

      <aside class="lg:col-span-4 card-surface p-6 sm:p-7 lg:sticky lg:top-32">
        <h2 class="font-display text-lg font-semibold">订单摘要</h2>
        <div class="mt-6 space-y-3 text-sm">
          <div class="flex justify-between text-muted">
            <span>图书数量</span><span>{{ cart.cart.totalQuantity }} 本</span>
          </div>
          <div class="flex justify-between text-muted">
            <span>运费</span><span>以提交订单时显示为准</span>
          </div>
          <div class="border-t border-line pt-4 flex justify-between items-baseline">
            <span class="font-medium">图书合计</span>
            <span class="font-display text-3xl font-semibold text-accent">¥{{ formatPrice(cart.cart.totalPrice) }}</span>
          </div>
        </div>
        <button @click="checkout" :disabled="submitting" class="btn-primary w-full mt-7">
          {{ submitting ? '提交中…' : '提交订单' }}
        </button>
        <p class="text-[11px] text-muted mt-4 leading-relaxed">
          提交后可在「我的订单」查看状态。库存以页面显示为准（未维护时显示「库存未知」），价格与订单金额以提交时重算为准。
        </p>
      </aside>
    </div>
  </div>
</template>
