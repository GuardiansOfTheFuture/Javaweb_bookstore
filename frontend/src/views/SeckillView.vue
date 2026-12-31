<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, coverUrl, formatPrice, parseBookstoreDate } from '@/api/client'
import type { SeckillActivityView } from '@/api/types'
import EmptyState from '@/components/EmptyState.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'
import { newRequestId } from '@/utils/ai'

const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()

const activities = ref<SeckillActivityView[]>([])
const loading = ref(true)
const loadError = ref('')
const nowMs = ref(Date.now())
const serverOffsetMs = ref(0)
const busyId = ref<string | null>(null)
const requestNote = ref('')
let ticker: number | undefined
let disposed = false

const serverNow = computed(() => new Date(nowMs.value + serverOffsetMs.value))

function statusOf(activity: SeckillActivityView): string {
  const now = serverNow.value.getTime()
  const start = parseBookstoreDate(activity.startsAt)?.getTime() ?? 0
  const end = parseBookstoreDate(activity.endsAt)?.getTime() ?? 0
  if (activity.status === 'INACTIVE') return 'INACTIVE'
  if (now >= end) return 'ENDED'
  if (now < start) return 'UPCOMING'
  if (activity.stockLeft <= 0) return 'SOLD_OUT'
  return 'ONGOING'
}

function statusLabel(activity: SeckillActivityView): string {
  return {
    UPCOMING: '即将开始',
    ONGOING: '抢购中',
    SOLD_OUT: '已售罄',
    ENDED: '已结束',
    INACTIVE: '已停用',
  }[statusOf(activity)] || activity.statusLabel
}

function pad(value: number): string {
  return String(Math.max(0, value)).padStart(2, '0')
}

