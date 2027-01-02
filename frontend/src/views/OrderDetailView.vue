<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  api,
  ApiError,
  buyAgainToastText,
  coverUrl,
  formatDateTime,
  formatPrice,
  orderBadgeClass,
  orderEffectiveStatus,
  orderStatusLabel,
} from '@/api/client'
import type { BuyAgainResult, Order } from '@/api/types'
import BuyAgainResultCard from '@/components/BuyAgainResultCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import { useCartStore } from '@/stores/cart'
import { useToastStore } from '@/stores/toast'

const route = useRoute()
const router = useRouter()
const toast = useToastStore()
const cartStore = useCartStore()
const order = ref<Order | null>(null)
const loading = ref(true)
const loadError = ref('')
const notFound = ref(false)
const acting = ref(false)
const actionError = ref('')
const buyAgainLoading = ref(false)
const buyAgainResult = ref<BuyAgainResult | null>(null)

const currentStatus = computed(() => (order.value ? orderEffectiveStatus(order.value) : 'PENDING'))
const activeStepIndex = computed(() =>
  currentStatus.value === 'COMPLETED' ? 2 : currentStatus.value === 'SHIPPED' ? 1 : 0,
)

const normalSteps = computed(() => {
  const o = order.value
  if (!o) return []
  return [
    { key: 'PENDING', title: '待发货', time: formatDateTime(o.ordertime) },
    { key: 'SHIPPED', title: '已发货', time: formatDateTime(o.shippedAt) },
    { key: 'COMPLETED', title: '已完成', time: formatDateTime(o.completedAt) },
  ]
})

let requestSeq = 0

