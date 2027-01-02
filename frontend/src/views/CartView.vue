<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api, coverUrl, formatPrice } from '@/api/client'
import type { Address, Book, UserCouponView } from '@/api/types'
import BookCard from '@/components/BookCard.vue'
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
/** 提交失败的页面内错误（toast 之外常驻摘要区，读屏 role=alert 播报；重试开始即清除）。 */
const checkoutError = ref('')
/** 正在改数量/移除的图书 id：store 无 pending 守卫，连点 + 会并发以同一 quantity 计算丢一次增量，处理中禁用该条步进与移除。 */
const pendingBookId = ref<string | null>(null)
/** 购物车标题：条目被移除/减到 0 后被点按钮随行卸载，焦点落回标题不掉 body。 */
const cartHeading = ref<HTMLElement | null>(null)

async function focusHeadingIfItemGone(bookId: string) {
  if (cart.cart?.items.some(i => i.bookId === bookId)) return
  await nextTick()
  cartHeading.value?.focus()
}

async function updateQuantity(bookId: string, quantity: number) {
  if (pendingBookId.value || submitting.value) return
  pendingBookId.value = bookId
  try {
    await cart.update(bookId, quantity)
  } finally {
    pendingBookId.value = null
  }
  await focusHeadingIfItemGone(bookId)
}

async function removeItem(bookId: string) {
  if (pendingBookId.value || submitting.value) return
  pendingBookId.value = bookId
  try {
    await cart.remove(bookId)
  } finally {
    pendingBookId.value = null
  }
  await focusHeadingIfItemGone(bookId)
}
/** 左栏下方「顺手再看看」：真实高分书填充桌面 void，过滤已在购物车的；加载失败整区隐藏。 */
const recommendPool = ref<Book[]>([])
const recommendBooks = computed(() => {
  const inCart = new Set((cart.cart?.items ?? []).map(i => i.bookId))
  return recommendPool.value.filter(b => !inCart.has(b.id)).slice(0, 4)
})
async function loadRecommend() {
  try {
    recommendPool.value = (await api.books({ page: 1, size: 8, sort: 'ratingDesc' })).items
  } catch {
    recommendPool.value = []
  }
}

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

const buyerRemark = ref('')
const addresses = ref<Address[]>([])
const selectedAddressId = ref<string | null>(null)
const addressesLoading = ref(false)
const addressError = ref('')
const usableCoupons = ref<UserCouponView[]>([])
const selectedCouponId = ref('')
const couponsLoading = ref(false)
const couponError = ref('')
/** 用户手动改过券选择后，不再自动改选最优券；下次进入结算/下单成功后重置。 */
let couponTouched = false
/** 手动选的券因金额跌破门槛被清除时的说明（第九轮：此前静默清除、应付跳变无解释）。 */
const couponNotice = ref('')
/** 地址/优惠券加载请求序号：登录态变化与手动重试并发时只认最新响应。 */
let addressesSeq = 0
let couponsSeq = 0

function addressText(a: Address): string {
  return [a.province, a.city, a.district, a.detail].filter(Boolean).join(' ')
}

/** 登录后加载本人地址并默认选中默认地址；未登录时不请求地址接口（仍可加购）。 */
async function loadAddresses() {
  const seq = ++addressesSeq
  if (!auth.isAuthenticated) {
    addresses.value = []
    selectedAddressId.value = null
    addressesLoading.value = false
    return
  }
  addressesLoading.value = true
  addressError.value = ''
  try {
    // 结算选地址需全量：size=100 一次取完（本人上限 10 条），默认地址仍排第一
    const items = (await api.addresses(1, 100)).items
    if (seq !== addressesSeq) return
    addresses.value = items
    // 重试/刷新成功时已选地址仍在列表中就保留手动选择，不重置回默认地址（第十轮）
    if (!selectedAddressId.value || !items.some(a => a.id === selectedAddressId.value)) {
      const def = items.find(a => a.isDefault)
      selectedAddressId.value = def ? def.id : (items[0]?.id ?? null)
    }
  } catch (e) {
    if (seq !== addressesSeq) return
    // 加载失败保留上次列表与已选（第十轮，此前清空会丢已选地址并静默降级注册地址）；
    // 无上次内容时 checkoutBlockedReason 拦提交，恢复后自动解除。
    addressError.value = e instanceof Error ? e.message : '收货地址加载失败'
  } finally {
    if (seq === addressesSeq) addressesLoading.value = false
  }
}

