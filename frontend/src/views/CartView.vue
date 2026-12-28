<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api, coverUrl, formatPrice } from '@/api/client'
import type { Address } from '@/api/types'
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

/** 生成 UUID v4 幂等键（非安全上下文无 crypto.randomUUID 时回退 RFC4122 v4 模板，字符集符合后端 1-64 位规则）。 */
function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = Math.floor(Math.random() * 16)
    const v = c === 'x' ? r : (r & 0x3) | 0x8
    return v.toString(16)
  })
}

// 进入结算页生成一个键；下单失败保留同键供重试（服务端失败不占键），成功后立即换新键供下一次结算。
const idempotencyKey = ref<string>(newIdempotencyKey())

const addresses = ref<Address[]>([])
const selectedAddressId = ref<string | null>(null)
const addressesLoading = ref(false)
const addressError = ref('')

function addressText(a: Address): string {
  return [a.province, a.city, a.district, a.detail].filter(Boolean).join(' ')
}

/** 登录后加载本人地址并默认选中默认地址；未登录时不请求地址接口（仍可加购）。 */
async function loadAddresses() {
  if (!auth.isAuthenticated) {
    addresses.value = []
    selectedAddressId.value = null
    return
  }
  addressesLoading.value = true
  addressError.value = ''
  try {
    addresses.value = await api.addresses()
    const def = addresses.value.find(a => a.isDefault)
    selectedAddressId.value = def ? def.id : (addresses.value[0]?.id ?? null)
  } catch (e) {
    addresses.value = []
    selectedAddressId.value = null
    addressError.value = e instanceof Error ? e.message : '收货地址加载失败'
  } finally {
    addressesLoading.value = false
  }
}

onMounted(() => {
  void cart.refresh()
  void loadAddresses()
})

watch(() => auth.isAuthenticated, () => { void loadAddresses() })

async function checkout() {
  if (submitting.value) return
  if (!auth.isAuthenticated) {
    toast.show('请先登录后再提交订单')
    router.push({ path: '/login', query: { redirect: '/cart' } })
    return
  }
  submitting.value = true
  try {
    const order = await api.createOrder(cart.cart?.cartToken, selectedAddressId.value, idempotencyKey.value)
    idempotencyKey.value = newIdempotencyKey()
    await cart.refresh()
    toast.show('下单成功')
    router.push(`/orders/${order.id}`)
  } catch (e) {
    // 失败保留同键：库存不足/网络超时后重试不会重复建单（服务端失败不占键，若首单其实已成功则返回首单）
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

        <!-- 结算区收货地址选择：登录后加载本人地址，默认选中默认地址，可切换 -->
        <div v-if="auth.isAuthenticated" class="mt-5 rounded-xl border border-line bg-canvas/50 p-4">
          <div class="flex items-center justify-between gap-2">
            <p class="text-xs font-medium">收货地址</p>
            <RouterLink to="/addresses" class="text-[11px] text-accent hover:underline shrink-0">管理地址 →</RouterLink>
          </div>
          <p v-if="addressesLoading" class="text-[11px] text-muted mt-2">加载地址中…</p>
          <div v-else-if="addresses.length" class="mt-3 space-y-2 max-h-52 overflow-y-auto pr-1">
            <label
              v-for="a in addresses"
              :key="a.id"
              class="flex gap-2.5 items-start rounded-lg px-2.5 py-2 cursor-pointer transition border"
              :class="selectedAddressId === a.id ? 'bg-accent-soft/70 border-accent/30' : 'border-transparent hover:bg-surface/70'"
            >
              <input type="radio" name="checkout-address" :value="a.id" v-model="selectedAddressId" class="mt-1 shrink-0 accent-accent" />
              <span class="min-w-0 text-[11px] leading-relaxed">
                <span class="font-medium break-words">{{ a.receiver }} · {{ a.phone }}</span>
                <span v-if="a.label" class="ml-1 text-muted">「{{ a.label }}」</span>
                <span v-if="a.isDefault" class="ml-1 text-accent">默认</span>
                <span class="block text-muted break-words mt-0.5">{{ addressText(a) }}</span>
              </span>
            </label>
          </div>
          <div v-else class="mt-3 text-[11px] text-muted leading-relaxed">
            <p>还没有收货地址，<RouterLink to="/addresses" class="text-accent hover:underline">去新增收货地址</RouterLink>。</p>
            <p class="mt-1.5">不选地址也可以按旧流程下单：后端会用账号资料里注册时的地址作为收货信息（收货人用用户名，不记录电话）。</p>
          </div>
          <p v-if="addressError" class="text-[11px] text-amber-700 dark:text-amber-400 mt-2">{{ addressError }}</p>
        </div>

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
