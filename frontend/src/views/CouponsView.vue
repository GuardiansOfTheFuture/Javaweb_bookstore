<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api, formatDate, formatPrice } from '@/api/client'
import type { CouponView, UserCouponView } from '@/api/types'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()

type MainTab = 'center' | 'mine'
type MineFilter = 'ALL' | 'UNUSED' | 'USED' | 'EXPIRED'

const mainTab = ref<MainTab>('center')
const mineFilter = ref<MineFilter>('ALL')
const coupons = ref<CouponView[]>([])
const mine = ref<UserCouponView[]>([])
const loading = ref(true)
const loadError = ref('')
const loadedOnce = ref(false)
const mineLoading = ref(false)
const mineLoadError = ref('')
const mineLoadedOnce = ref(false)
const claimingId = ref<string | null>(null)

const myCounts = computed<Record<string, number>>(() => {
  const counts: Record<string, number> = {}
  for (const item of mine.value) {
    if (item.status === 'EXPIRED') continue
    counts[item.couponId] = (counts[item.couponId] || 0) + 1
  }
  return counts
})
const filteredMine = computed(() => mineFilter.value === 'ALL'
  ? mine.value
  : mine.value.filter(item => item.status === mineFilter.value))
const unusedCount = computed(() => mine.value.filter(item => item.usable).length)
const mineFilters: { key: MineFilter; label: string }[] = [
  { key: 'ALL', label: '全部' },
  { key: 'UNUSED', label: '未使用' },
  { key: 'USED', label: '已使用' },
  { key: 'EXPIRED', label: '已过期' },
]

function valueText(c: { type: string; value: number }): string {
  if (c.type === 'PERCENT') {
    const discount = Math.round(c.value * 100) / 10
    return `${Number.isInteger(discount) ? discount : discount.toFixed(1)}折`
  }
  const value = Math.round(c.value * 100) / 100
  return `¥${Number.isInteger(value) ? value : value.toFixed(2)}`
}

function thresholdText(c: { thresholdAmount: number }): string {
  return c.thresholdAmount > 0 ? `满 ¥${formatPrice(c.thresholdAmount)} 可用` : '无门槛使用'
}

function claimedText(c: CouponView): string {
  const owned = myCounts.value[c.id] || 0
  if (owned >= c.perUserLimit) return c.perUserLimit > 1 ? `已领取 ${owned}/${c.perUserLimit}` : '已领取'
  return owned > 0 ? `再领一张（${owned}/${c.perUserLimit}）` : '立即领取'
}

function claimDisabled(c: CouponView): boolean {
  return c.phase !== 'CLAIMABLE' || (myCounts.value[c.id] || 0) >= c.perUserLimit || claimingId.value !== null
}

let availableSeq = 0
let mineSeq = 0

async function loadAvailable() {
  const seq = ++availableSeq
  loading.value = true
  try {
    const res = await api.couponsAvailable()
    if (seq !== availableSeq) return
    coupons.value = res
    loadedOnce.value = true
    loadError.value = ''
  } catch (e) {
    if (seq !== availableSeq) return
    // 常驻 loadError：首载失败整页错误态，刷新失败保留旧券并上方明示+重试
    loadError.value = e instanceof Error ? e.message : '优惠券加载失败，请稍后重试'
  } finally {
    if (seq === availableSeq) loading.value = false
  }
}

async function loadMine() {
  if (!auth.isAuthenticated) {
    mine.value = []
    mineLoadedOnce.value = false
    mineLoadError.value = ''
    return
  }
  const seq = ++mineSeq
  mineLoading.value = true
  try {
    const res = await api.myCoupons()
    if (seq !== mineSeq) return
    mine.value = res
    mineLoadedOnce.value = true
    mineLoadError.value = ''
  } catch (e) {
    if (seq !== mineSeq) return
    // 常驻 mineLoadError：首载失败不伪装空券包，刷新失败保留旧券包并上方明示+重试，不只靠 toast
    mineLoadError.value = e instanceof Error ? e.message : '我的优惠券加载失败，请稍后重试'
  } finally {
    if (seq === mineSeq) mineLoading.value = false
  }
}

async function claim(c: CouponView) {
  if (claimDisabled(c)) return
  if (!auth.isAuthenticated) {
    toast.show('登录后才能领取优惠券')
    router.push({ path: '/login', query: { redirect: '/coupons' } })
    return
  }
  claimingId.value = c.id
  try {
    await api.claimCoupon(c.id)
    toast.show('领取成功，已放入你的券包')
    await Promise.all([loadAvailable(), loadMine()])
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '领取失败，请稍后重试', 'error')
    await loadAvailable()
  } finally {
    claimingId.value = null
  }
}