onMounted(() => {
  void cart.refresh()
  void loadAddresses()
  void loadCoupons()
  void loadRecommend()
})

watch(() => auth.isAuthenticated, () => {
  void loadAddresses()
  couponTouched = false
  couponNotice.value = ''
  selectedCouponId.value = ''
  void loadCoupons()
})

function couponEligible(c: UserCouponView, total: number): boolean {
  return c.usable && total >= c.thresholdAmount
}

function couponDiscountAmountFor(c: UserCouponView, total: number): number {
  if (!couponEligible(c, total)) return 0
  const raw = c.type === 'PERCENT'
    ? total - Math.round((total * c.value + Number.EPSILON) * 100) / 100
    : Math.min(c.value, total)
  return Math.max(0, Math.min(total, Math.round((raw + Number.EPSILON) * 100) / 100))
}

const cartTotal = computed(() => cart.cart?.totalPrice ?? 0)
const selectedCoupon = computed(() =>
  usableCoupons.value.find(c => c.id === selectedCouponId.value && couponEligible(c, cartTotal.value)) || null)
const couponDiscountAmount = computed(() =>
  selectedCoupon.value ? couponDiscountAmountFor(selectedCoupon.value, cartTotal.value) : 0)
const payableTotal = computed(() => Math.max(0, Math.round((cartTotal.value - couponDiscountAmount.value + Number.EPSILON) * 100) / 100))

function couponOptionLabel(c: UserCouponView, total: number): string {
  const face = c.type === 'PERCENT'
    ? `${Math.round(c.value * 1000) / 100} 折`
    : `减 ¥${formatPrice(c.value)}`
  const threshold = c.thresholdAmount > 0 ? `满 ¥${formatPrice(c.thresholdAmount)}` : '无门槛'
  return couponEligible(c, total) ? `${threshold} ${face}` : `${threshold} ${face}（本单未达门槛）`
}

async function loadCoupons() {
  const seq = ++couponsSeq
  if (!auth.isAuthenticated) {
    usableCoupons.value = []
    selectedCouponId.value = ''
    couponsLoading.value = false
    return
  }
  couponsLoading.value = true
  couponError.value = ''
  try {
    const coupons = await api.usableCoupons()
    if (seq !== couponsSeq) return
    usableCoupons.value = coupons
    if (selectedCouponId.value && !usableCoupons.value.some(c =>
      c.id === selectedCouponId.value && couponEligible(c, cartTotal.value))) {
      selectedCouponId.value = ''
    }
    if (!couponTouched && !selectedCouponId.value) {
      selectBestCoupon(cartTotal.value)
    }
  } catch (e) {
    if (seq !== couponsSeq) return
    // 加载失败保留上次券列表与已选（第十轮，此前清空会丢已选券、应付无故跳回全价）；
    // 无上次内容时 checkoutBlockedReason 拦提交，恢复后自动解除。
    couponError.value = e instanceof Error ? e.message : '优惠券加载失败'
  } finally {
    if (seq === couponsSeq) couponsLoading.value = false
  }
}

function onCouponChange() {
  couponTouched = true
  couponNotice.value = ''
}

function selectBestCoupon(total: number) {
  let bestId = ''
  let bestDiscount = 0
  for (const c of usableCoupons.value) {
    const discount = couponDiscountAmountFor(c, total)
    if (discount > bestDiscount) {
      bestDiscount = discount
      bestId = c.id
    }
  }
  selectedCouponId.value = bestId
}

// 数量变化会改变门槛与最优券：用户没手动改过时自动重选最优券；手动改过时只清理已不可用的选择。
watch(cartTotal, (total) => {
  if (couponTouched) {
    const cleared = usableCoupons.value.find(c => c.id === selectedCouponId.value)
    if (selectedCouponId.value && !usableCoupons.value.some(c =>
      c.id === selectedCouponId.value && couponEligible(c, total))) {
      selectedCouponId.value = ''
      // 静默清除会让应付无故跳变：明示哪张券因未达门槛被取消使用
      if (cleared) couponNotice.value = `「${cleared.name}」本单未达使用门槛，已取消使用。`
    }
    return
  }
  selectBestCoupon(total)
})

// 提交失败后用户改了数量/地址/券，旧失败原因与当前状态已不一致，清掉常驻错误。
watch([cartTotal, selectedAddressId, selectedCouponId], () => {
  if (!submitting.value) checkoutError.value = ''
})