async function load() {
  const seq = ++requestSeq
  loading.value = true
  buyAgainResult.value = null
  loadError.value = ''
  notFound.value = false
  try {
    const res = await api.order(String(route.params.id))
    if (seq !== requestSeq) return
    order.value = res
  } catch (e) {
    if (seq !== requestSeq) return
    order.value = null
    // 403/404 才是「不存在/不属于你」；其余（500/断网）显加载失败+重试，不误报不存在
    if (e instanceof ApiError && (e.status === 403 || e.status === 404)) {
      notFound.value = true
    } else {
      loadError.value = e instanceof Error ? e.message : '订单加载失败，请稍后重试'
    }
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

async function refreshQuietly() {
  const seq = ++requestSeq
  try {
    const res = await api.order(String(route.params.id))
    if (seq !== requestSeq) return
    order.value = res
  } catch {
    // 保留当前已展示的订单，不覆盖主要报错信息
  }
}

function reportError(e: unknown, fallback: string) {
  const msg = e instanceof Error ? e.message : fallback
  actionError.value = msg
  toast.show(msg, 'error')
}

async function cancelCurrentOrder() {
  const o = order.value
  if (!o || currentStatus.value !== 'PENDING' || acting.value) return
  if (!window.confirm('确定取消该订单吗？取消后对应商品库存会自动回补到在售库存，此操作不可恢复。')) return
  acting.value = true
  actionError.value = ''
  try {
    order.value = await api.cancelOrder(o.id)
    toast.show('订单已取消，库存已回补')
  } catch (e) {
    reportError(e, '取消订单失败，请稍后重试')
    await refreshQuietly()
  } finally {
    acting.value = false
  }
}

async function confirmCurrentReceipt() {
  const o = order.value
  if (!o || currentStatus.value !== 'SHIPPED' || acting.value) return
  if (!window.confirm('确认已收到该订单的全部商品吗？确认后订单将变为「已完成」。')) return
  acting.value = true
  actionError.value = ''
  try {
    order.value = await api.confirmReceipt(o.id)
    toast.show('已确认收货，订单已完成')
  } catch (e) {
    reportError(e, '确认收货失败，请稍后重试')
    await refreshQuietly()
  } finally {
    acting.value = false
  }
}

function printOrderSheet() {
  if (loading.value || !order.value) return
  window.print()
}

/** 一键复购：所有状态均可点击；只按后端结果汇总 toast 并展示页面内明细卡片，不自动跳购物车（由用户点「去购物车」）。 */
async function buyAgainCurrentOrder() {
  const o = order.value
  if (!o || buyAgainLoading.value || acting.value) return
  buyAgainLoading.value = true
  actionError.value = ''
  try {
    const result = await cartStore.buyAgain(o.id)
    buyAgainResult.value = result
    toast.show(buyAgainToastText(result), result.addedTotalQuantity > 0 ? 'success' : 'error')
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) {
      const msg = e.message || '请先登录后再操作'
      toast.show(msg, 'error')
      router.push({ path: '/login', query: { redirect: route.fullPath } })
      return
    }
    reportError(e, '再次购买失败，请稍后重试')
  } finally {
    buyAgainLoading.value = false
  }
}

onMounted(load)
watch(() => route.params.id, load)
</script>

<template>
  <div>
    <RouterLink to="/orders" class="print:hidden text-xs text-muted hover:text-accent-muted transition rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">← 返回我的订单</RouterLink>

    <div v-if="loading" class="print:hidden mt-5 space-y-4" aria-busy="true"><span class="sr-only" role="status">订单加载中</span>
      <div class="skeleton h-24 rounded-2xl"></div>
      <div class="skeleton h-64 rounded-2xl"></div>
    </div>

    <EmptyState v-else-if="!order && loadError" title="订单加载失败" :description="loadError" class="mt-5 print:hidden">
      <div class="flex flex-wrap gap-3">
        <button type="button" class="btn-primary" @click="load">重新加载</button>
        <RouterLink to="/orders" class="btn-ghost">返回订单列表</RouterLink>
      </div>
    </EmptyState>

    <EmptyState v-else-if="!order" title="无法查看该订单" description="订单不存在，或你不是该订单的持有人。" class="mt-5 print:hidden">
      <RouterLink to="/orders" class="btn-primary">返回订单列表</RouterLink>
    </EmptyState>

    <div v-else class="print:hidden mt-5 space-y-6">
      <div class="card-surface p-6 sm:p-8 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div class="min-w-0">
          <h1 class="font-display text-2xl font-semibold mt-2">订单明细</h1>
          <p class="text-xs text-muted mt-2 break-all tabular-nums">
            订单号 {{ order.id }}
            <span v-if="order.source === 'SECKILL'" class="ml-2 text-preview-teal-text">秒杀订单</span>
          </p>
          <p class="text-xs text-muted mt-1 tabular-nums">下单时间 {{ formatDateTime(order.ordertime) }} · 账号 {{ order.username }}</p>
        </div>
        <div class="text-left sm:text-right shrink-0">
          <span class="rounded-full px-3 py-1 text-xs font-medium" :class="orderBadgeClass(currentStatus)">
            {{ orderStatusLabel(order) }}
          </span>
          <p class="font-display text-3xl font-semibold text-ink mt-3 tabular-nums">¥{{ formatPrice(order.price) }}</p>
          <p v-if="order.discountAmount > 0" class="text-xs text-preview-teal-text mt-1 tabular-nums">已优惠 ¥{{ formatPrice(order.discountAmount) }}</p>
          <div class="mt-4 flex flex-wrap sm:justify-end gap-2">
            <button
              type="button"
              :disabled="loading || !order"
              :aria-label="`打印订单 ${order.id} 清单`"
              @click="printOrderSheet"
              class="rounded-md border border-accent-muted/40 text-accent-muted px-4 py-2 text-xs font-medium hover:bg-accent-muted/10 transition disabled:opacity-50 outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
            >打印清单</button>
            <button
              v-if="currentStatus === 'PENDING'"
              type="button"
              :disabled="acting"
              :aria-busy="acting"
              :aria-label="`取消订单 ${order.id}`"
              @click="cancelCurrentOrder"
              class="rounded-md border border-accent-muted/40 text-accent-muted px-4 py-2 text-xs font-medium hover:bg-accent-muted/10 transition disabled:opacity-50 outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
            >{{ acting ? '处理中…' : '取消订单' }}</button>
            <button
              v-if="currentStatus === 'SHIPPED'"
              type="button"
              :disabled="acting"
              :aria-busy="acting"
              :aria-label="`确认收到订单 ${order.id} 的图书`"
              @click="confirmCurrentReceipt"
              class="btn-primary !px-5 !py-2 text-xs"
            >{{ acting ? '处理中…' : '确认收货' }}</button>
            <!-- 再次购买与订单原状态无关：待发货/已发货/已完成/已取消均展示 -->
            <button
              type="button"
              :disabled="buyAgainLoading || acting"
              :aria-busy="buyAgainLoading"
              :aria-label="`再次购买订单 ${order.id} 的图书`"
              @click="buyAgainCurrentOrder"
              class="btn-wine-line"
            >{{ buyAgainLoading ? '加入中…' : '再次购买' }}</button>
            <RouterLink
              v-if="buyAgainResult && buyAgainResult.addedTotalQuantity > 0"
              to="/cart"
              class="self-center text-xs text-brand-text hover:underline underline-offset-2 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
            >去购物车 →</RouterLink>
          </div>
        </div>
      </div>

      <p v-if="actionError" role="alert" class="rounded-md bg-accent-muted/10 px-5 py-3 text-sm text-accent-muted break-words">
        {{ actionError }}
      </p>

      <BuyAgainResultCard
        v-if="buyAgainResult"
        :result="buyAgainResult"
        :caption="`再次购买 · 订单 ${order.id.slice(0, 14)}…`"
        @close="buyAgainResult = null"
      />

      <!-- 订单状态时间线：正常链路 待发货→已发货→已完成；已取消单独展示取消时间与说明 -->
      <div class="card-surface p-6 sm:p-8">
        <h2 class="font-display text-lg font-semibold">订单进度</h2>

        <div v-if="currentStatus === 'CANCELLED'" class="mt-4 rounded-md bg-accent-muted/10 p-5">
          <div class="flex flex-wrap items-center gap-3">
            <span class="rounded-full px-2.5 py-0.5 text-xs font-medium" :class="orderBadgeClass('CANCELLED')">已取消</span>
            <span v-if="order.cancelledAt" class="text-xs text-muted">取消时间 {{ formatDateTime(order.cancelledAt) }}</span>
          </div>
          <p class="text-xs text-muted mt-3 leading-relaxed">
            该订单在发货前取消，对应商品库存已回补到在售库存，本订单不会再发货。如有其他疑问请联系店主。
          </p>
        </div>

        <div v-else class="mt-5 grid grid-cols-1 sm:grid-cols-3 gap-4">
          <div v-for="(step, i) in normalSteps" :key="step.key"
            :aria-current="i === activeStepIndex ? 'step' : undefined"
            class="rounded-md border p-4 transition"
            :class="i <= activeStepIndex
              ? 'border-accent-muted/40 bg-canvas/60'
              : 'border-line/60 bg-transparent opacity-60'">
            <div class="flex items-center gap-2.5">
              <span class="inline-flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold"
                :class="i <= activeStepIndex
                  ? 'bg-brand text-on-brand'
                  : 'bg-mist text-muted tabular-nums'">
                {{ i < activeStepIndex ? '✓' : i + 1 }}
              </span>
              <span class="font-display font-semibold text-sm">{{ step.title }}</span>
            </div>
            <p class="text-xs text-muted mt-2.5 pl-8 tabular-nums">
              {{ i <= activeStepIndex ? (step.time || '已到达该状态（历史订单未记录具体时间）') : '尚未到达' }}
            </p>
          </div>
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
            <span class="min-w-0 break-words tabular-nums">{{ order.receiverPhone || '未记录' }}</span>
          </div>
          <div class="flex gap-2">
            <span class="text-muted w-16 shrink-0">收货地址</span>
            <span class="min-w-0 break-words">{{ order.shippingAddress || '未记录' }}</span>
          </div>
          <p class="text-xs text-muted pt-2 leading-relaxed">
            这是下单当时保存的收货快照；之后修改或删除地址簿地址不影响本订单。运费与发货时效以订单页面和店主确认为准。
          </p>
        </div>
        <p v-else class="text-sm text-muted mt-3 leading-relaxed">
          历史订单未记录收货信息（下单时还没有收货地址簿功能）；本次不补填、不编造，如需核对收货信息请联系店主。
        </p>
      </div>

      <!-- 买家备注：有备注才展示，无备注不占位 -->
      <div v-if="order.buyerRemark" class="card-surface p-6 sm:p-8">
        <h2 class="font-display text-lg font-semibold">订单备注</h2>
        <p class="text-sm mt-3 whitespace-pre-line break-words leading-relaxed">{{ order.buyerRemark }}</p>
      </div>

      <div class="card-surface divide-y divide-line/60">
        <div v-for="item in order.items" :key="item.id" class="p-5 flex gap-4 items-center">
          <div class="w-14 h-[4.6rem] rounded-md overflow-hidden bg-canvas shrink-0">
            <img v-if="coverUrl(item.image)" :src="coverUrl(item.image)" :alt="item.bookName" class="w-full h-full object-cover" />
            <div v-else class="w-full h-full flex items-center justify-center font-display text-accent-muted">书</div>
          </div>
          <div class="flex-1 min-w-0">
            <RouterLink v-if="item.bookId" :to="`/books/${item.bookId}`" class="font-display font-medium hover:text-accent-muted transition truncate block rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">{{ item.bookName }}</RouterLink>
            <p v-else class="font-display font-medium truncate">{{ item.bookName }}</p>
            <p class="text-xs text-muted mt-1 tabular-nums">{{ item.author }} · ¥{{ formatPrice(item.unitPrice) }} × {{ item.quantity }}</p>
          </div>
          <p class="font-display font-semibold text-ink shrink-0 tabular-nums">¥{{ formatPrice(item.subtotal) }}</p>
        </div>
        <div v-if="order.discountAmount > 0" class="px-5 py-3.5 flex items-center justify-between gap-3 text-sm">
          <span class="text-muted">优惠券{{ order.couponName ? `「${order.couponName}」` : '' }}</span>
          <span class="text-preview-teal-text tabular-nums">-¥{{ formatPrice(order.discountAmount) }}</span>
        </div>
      </div>

      <p class="text-xs text-muted leading-relaxed">
        说明：运费与退换货规则以订单页面和店主确认为准，本店知识库未维护固定标准；库存以书目页面显示为准（未维护时显示「库存未知」）。取消订单仅针对尚未发货的订单，本店未接入在线支付。
      </p>
    </div>

    <!-- 打印专用发票式清单：屏幕隐藏，打印显示；数据全部绑定同一个 order 对象 -->
    <section v-if="!loading && order" class="print-only print-sheet" aria-label="订单清单打印区">
      <h1 class="print-sheet-title">纸间书店 · 订单清单</h1>

      <dl class="print-meta">
        <div class="print-meta-row">
          <dt>订单号</dt>
          <dd class="print-break-all">{{ order.id }}</dd>
        </div>
        <div class="print-meta-row">
          <dt>下单时间</dt>
          <dd>{{ formatDateTime(order.ordertime) }}</dd>
        </div>
        <div class="print-meta-row">
          <dt>订单状态</dt>
          <dd>{{ orderStatusLabel(order) }}</dd>
        </div>
      </dl>

      <div class="print-section">
        <h2 class="print-section-title">收货信息</h2>
        <dl v-if="order.receiverName || order.receiverPhone || order.shippingAddress" class="print-meta">
          <div class="print-meta-row">
            <dt>收货人</dt>
            <dd>{{ order.receiverName || '未记录' }}</dd>
          </div>
          <div class="print-meta-row">
            <dt>联系电话</dt>
            <dd>{{ order.receiverPhone || '未记录' }}</dd>
          </div>
          <div class="print-meta-row">
            <dt>收货地址</dt>
            <dd>{{ order.shippingAddress || '未记录' }}</dd>
          </div>
        </dl>
        <p v-else>历史订单未记录收货信息</p>
      </div>

      <div v-if="order.buyerRemark" class="print-section">
        <h2 class="print-section-title">订单备注</h2>
        <p class="print-remark">{{ order.buyerRemark }}</p>
      </div>

      <table class="print-table">
        <thead>
          <tr>
            <th scope="col" class="print-align-left">书名</th>
            <th scope="col" class="print-align-left">作者</th>
            <th scope="col" class="print-align-right">单价</th>
            <th scope="col" class="print-align-right">数量</th>
            <th scope="col" class="print-align-right">小计</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in order.items" :key="item.id">
            <td>{{ item.bookName }}</td>
            <td>{{ item.author }}</td>
            <td class="print-align-right">¥{{ formatPrice(item.unitPrice) }}</td>
            <td class="print-align-right">{{ item.quantity }}</td>
            <td class="print-align-right">¥{{ formatPrice(item.subtotal) }}</td>
          </tr>
        </tbody>
      </table>

      <div class="print-total">
        <span>{{ order.discountAmount > 0 ? '实付合计' : '合计总价' }}</span>
        <strong>¥{{ formatPrice(order.price) }}</strong>
      </div>
      <p v-if="order.discountAmount > 0" class="print-footnote">
        已使用优惠券{{ order.couponName ? `「${order.couponName}」` : '' }}，优惠 ¥{{ formatPrice(order.discountAmount) }}
      </p>

      <p class="print-footnote">本清单由系统根据订单数据生成，仅作留底。</p>
    </section>
  </div>
</template>