onMounted(() => {
  void loadAvailable()
  void loadMine()
})

watch(() => auth.isAuthenticated, () => { void loadMine() })
</script>

<template>
  <div>
    <div class="mt-1 flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 class="text-2xl font-semibold tracking-tight">领券中心</h1>
        <p class="mt-1 text-sm text-muted">先领券，再挑书；结算时自动按最优可用券重算。</p>
      </div>
      <p v-if="auth.isAuthenticated && unusedCount" class="text-xs text-muted tabular-nums">你有 {{ unusedCount }} 张券可使用</p>
    </div>

    <div class="mt-6 flex items-center gap-7 border-b border-line/60">
      <button
        type="button"
        class="relative pb-3 text-sm font-medium transition rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
        :class="mainTab === 'center' ? 'text-ink' : 'text-muted hover:text-ink'"
        :aria-current="mainTab === 'center' ? 'page' : undefined"
        @click="mainTab = 'center'"
      >
        领券中心
        <span v-if="mainTab === 'center'" class="absolute inset-x-0 -bottom-px h-0.5 bg-brand"></span>
      </button>
      <button
        type="button"
        class="relative pb-3 text-sm font-medium transition rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
        :class="mainTab === 'mine' ? 'text-ink' : 'text-muted hover:text-ink'"
        :aria-current="mainTab === 'mine' ? 'page' : undefined"
        @click="mainTab = 'mine'"
      >
        我的券包<span v-if="mine.length" class="ml-1 text-xs text-muted tabular-nums">{{ mine.length }}</span>
        <span v-if="mainTab === 'mine'" class="absolute inset-x-0 -bottom-px h-0.5 bg-brand"></span>
      </button>
    </div>

    <!-- 领券中心 -->
    <div v-if="mainTab === 'center'" class="mt-6">
      <p v-if="loadedOnce && loadError" role="status" class="mb-5 text-xs text-muted leading-relaxed">
        优惠券列表刷新失败（{{ loadError }}），以下为上次加载的内容。
        <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="loading" @click="loadAvailable">重新加载</button>
      </p>
      <div v-if="loading && !loadedOnce" class="grid grid-cols-1 gap-4 lg:grid-cols-2" aria-busy="true"><span class="sr-only" role="status">优惠券加载中</span>
        <div v-for="n in 4" :key="n" class="skeleton h-40 rounded-xl"></div>
      </div>
      <div v-else-if="loadError && !loadedOnce" class="py-5">
        <p class="text-sm text-muted">{{ loadError }}</p>
        <button type="button" class="btn-ghost mt-4" @click="loadAvailable">重新加载</button>
      </div>
      <div v-else-if="!coupons.length" class="py-5">
        <p class="text-sm text-muted">暂时没有可领取的优惠券，稍后再来看看。</p>
      </div>
      <div v-else class="grid grid-cols-1 gap-4 xl:grid-cols-2">
        <article v-for="c in coupons" :key="c.id" class="card-surface flex min-h-[164px] overflow-hidden">
          <div class="flex w-[112px] shrink-0 flex-col items-center justify-center border-r border-dashed border-line/60 bg-brand-soft/60 px-3 text-center sm:w-[136px]">
            <span v-if="c.type === 'FIXED'" class="font-display text-[32px] font-bold leading-none tracking-tight text-brand-text tabular-nums">{{ valueText(c) }}</span>
            <span v-else class="font-display text-[30px] font-bold leading-none tracking-tight text-brand-text tabular-nums">{{ valueText(c) }}</span>
            <span class="mt-2 text-xs text-muted">{{ thresholdText(c) }}</span>
          </div>
          <div class="flex min-w-0 flex-1 flex-col p-4 sm:p-5">
            <div class="flex items-start justify-between gap-3">
              <h2 class="font-display text-base font-semibold leading-snug text-ink">{{ c.name }}</h2>
              <span class="shrink-0 text-xs" :class="c.phase === 'CLAIMABLE' ? 'text-preview-teal-text' : 'text-muted'">{{ c.phaseLabel }}</span>
            </div>
            <p class="mt-1.5 line-clamp-2 text-xs leading-relaxed text-muted">{{ c.description || '结算时满足使用门槛即可抵扣' }}</p>
            <div class="mt-auto flex flex-wrap items-end justify-between gap-3 pt-3">
              <div class="text-xs leading-relaxed text-muted tabular-nums">
                <p>有效期至 {{ formatDate(c.validUntil) }} · 剩 {{ c.remainingCount }} 张</p>
                <p>每人限领 {{ c.perUserLimit }} 张</p>
              </div>
              <button
                type="button"
                class="btn-primary min-w-[104px] !px-4 !py-2 !text-xs"
                :disabled="claimDisabled(c)"
                :aria-busy="claimingId === c.id"
                :aria-label="`领取优惠券「${c.name}」`"
                @click="claim(c)"
              >
                {{ claimingId === c.id ? '领取中…' : c.phase === 'CLAIMABLE' ? claimedText(c) : c.phaseLabel }}
              </button>
            </div>
          </div>
        </article>
      </div>
      <p class="mt-5 text-xs leading-relaxed text-muted">优惠券仅用于普通购物车订单，秒杀订单按活动价独立结算，不叠加优惠券。</p>
    </div>

    <!-- 我的券包 -->
    <div v-else class="mt-6">
      <div v-if="!auth.isAuthenticated" class="py-5">
        <p class="text-sm text-muted">登录后查看已领取的优惠券。</p>
        <RouterLink :to="{ path: '/login', query: { redirect: '/coupons' } }" class="btn-primary mt-4">登录查看</RouterLink>
      </div>
      <template v-else>
        <div class="flex flex-wrap items-center gap-x-5 gap-y-2 text-sm">
          <button
            v-for="f in mineFilters"
            :key="f.key"
            type="button"
            class="pb-1.5 transition rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
            :class="mineFilter === f.key ? 'font-semibold text-ink underline decoration-brand decoration-2 underline-offset-4' : 'text-muted hover:text-ink'"
            :aria-pressed="mineFilter === f.key"
            @click="mineFilter = f.key"
          >{{ f.label }}</button>
        </div>

        <p v-if="mineLoadedOnce && mineLoadError" role="status" class="mt-5 text-xs text-muted leading-relaxed">
          券包刷新失败（{{ mineLoadError }}），以下为上次加载的内容。
          <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="mineLoading" @click="loadMine">重新加载</button>
        </p>
        <div v-if="mineLoading && !mineLoadedOnce" class="mt-5 grid grid-cols-1 gap-4 xl:grid-cols-2" aria-busy="true"><span class="sr-only" role="status">券包加载中</span>
          <div v-for="n in 2" :key="n" class="skeleton h-36 rounded-xl"></div>
        </div>
        <div v-else-if="mineLoadError && !mineLoadedOnce" class="mt-5 py-5">
          <p class="text-sm text-muted">券包加载失败：{{ mineLoadError }}</p>
          <button type="button" class="btn-ghost mt-4" @click="loadMine">重新加载</button>
        </div>
        <div v-else-if="!filteredMine.length" class="mt-5 py-5">
          <p class="text-sm text-muted">{{ mineFilter === 'ALL' ? '券包还是空的，去领券中心看看。' : '这个分类下暂时没有优惠券。' }}</p>
          <button v-if="mineFilter === 'ALL'" type="button" class="btn-ghost mt-4" @click="mainTab = 'center'">去领券中心</button>
        </div>
        <div v-else class="mt-5 grid grid-cols-1 gap-4 xl:grid-cols-2">
          <article
            v-for="u in filteredMine"
            :key="u.id"
            class="card-surface flex min-h-[150px] overflow-hidden"
            :class="{ 'opacity-60': !u.usable }"
          >
            <div class="flex w-[112px] shrink-0 flex-col items-center justify-center border-r border-dashed border-line/60 bg-canvas px-3 text-center sm:w-[130px]">
              <span class="font-display text-[28px] font-bold leading-none tracking-tight text-brand-text tabular-nums">{{ valueText(u) }}</span>
              <span class="mt-2 text-xs text-muted">{{ thresholdText(u) }}</span>
            </div>
            <div class="flex min-w-0 flex-1 flex-col p-4 sm:p-5">
              <div class="flex items-start justify-between gap-3">
                <h2 class="font-display text-base font-semibold leading-snug text-ink">{{ u.name }}</h2>
                <span class="shrink-0 text-xs" :class="u.usable ? 'text-preview-teal-text' : 'text-muted'">{{ u.statusLabel }}</span>
              </div>
              <p class="mt-1.5 text-xs leading-relaxed text-muted tabular-nums">有效期至 {{ formatDate(u.expiresAt) }}</p>
              <div class="mt-auto flex items-center justify-between gap-3 pt-3">
                <span class="text-xs text-muted tabular-nums">领于 {{ formatDate(u.receivedAt) }}</span>
                <RouterLink v-if="u.usable" to="/cart" :aria-label="`去购物车使用优惠券「${u.name}」`" class="btn-primary !px-4 !py-2 !text-xs">去使用</RouterLink>
                <RouterLink v-else-if="u.status === 'USED' && u.orderId" :to="`/orders/${u.orderId}`" class="text-xs text-accent-muted hover:underline underline-offset-2 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">查看订单</RouterLink>
              </div>
            </div>
          </article>
        </div>
      </template>
    </div>
  </div>
</template>