/**
 * 提交前状态未落定的原因（购物车第八轮）：改量/加购在飞时订单按服务端购物车
 * 生成、可能与所见数量金额不一致；地址/券加载中提交会丢默认地址与最优券全价下单。
 * 未落定时提交钮禁用并明示原因，checkout() 入口同守卫。
 */
/** 数量超过当前库存的条目（库存未知 null 不算）：服务端下单必拒，提交前先拦（第十轮）。 */
const overStockItems = computed(() =>
  (cart.cart?.items ?? []).filter(i => i.stock !== null && i.quantity > i.stock))

const checkoutBlockedReason = computed(() => {
  if (pendingBookId.value) return '正在更新购物车数量，更新完成后可提交订单。'
  if (cart.addingBookId) return '正在将图书加入购物车，完成后可提交订单。'
  if (auth.isAuthenticated && addressesLoading.value) return '正在加载收货地址，加载完成后可提交订单。'
  if (auth.isAuthenticated && couponsLoading.value) return '正在加载优惠券，加载完成后可提交订单。'
  if (overStockItems.value.length) return '有图书数量超过当前库存，请先调整数量再提交订单。'
  // 加载失败且无上次内容可保留时不静默降级结算（第十轮）：地址失败会改用注册地址、
  // 券失败会全价下单、购物车刷新失败所见数量金额可能已过期；重新加载成功即解除。
  if (auth.isAuthenticated && addressError.value && !addresses.value.length) {
    return '收货地址加载失败，请先重新加载地址再提交订单，避免寄到注册地址。'
  }
  if (auth.isAuthenticated && couponError.value && !usableCoupons.value.length) {
    return '优惠券加载失败，请先重新加载优惠券再提交订单，避免不用券全价下单。'
  }
  if (cart.loadError) return '购物车刷新失败，请先重新加载购物车再提交订单。'
  return ''
})

async function checkout() {
  if (submitting.value || checkoutBlockedReason.value) return
  if (!auth.isAuthenticated) {
    toast.show('请先登录后再提交订单')
    router.push({ path: '/login', query: { redirect: '/cart' } })
    return
  }
  submitting.value = true
  cart.checkoutInProgress = true
  checkoutError.value = ''
  try {
    const order = await api.createOrder(
      cart.cart?.cartToken,
      selectedAddressId.value,
      idempotencyKey.value,
      buyerRemark.value,
      selectedCoupon.value?.id,
    )
    idempotencyKey.value = newIdempotencyKey()
    buyerRemark.value = ''
    selectedCouponId.value = ''
    couponNotice.value = ''
    couponTouched = false
    await cart.refresh()
    toast.show('下单成功')
    router.push(`/orders/${order.id}`)
  } catch (e) {
    // 失败保留同键：库存不足/网络超时后重试不会重复建单（服务端失败不占键，若首单其实已成功则返回首单）
    checkoutError.value = e instanceof Error ? e.message : '下单失败'
    toast.show(checkoutError.value, 'error')
  } finally {
    submitting.value = false
    cart.checkoutInProgress = false
  }
}
</script>