function countdown(activity: SeckillActivityView): string {
  const now = serverNow.value.getTime()
  const start = parseBookstoreDate(activity.startsAt)?.getTime() ?? 0
  const end = parseBookstoreDate(activity.endsAt)?.getTime() ?? 0
  const diff = statusOf(activity) === 'UPCOMING' ? start - now : end - now
  if (statusOf(activity) !== 'UPCOMING' && statusOf(activity) !== 'ONGOING') return ''
  const total = Math.max(0, Math.floor(diff / 1000))
  const days = Math.floor(total / 86400)
  const hours = Math.floor((total % 86400) / 3600)
  const minutes = Math.floor((total % 3600) / 60)
  const seconds = total % 60
  const clock = `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
  return statusOf(activity) === 'UPCOMING'
    ? `距开始 ${days > 0 ? `${days} 天 ` : ''}${clock}`
    : `距结束 ${days > 0 ? `${days} 天 ` : ''}${clock}`
}

function progressPercent(activity: SeckillActivityView): number {
  if (activity.totalStock <= 0) return 0
  return Math.min(100, Math.max(0, Math.round((activity.soldCount / activity.totalStock) * 100)))
}

function buttonLabel(activity: SeckillActivityView): string {
  const status = statusOf(activity)
  if (status === 'UPCOMING') return '即将开始'
  if (status === 'SOLD_OUT') return '已售罄'
  if (status === 'ENDED') return '已结束'
  if (status === 'INACTIVE') return '已停用'
  if (busyId.value === activity.id) return '排队中…'
  return auth.isAuthenticated ? '立即抢购' : '登录后抢购'
}

async function load() {
  if (!activities.value.length) loading.value = true
  loadError.value = ''
  try {
    const data = await api.seckillActivities()
    if (disposed) return
    activities.value = data.items
    const serverTime = parseBookstoreDate(data.serverTime)?.getTime()
    if (serverTime) serverOffsetMs.value = serverTime - Date.now()
  } catch (e) {
    if (disposed) return
    loadError.value = e instanceof Error ? e.message : '秒杀活动加载失败，请稍后重试'
  } finally {
    if (!disposed) loading.value = false
  }
}

function sleep(ms: number) {
  return new Promise(resolve => window.setTimeout(resolve, ms))
}

async function purchase(activity: SeckillActivityView) {
  if (busyId.value) return
  if (!auth.isAuthenticated) {
    toast.show('登录后才能参与秒杀')
    router.push({ path: '/login', query: { redirect: '/seckill' } })
    return
  }
  if (statusOf(activity) !== 'ONGOING') return
  const requestId = newRequestId()
  busyId.value = activity.id
  requestNote.value = `正在为你锁定《${activity.bookName}》，请稍候…`
  try {
    let state = await api.seckillPurchase(activity.id, requestId, 1)
    for (let attempt = 0; attempt < 90 && !disposed; attempt++) {
      if (state.status === 'SUCCESS' && state.orderId) {
        requestNote.value = '下单成功，正在前往订单…'
        toast.show('秒杀成功，订单已创建')
        await load()
        router.push(`/orders/${state.orderId}`)
        return
      }
      if (state.status === 'FAILED') {
        toast.show(state.message || '秒杀失败，请稍后重试', 'error')
        requestNote.value = ''
        await load()
        return
      }
      await sleep(400)
      if (disposed) return
      try {
        state = await api.seckillStatus(requestId)
      } catch {
        // 状态轮询遇到一次网络抖动时继续重试；连续失败由外层 36 秒上限兜底。
        if (attempt > 85) throw new Error('查询秒杀结果超时，请到「我的订单」确认是否已下单')
      }
    }
    if (!disposed) {
      toast.show('排队人数较多，请稍后到「我的订单」确认结果', 'error')
      await load()
    }
  } catch (e) {
    if (!disposed) {
      toast.show(e instanceof Error ? e.message : '抢购失败，请稍后重试', 'error')
      await load()
    }
  } finally {
    if (!disposed) {
      busyId.value = null
      requestNote.value = ''
    }
  }
}

onMounted(() => {
  void load()
  ticker = window.setInterval(() => { nowMs.value = Date.now() }, 500)
})

onBeforeUnmount(() => {
  disposed = true
  if (ticker) window.clearInterval(ticker)
})
</script>

<template>
  <div>
    <div class="mt-1 flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 class="text-2xl font-semibold tracking-tight">限时秒杀</h1>
        <p class="mt-1 text-sm text-muted">限量好书，一人限购；下单结果实时可查。</p>
      </div>
      <p class="flex items-center gap-2 text-xs text-muted">
        <span class="h-1.5 w-1.5 rounded-full bg-preview-teal"></span>
        库存实时更新
      </p>
    </div>

    <div
      v-if="requestNote"
      class="mt-5 flex items-center gap-2.5 rounded-xl border border-line bg-surface px-4 py-3 text-sm text-ink"
      role="status"
    >
      <span class="h-3 w-3 shrink-0 animate-spin rounded-full border-2 border-accent-muted/30 border-t-accent-muted"></span>
      {{ requestNote }}
    </div>

    <div v-if="loading" class="mt-6 grid grid-cols-1 gap-4 xl:grid-cols-2">
      <div v-for="n in 4" :key="n" class="card-surface flex gap-5 p-5 sm:p-6">
        <div class="skeleton h-44 w-32 shrink-0 rounded-md"></div>
        <div class="flex-1 space-y-3 py-1">
          <div class="skeleton h-4 w-20"></div>
          <div class="skeleton h-6 w-3/4"></div>
          <div class="skeleton h-4 w-full"></div>
          <div class="skeleton h-9 w-32"></div>
        </div>
      </div>
    </div>

    <div v-else-if="loadError" class="mt-6 rounded-xl border border-line bg-surface px-5 py-8 text-center">
      <p class="text-sm text-muted">{{ loadError }}</p>
      <button type="button" class="btn-ghost mt-4" @click="load()">重新加载</button>
    </div>

    <EmptyState
      v-else-if="!activities.length"
      title="暂时没有进行中的秒杀"
      description="活动开始后会出现在这里。也可以先逛逛书目，或者去领券中心看看。"
      class="mt-6"
    >
      <RouterLink to="/" class="btn-primary">去逛书目</RouterLink>
      <RouterLink v-if="auth.isAdmin" to="/admin/marketing" class="btn-ghost">去运营台创建活动</RouterLink>
      <RouterLink v-else to="/coupons" class="btn-ghost">去领券中心</RouterLink>
    </EmptyState>

    <div v-else class="mt-6 grid grid-cols-1 gap-4 xl:grid-cols-2">
      <article
        v-for="a in activities"
        :key="a.id"
        class="card-surface grid grid-cols-[104px_minmax(0,1fr)] gap-4 p-4 sm:grid-cols-[144px_minmax(0,1fr)] sm:gap-6 sm:p-6"
      >
        <RouterLink :to="`/books/${a.bookId}`" class="block aspect-[3/4] overflow-hidden rounded-md bg-canvas">
          <img
            v-if="coverUrl(a.image)"
            :src="coverUrl(a.image)"
            :alt="`《${a.bookName}》封面`"
            class="h-full w-full object-cover"
          />
          <div v-else class="flex h-full w-full items-center justify-center font-display text-accent-muted">书</div>
        </RouterLink>

        <div class="flex min-w-0 flex-col">
          <div class="flex items-center justify-between gap-2">
            <span class="text-xs font-medium" :class="statusOf(a) === 'ONGOING' ? 'text-preview-teal-text' : 'text-muted'">{{ statusLabel(a) }}</span>
            <span v-if="a.perUserLimit > 1" class="text-[11px] text-muted">每人限购 {{ a.perUserLimit }} 本</span>
          </div>
          <RouterLink :to="`/books/${a.bookId}`" class="mt-1.5 font-display text-lg font-semibold leading-snug text-ink hover:text-accent-muted transition sm:text-xl">
            {{ a.title }}
          </RouterLink>
          <p class="mt-1 text-xs text-muted">《{{ a.bookName }}》 · {{ a.author }}</p>
          <p v-if="a.description" class="mt-2 line-clamp-2 text-xs leading-relaxed text-muted">{{ a.description }}</p>

          <div class="mt-4 flex flex-wrap items-end gap-x-2.5 gap-y-1">
            <span class="font-display text-[28px] font-bold leading-none tracking-tight text-brand-text tabular-nums">¥{{ formatPrice(a.seckillPrice) }}</span>
            <span class="pb-0.5 text-xs text-muted line-through tabular-nums">¥{{ formatPrice(a.originalPrice) }}</span>
            <span class="pb-0.5 text-xs text-preview-teal-text tabular-nums">已抢 {{ a.soldCount }} / {{ a.totalStock }} 本</span>
          </div>

          <div class="mt-3 h-1 w-full overflow-hidden rounded-full bg-mist">
            <div class="h-full rounded-full bg-accent-muted transition-all duration-500" :style="{ width: `${progressPercent(a)}%` }"></div>
          </div>

          <div class="mt-auto flex flex-wrap items-center justify-between gap-3 pt-4">
            <span class="text-xs text-muted tabular-nums">{{ countdown(a) || (statusOf(a) === 'ONGOING' ? '剩余 ' + a.stockLeft + ' 本' : '本场已结束') }}</span>
            <button
              type="button"
              class="btn-primary min-w-[112px] !px-4 !py-2.5"
              :disabled="busyId !== null || statusOf(a) !== 'ONGOING'"
              @click="purchase(a)"
            >
              {{ buttonLabel(a) }}
            </button>
          </div>
        </div>
      </article>
    </div>

    <p class="mt-6 text-xs leading-relaxed text-muted">
      秒杀订单按活动价独立结算，不叠加优惠券；活动进行中取消订单，库存与限购额度会归还活动池，可再次抢购。
    </p>
  </div>
</template>