<template>
  <div class="pb-24 lg:pb-0">
    <div class="flex items-baseline justify-between gap-4 mt-1">
      <h1 ref="cartHeading" tabindex="-1" class="text-xl font-semibold rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">购物车<span v-if="cart.cart?.items.length" class="text-sm font-normal text-muted ml-2 tabular-nums">{{ cart.cart.totalQuantity }} 本</span></h1>
      <RouterLink v-if="cart.cart?.items.length" to="/" class="text-[13px] text-accent-muted hover:underline shrink-0 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">继续选书 →</RouterLink>
    </div>

    <div v-if="cart.loading && !cart.cart" class="mt-5 grid grid-cols-1 lg:grid-cols-12 gap-6 items-start" aria-busy="true">
      <p class="sr-only" role="status">加载购物车中…</p>
      <div class="lg:col-span-8 card-surface border border-line/60 divide-y divide-line/60 overflow-hidden" aria-hidden="true">
        <div v-for="n in 2" :key="n" class="p-4 sm:p-5 flex gap-4 items-center">
          <div class="skeleton w-20 sm:w-24 shrink-0 aspect-[3/4] rounded-md"></div>
          <div class="flex-1 min-w-0 space-y-2.5">
            <div class="skeleton h-5 w-2/3 rounded"></div>
            <div class="skeleton h-3.5 w-1/3 rounded"></div>
            <div class="skeleton h-9 w-28 rounded-md"></div>
          </div>
          <div class="hidden sm:block skeleton h-7 w-20 rounded shrink-0"></div>
        </div>
      </div>
      <div class="lg:col-span-4 card-surface border border-line/60 p-6 space-y-4" aria-hidden="true">
        <div class="skeleton h-6 w-24 rounded"></div>
        <div class="skeleton h-11 w-full rounded-lg"></div>
        <div class="skeleton h-11 w-full rounded-lg"></div>
        <div class="skeleton h-9 w-2/3 rounded ml-auto"></div>
      </div>
    </div>

    <EmptyState v-else-if="!cart.cart?.items.length && cart.loadError" title="购物车加载失败" :description="cart.loadError" class="mt-5">
      <button type="button" class="btn-primary" @click="cart.refresh()">重新加载</button>
      <RouterLink to="/" class="btn-ghost">去选书</RouterLink>
    </EmptyState>

    <EmptyState v-else-if="!cart.cart?.items.length" title="购物车还是空的" description="去挑一本喜欢的书，开启一段安静的阅读。" class="mt-5">
      <RouterLink to="/" class="btn-primary">去选书</RouterLink>
    </EmptyState>

    <p v-if="cart.cart?.items.length && cart.loadError" role="status" class="mt-5 text-xs text-muted leading-relaxed">
      购物车刷新失败（{{ cart.loadError }}），以下为上次加载的内容。
      <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" @click="cart.refresh()">重新加载</button>
    </p>

    <div v-if="cart.cart?.items.length" class="mt-5 grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
      <div class="lg:col-span-8">
        <section class="card-surface border border-line/60 overflow-hidden" aria-label="购物车图书">
        <div
          v-if="cart.cart.warnings?.length"
          class="bg-accent-muted/10 px-5 py-3.5 text-[13px] leading-relaxed text-ink space-y-1 border-b border-line/60"
          role="status"
        >
          <p v-for="(w, idx) in cart.cart.warnings" :key="idx">{{ w }}</p>
        </div>
        <ul class="divide-y divide-line/60">
        <li
          v-for="item in cart.cart.items"
          :key="item.bookId"
          class="p-4 sm:p-5 flex gap-4 items-center"
        >
          <RouterLink :to="`/books/${item.bookId}`" :aria-label="`查看《${item.name}》详情`" class="block w-20 sm:w-24 shrink-0 aspect-[3/4] rounded-md overflow-hidden bg-canvas ring-1 ring-line/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
            <img v-if="coverUrl(item.image)" :src="coverUrl(item.image)" alt="" decoding="async" class="w-full h-full object-cover" />
            <span v-else class="w-full h-full flex items-center justify-center font-display text-accent-muted" aria-hidden="true">书</span>
          </RouterLink>
          <div class="flex-1 min-w-0">
            <RouterLink :to="`/books/${item.bookId}`" class="font-display font-semibold text-base hover:text-accent-muted transition line-clamp-2 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">{{ item.name }}</RouterLink>
            <div class="flex flex-wrap items-center gap-2 mt-1">
              <p class="text-xs text-muted">{{ item.author }} · 单价 <span class="tabular-nums">¥{{ formatPrice(item.unitPrice) }}</span></p>
              <StockBadge :stock="item.stock" />
            </div>
            <div class="flex items-center gap-3 mt-3">
              <div class="flex items-center rounded-md border border-line/60 bg-canvas/60" role="group" :aria-label="`《${item.name}》数量`" :aria-describedby="item.stock !== null && item.quantity > item.stock ? `cart-stock-${item.bookId}` : undefined">
                <button type="button" @click="updateQuantity(item.bookId, item.quantity - 1)" :disabled="pendingBookId !== null || submitting" :aria-busy="pendingBookId === item.bookId" class="w-9 h-9 text-base text-muted hover:text-accent-muted hover:bg-surface/70 rounded-l-md transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50 disabled:opacity-40 disabled:cursor-not-allowed" :aria-label="item.quantity <= 1 ? `减少《${item.name}》数量，减到 0 将从购物车移除` : `减少《${item.name}》数量`">−</button>
                <span class="w-8 text-center text-sm tabular-nums">
                  <span class="sr-only" aria-live="polite">《{{ item.name }}》当前数量 {{ item.quantity }} 本</span>
                  <span aria-hidden="true">{{ item.quantity }}</span>
                </span>
                <button
                  type="button"
                  @click="updateQuantity(item.bookId, item.quantity + 1)"
                  :disabled="pendingBookId !== null || submitting || (item.stock !== null && item.quantity >= item.stock)"
                  :aria-busy="pendingBookId === item.bookId"
                  class="w-9 h-9 text-base text-muted hover:text-accent-muted hover:bg-surface/70 rounded-r-md transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50 disabled:opacity-40 disabled:cursor-not-allowed"
                  :aria-label="item.stock !== null && item.quantity >= item.stock ? `增加《${item.name}》数量，已达库存上限 ${item.stock} 本` : `增加《${item.name}》数量`"
                >+</button>
              </div>
              <button type="button" @click="removeItem(item.bookId)" :disabled="pendingBookId !== null || submitting" :aria-busy="pendingBookId === item.bookId" :aria-label="`从购物车移除《${item.name}》`" class="text-xs text-muted hover:text-accent-muted transition px-2 py-2 -my-2 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50 disabled:opacity-40 disabled:cursor-not-allowed">移除</button>
              <p class="sm:hidden ml-auto text-right shrink-0">
                <span class="block text-xs text-muted leading-none">小计</span>
                <span class="font-display text-lg font-semibold text-ink tabular-nums">¥{{ formatPrice(item.subtotal) }}</span>
              </p>
            </div>
            <p v-if="item.stock !== null && item.quantity > item.stock" :id="`cart-stock-${item.bookId}`" role="status" class="text-xs text-accent-muted mt-2">
              《{{ item.name }}》当前库存只有 <span class="tabular-nums">{{ item.stock }}</span> 本，请调整数量后再下单。
            </p>
          </div>
          <div class="hidden sm:block text-right shrink-0">
            <p class="text-xs text-muted">小计</p>
            <p class="font-display text-xl font-semibold text-ink tabular-nums">¥{{ formatPrice(item.subtotal) }}</p>
          </div>
        </li>
        </ul>
        </section>

        <section v-if="recommendBooks.length" class="mt-8" aria-labelledby="cart-recommend-title">
          <div class="flex items-baseline justify-between gap-4">
            <h2 id="cart-recommend-title" class="font-display text-lg font-semibold">顺手再看看</h2>
            <RouterLink to="/" class="text-[13px] text-accent-muted hover:underline shrink-0 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">全部书目 →</RouterLink>
          </div>
          <div class="mt-4 grid grid-cols-2 xl:grid-cols-4 gap-4">
            <BookCard v-for="book in recommendBooks" :key="book.id" :book="book" />
          </div>
        </section>
      </div>

      <aside class="lg:col-span-4 card-surface border border-line/60 p-6 lg:sticky lg:top-24" aria-labelledby="cart-summary-title">
        <h2 id="cart-summary-title" class="font-display text-lg font-semibold">订单摘要</h2>

        <!-- 结算区收货地址选择：登录后加载本人地址，默认选中默认地址，可切换 -->
        <div v-if="auth.isAuthenticated" class="mt-5" :aria-busy="addressesLoading">
          <div class="flex items-center justify-between gap-2">
            <h3 id="cart-address-title" class="text-[13px] font-medium">收货地址</h3>
            <RouterLink to="/addresses" class="text-xs text-accent-muted hover:underline shrink-0 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">管理地址 →</RouterLink>
          </div>
          <p v-if="addressesLoading" class="text-xs text-muted mt-2" aria-live="polite">加载地址中…</p>
          <div v-else-if="addresses.length" class="mt-3 space-y-2 max-h-52 overflow-y-auto pr-1" role="radiogroup" aria-labelledby="cart-address-title">
            <label
              v-for="a in addresses"
              :key="a.id"
              class="flex gap-2.5 items-start rounded-md px-2.5 py-2 cursor-pointer transition border focus-within:ring-2 focus-within:ring-accent-muted/50"
              :class="selectedAddressId === a.id ? 'bg-canvas border-accent-muted/40' : 'border-transparent hover:bg-canvas/50'"
            >
              <input type="radio" name="checkout-address" :value="a.id" v-model="selectedAddressId" :disabled="submitting" class="mt-0.5 h-4 w-4 shrink-0 accent-accent-muted disabled:cursor-not-allowed" :aria-label="`收货地址：${a.receiver}，${a.phone}，${addressText(a)}${a.isDefault ? '（默认地址）' : ''}`" />
              <span class="min-w-0 text-xs leading-relaxed">
                <span class="font-medium break-words">{{ a.receiver }} · <span class="tabular-nums">{{ a.phone }}</span></span>
                <span v-if="a.label" class="ml-1 text-muted">「{{ a.label }}」</span>
                <span v-if="a.isDefault" class="ml-1 text-accent-muted">默认</span>
                <span class="block text-muted break-words mt-0.5">{{ addressText(a) }}</span>
              </span>
            </label>
          </div>
          <div v-else-if="!addressError" class="mt-3 text-xs text-muted leading-relaxed">
            <p>还没有收货地址，<RouterLink to="/addresses" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">去新增收货地址</RouterLink>。</p>
            <p class="mt-1.5">不选地址也可下单，将用注册时填写的地址收货。</p>
          </div>
          <p v-if="addressError" role="alert" class="mt-2 inline-flex items-center gap-2 rounded-full border border-line/60 bg-accent-muted/10 px-3 py-1.5 text-xs text-ink">{{ addressError }}{{ addresses.length ? '，以上为上次加载的地址。' : '' }}<button type="button" class="text-accent-muted hover:underline shrink-0 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" @click="loadAddresses()">重新加载</button></p>
        </div>

        <!-- 优惠券：登录后加载本人可用券，默认自动选优惠最大的一张，可手动改为不使用 -->
        <div v-if="auth.isAuthenticated" class="mt-5 border-t border-line/60 pt-5" :aria-busy="couponsLoading" aria-labelledby="checkout-coupon-label">
          <div class="flex items-center justify-between gap-2">
            <label id="checkout-coupon-label" for="checkout-coupon" class="text-[13px] font-medium">优惠券</label>
            <RouterLink to="/coupons" class="text-xs text-accent-muted hover:underline shrink-0 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">去领券中心 →</RouterLink>
          </div>
          <p v-if="couponsLoading" class="text-xs text-muted mt-2" aria-live="polite">加载可用优惠券中…</p>
          <template v-else-if="usableCoupons.length">
            <select
              id="checkout-coupon"
              name="couponId"
              v-model="selectedCouponId"
              :disabled="submitting"
              class="input-field mt-2 !py-2.5 text-sm disabled:opacity-60 disabled:cursor-not-allowed"
              :aria-describedby="selectedCoupon && couponDiscountAmount > 0 ? 'checkout-coupon-hint' : undefined"
              @change="onCouponChange"
            >
              <option value="">不使用优惠券</option>
              <option
                v-for="c in usableCoupons"
                :key="c.id"
                :value="c.id"
                :disabled="!couponEligible(c, cartTotal)"
              >{{ couponOptionLabel(c, cartTotal) }}</option>
            </select>
            <p v-if="selectedCoupon && couponDiscountAmount > 0" id="checkout-coupon-hint" class="text-xs text-preview-teal-text mt-2">
              已选「{{ selectedCoupon.name }}」，本单可优惠 <span class="tabular-nums">¥{{ formatPrice(couponDiscountAmount) }}</span>。
            </p>
          </template>
          <p v-if="couponNotice" role="status" class="text-xs text-muted mt-2 leading-relaxed">{{ couponNotice }}</p>
          <p v-else-if="!usableCoupons.length && !couponsLoading && !couponError" class="text-xs text-muted mt-2 leading-relaxed">
            暂无可用优惠券，<RouterLink to="/coupons" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">去领券中心看看</RouterLink>。
          </p>
          <p v-if="couponError" role="alert" class="mt-2 inline-flex items-center gap-2 rounded-full border border-line/60 bg-accent-muted/10 px-3 py-1.5 text-xs text-ink">{{ couponError }}{{ usableCoupons.length ? '，以上为上次加载的优惠券。' : '' }}<button type="button" class="text-accent-muted hover:underline shrink-0 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" @click="loadCoupons()">重新加载</button></p>
        </div>

        <!-- 买家备注：选填、最多 200 字，随订单给商家看；不承诺商家一定照办 -->
        <div class="mt-5 border-t border-line/60 pt-5" aria-labelledby="buyer-remark-label">
          <label id="buyer-remark-label" for="buyer-remark" class="text-[13px] font-medium">订单备注（选填）</label>
          <textarea
            id="buyer-remark"
            name="buyerRemark"
            v-model="buyerRemark"
            :disabled="submitting"
            maxlength="200"
            rows="2"
            class="input-field mt-2 resize-none text-sm disabled:opacity-60 disabled:cursor-not-allowed"
            aria-describedby="buyer-remark-count"
            placeholder="如包装或送达方面的说明，商家会随订单看到"
          ></textarea>
          <p id="buyer-remark-count" class="text-xs text-muted mt-1 text-right tabular-nums">已输入 {{ buyerRemark.length }}/200 字</p>
        </div>

        <dl class="mt-6 space-y-3 text-sm">
          <div class="flex justify-between text-muted">
            <dt>图书数量</dt><dd class="tabular-nums">{{ cart.cart.totalQuantity }} 本</dd>
          </div>
          <div class="flex justify-between text-muted">
            <dt>运费</dt><dd>以提交订单时显示为准</dd>
          </div>
          <div v-if="couponDiscountAmount > 0" class="flex justify-between text-preview-teal-text">
            <dt>优惠券{{ selectedCoupon ? `「${selectedCoupon.name}」` : '' }}</dt>
            <dd class="tabular-nums">-¥{{ formatPrice(couponDiscountAmount) }}</dd>
          </div>
          <div class="border-t border-line/60 pt-4 flex justify-between items-baseline">
            <dt class="font-medium">应付合计</dt>
            <dd class="font-display text-3xl font-semibold text-ink tabular-nums" aria-live="polite" aria-atomic="true">¥{{ formatPrice(payableTotal) }}</dd>
          </div>
        </dl>
        <p v-if="checkoutError" id="checkout-error" role="alert" class="mt-5 inline-flex max-w-full rounded-full border border-line/60 bg-accent-muted/10 px-3 py-1.5 text-xs text-ink">{{ checkoutError }}</p>
        <p v-if="checkoutBlockedReason && !submitting" id="checkout-blocked-reason" role="status" class="mt-5 text-xs text-muted leading-relaxed">{{ checkoutBlockedReason }}</p>
        <button type="button" @click="checkout" :disabled="submitting || !!checkoutBlockedReason" :aria-busy="submitting" :aria-describedby="[checkoutError ? 'checkout-error' : '', checkoutBlockedReason && !submitting ? 'checkout-blocked-reason' : ''].filter(Boolean).join(' ') || undefined" :aria-label="auth.isAuthenticated ? `提交订单，应付 ¥${formatPrice(payableTotal)}` : `提交订单，应付 ¥${formatPrice(payableTotal)}，需先登录`" class="btn-primary w-full mt-7 hidden lg:block">
          {{ submitting ? '提交中…' : '提交订单' }}
        </button>
        <p v-if="!auth.isAuthenticated" class="text-xs text-muted mt-4 leading-relaxed">
          登录后可选择收货地址与优惠券再提交。
        </p>
        <p class="text-xs text-muted mt-4 leading-relaxed">
          提交后可在「我的订单」查看状态；库存与金额以提交时重算为准。
        </p>
      </aside>
    </div>

    <!-- 移动端 sticky 提交条：应付合计+提交常驻拇指区，复用同一 checkout；桌面用摘要内按钮 -->
    <div
      v-if="cart.cart?.items.length"
      class="lg:hidden fixed bottom-3 left-3 right-3 z-40 liquid-glass rounded-2xl px-4 py-3 flex items-center gap-3"
      role="region"
      aria-label="结算操作"
    >
      <div class="min-w-0">
        <p class="text-xs text-muted leading-none">应付合计 · <span class="tabular-nums">{{ cart.cart.totalQuantity }} 本</span></p>
        <p class="font-display text-xl font-semibold text-ink tabular-nums leading-tight" aria-live="polite" aria-atomic="true">¥{{ formatPrice(payableTotal) }}</p>
      </div>
      <button type="button" @click="checkout" :disabled="submitting || !!checkoutBlockedReason" :aria-busy="submitting" :aria-describedby="[checkoutError ? 'checkout-error' : '', checkoutBlockedReason && !submitting ? 'checkout-blocked-reason' : ''].filter(Boolean).join(' ') || undefined" :aria-label="auth.isAuthenticated ? `提交订单，应付 ¥${formatPrice(payableTotal)}` : `提交订单，应付 ¥${formatPrice(payableTotal)}，需先登录`" class="btn-primary flex-1 !py-3">
        {{ submitting ? '提交中…' : '提交订单' }}
      </button>
    </div>
  </div>
</template>
