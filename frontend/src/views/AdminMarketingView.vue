<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { api, formatDateTime, formatPrice, parseBookstoreDate } from '@/api/client'
import type { Book, CouponView, SeckillActivityView } from '@/api/types'
import { useToastStore } from '@/stores/toast'

type Tab = 'seckill' | 'coupons'

const toast = useToastStore()
const tab = ref<Tab>('seckill')
const books = ref<Book[]>([])
const seckillList = ref<SeckillActivityView[]>([])
const couponList = ref<CouponView[]>([])
const loading = ref(true)
const loadError = ref('')
/** 首次加载成功标记：之后刷新（创建/关停后）保留已有内容，骨架/整页错误只留首次加载 */
const loadedOnce = ref(false)
let loadSeq = 0
const seckillSaving = ref(false)
const couponSaving = ref(false)
const closingId = ref<string | null>(null)

function toLocalInput(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function defaultSeckillTimes() {
  const start = new Date(Date.now() + 5 * 60_000)
  const end = new Date(Date.now() + 24 * 60 * 60_000)
  return { start: toLocalInput(start), end: toLocalInput(end) }
}

const nowPlus = (() => {
  const start = new Date()
  const end = new Date(Date.now() + 365 * 24 * 60 * 60_000)
  return { start: toLocalInput(start), end: toLocalInput(end) }
})()

const seckillForm = reactive({
  bookId: '',
  title: '',
  description: '',
  seckillPrice: '',
  totalStock: '3',
  perUserLimit: '1',
  startsAt: defaultSeckillTimes().start,
  endsAt: defaultSeckillTimes().end,
})

const couponForm = reactive({
  name: '',
  description: '',
  type: 'FIXED' as 'FIXED' | 'PERCENT',
  thresholdAmount: '80',
  value: '10',
  totalCount: '200',
  perUserLimit: '1',
  validFrom: nowPlus.start,
  validUntil: nowPlus.end,
})

const selectedBook = computed(() => books.value.find(b => b.id === seckillForm.bookId) || null)
const seckillPreviewStock = computed(() => Number(seckillForm.totalStock) || 0)

function resetSeckillPriceHint() {
  if (selectedBook.value) {
    if (!seckillForm.title.trim()) seckillForm.title = `《${selectedBook.value.name}》限时秒杀`
    const suggested = Math.max(0.01, Math.round(selectedBook.value.price * 0.6 * 100) / 100)
    if (!seckillForm.seckillPrice) seckillForm.seckillPrice = String(suggested)
    if (selectedBook.value.stock && Number(seckillForm.totalStock) > selectedBook.value.stock) {
      seckillForm.totalStock = String(selectedBook.value.stock)
    }
  }
}

function onTypeChange() {
  couponForm.value = couponForm.type === 'PERCENT' ? '8.5' : '10'
}

async function loadAll() {
  const seq = ++loadSeq
  loading.value = true
  loadError.value = ''
  try {
    const [bookPage, seckills, coupons] = await Promise.all([
      api.adminBooks(1, 50),
      api.adminSeckillActivities(),
      api.adminCoupons(),
    ])
    if (seq !== loadSeq) return
    loadedOnce.value = true
    books.value = bookPage.items
    seckillList.value = seckills
    couponList.value = coupons
    if (!seckillForm.bookId && books.value.length) {
      const candidate = books.value.find(b => (b.stock ?? 0) > 0) || books.value[0]
      seckillForm.bookId = candidate.id
      resetSeckillPriceHint()
    }
  } catch (e) {
    if (seq !== loadSeq) return
    loadError.value = e instanceof Error ? e.message : '营销数据加载失败，请稍后重试'
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

function secKillCanClose(a: SeckillActivityView): boolean {
  // 未开始可关停归还全部预占；已结束可关停结算归还未售库存；进行中不中途关停
  const start = parseBookstoreDate(a.startsAt)?.getTime() ?? 0
  const end = parseBookstoreDate(a.endsAt)?.getTime() ?? 0
  return (a.statusLabel === '即将开始' && Date.now() < start)
    || (a.statusLabel === '已结束' && Date.now() >= end)
}

async function createSeckill() {
  if (seckillSaving.value) return
  const price = Number(seckillForm.seckillPrice)
  const stock = Number(seckillForm.totalStock)
  const limit = Number(seckillForm.perUserLimit)
  if (!seckillForm.bookId) return toast.show('请选择秒杀图书', 'error')
  if (seckillForm.title.trim().length < 2) return toast.show('请填写活动标题（至少 2 个字）', 'error')
  if (!Number.isFinite(price) || price <= 0) return toast.show('请填写正确的秒杀价', 'error')
  if (!Number.isInteger(stock) || stock < 1) return toast.show('秒杀库存至少为 1 本', 'error')
  if (!Number.isInteger(limit) || limit < 1 || limit > stock) return toast.show('每人限购需为 1 到总库存之间的整数', 'error')
  if (!seckillForm.startsAt || !seckillForm.endsAt) return toast.show('请选择开始和结束时间', 'error')
  if (new Date(seckillForm.endsAt).getTime() <= new Date(seckillForm.startsAt).getTime()) {
    return toast.show('结束时间必须晚于开始时间', 'error')
  }
  seckillSaving.value = true
  try {
    await api.createSeckillActivity({
      bookId: seckillForm.bookId,
      title: seckillForm.title.trim(),
      description: seckillForm.description.trim() || undefined,
      seckillPrice: price,
      totalStock: stock,
      perUserLimit: limit,
      startsAt: seckillForm.startsAt,
      endsAt: seckillForm.endsAt,
    })
    toast.show('秒杀活动已创建，库存已预占')
    seckillForm.title = ''
    seckillForm.description = ''
    seckillForm.seckillPrice = ''
    const times = defaultSeckillTimes()
    seckillForm.startsAt = times.start
    seckillForm.endsAt = times.end
    resetSeckillPriceHint()
    await loadAll()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '创建秒杀活动失败', 'error')
  } finally {
    seckillSaving.value = false
  }
}

async function closeSeckill(a: SeckillActivityView) {
  if (closingId.value) return
  const hint = a.statusLabel === '已结束'
    ? '活动已结束，未售出的秒杀库存将归还图书库存。'
    : '尚未开始的秒杀预占库存将全部归还图书库存。'
  if (!window.confirm(`关停「${a.title}」？${hint}`)) return
  closingId.value = a.id
  try {
    await api.closeSeckillActivity(a.id)
    toast.show('活动已关停，预占库存已归还')
    await loadAll()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '关停失败，请稍后重试', 'error')
  } finally {
    closingId.value = null
  }
}

async function createCoupon() {
  if (couponSaving.value) return
  const threshold = Number(couponForm.thresholdAmount)
  const rawValue = Number(couponForm.value)
  const total = Number(couponForm.totalCount)
  const limit = Number(couponForm.perUserLimit)
  if (couponForm.name.trim().length < 2) return toast.show('请填写优惠券名称（至少 2 个字）', 'error')
  if (!Number.isFinite(threshold) || threshold < 0) return toast.show('请填写正确的使用门槛', 'error')
  if (!Number.isFinite(rawValue) || rawValue <= 0) return toast.show('请填写正确的优惠面值', 'error')
  if (couponForm.type === 'PERCENT' && rawValue >= 10) return toast.show('折扣需大于 0 且小于 10 折', 'error')
  if (couponForm.type === 'FIXED' && threshold > 0 && rawValue >= threshold) {
    return toast.show('满减金额应小于使用门槛', 'error')
  }
  if (!Number.isInteger(total) || total < 1) return toast.show('发放总量至少为 1 张', 'error')
  if (!Number.isInteger(limit) || limit < 1 || limit > total) return toast.show('每人限领需为 1 到发放总量之间的整数', 'error')
  if (!couponForm.validFrom || !couponForm.validUntil) return toast.show('请选择生效和失效时间', 'error')
  if (new Date(couponForm.validUntil).getTime() <= new Date(couponForm.validFrom).getTime()) {
    return toast.show('失效时间必须晚于生效时间', 'error')
  }
  couponSaving.value = true
  try {
    await api.createCoupon({
      name: couponForm.name.trim(),
      description: couponForm.description.trim() || undefined,
      type: couponForm.type,
      thresholdAmount: threshold,
      value: couponForm.type === 'PERCENT' ? rawValue / 10 : rawValue,
      totalCount: total,
      perUserLimit: limit,
      validFrom: couponForm.validFrom,
      validUntil: couponForm.validUntil,
    })
    toast.show('优惠券已创建并开始发放')
    couponForm.name = ''
    couponForm.description = ''
    await loadAll()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '创建优惠券失败', 'error')
  } finally {
    couponSaving.value = false
  }
}

function couponValueLabel(c: { type: string; value: number }): string {
  if (c.type === 'PERCENT') return `${Math.round(c.value * 1000) / 100} 折`
  return `减 ¥${formatPrice(c.value)}`
}

onMounted(() => { void loadAll() })
</script>

<template>
  <div>
    <div class="mt-1 flex flex-wrap items-end justify-between gap-4">
      <div>
        <RouterLink to="/admin" class="text-xs text-muted hover:text-ink transition rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">← 返回运营台</RouterLink>
        <h1 class="mt-2 text-2xl font-semibold tracking-tight">营销中心</h1>
        <p class="mt-1 text-sm text-muted">创建秒杀活动、发放优惠券；所有写操作只追加审计记录。</p>
      </div>
      <div class="flex items-center gap-6 text-sm">
        <button
          type="button"
          class="relative pb-2 font-medium transition rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
          :class="tab === 'seckill' ? 'text-ink' : 'text-muted hover:text-ink'"
          :aria-current="tab === 'seckill' ? 'page' : undefined"
          @click="tab = 'seckill'"
        >秒杀活动<span v-if="tab === 'seckill'" class="absolute inset-x-0 -bottom-px h-0.5 bg-brand"></span></button>
        <button
          type="button"
          class="relative pb-2 font-medium transition rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
          :class="tab === 'coupons' ? 'text-ink' : 'text-muted hover:text-ink'"
          :aria-current="tab === 'coupons' ? 'page' : undefined"
          @click="tab = 'coupons'"
        >优惠券发放<span v-if="tab === 'coupons'" class="absolute inset-x-0 -bottom-px h-0.5 bg-brand"></span></button>
      </div>
    </div>

    <div v-if="loading && !loadedOnce" class="mt-6 grid grid-cols-1 gap-6 xl:grid-cols-[380px_minmax(0,1fr)]" aria-busy="true">
      <span class="sr-only" role="status">加载营销中心中…</span>
      <div class="skeleton h-[420px] rounded-xl" aria-hidden="true"></div>
      <div class="skeleton h-[420px] rounded-xl" aria-hidden="true"></div>
    </div>
    <div v-else-if="loadError && !loadedOnce" class="mt-6 px-1 py-8" role="alert">
      <p class="text-sm text-muted break-words">营销数据加载失败：{{ loadError }}</p>
      <button type="button" class="btn-ghost mt-4" :disabled="loading" @click="loadAll">重新加载</button>
    </div>
    <p v-if="loadedOnce && loadError" role="status" class="mt-6 text-xs text-muted leading-relaxed">
      营销数据刷新失败（{{ loadError }}），以下为上次加载的内容，刚完成的操作可能尚未显示。
      <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="loading" @click="loadAll">重新加载</button>
    </p>

    <!-- 秒杀活动 -->
    <div v-if="loadedOnce && tab === 'seckill'" class="mt-6 grid grid-cols-1 items-start gap-6 xl:grid-cols-[380px_minmax(0,1fr)]">
      <form class="card-surface p-5 sm:p-6" :aria-busy="seckillSaving" @submit.prevent="createSeckill">
        <fieldset class="space-y-4 min-w-0" :disabled="seckillSaving">
        <div>
          <h2 class="font-display text-lg font-semibold">新建秒杀活动</h2>
          <p class="mt-1 text-xs text-muted">创建时会从图书库存中预占秒杀库存，关停未开始或已结束的活动会归还未售库存。</p>
        </div>
        <div>
          <label for="seckill-book" class="label-text">秒杀图书</label>
          <select id="seckill-book" name="seckillBook" v-model="seckillForm.bookId" class="input-field !py-2.5 text-sm" @change="resetSeckillPriceHint">
            <option value="" disabled>请选择图书</option>
            <option v-for="b in books" :key="b.id" :value="b.id" :disabled="b.stock !== null && b.stock <= 0">
              {{ b.name }} · 库存 {{ b.stock ?? '未知' }} · ¥{{ formatPrice(b.price) }}
            </option>
          </select>
        </div>
        <div>
          <label for="seckill-title" class="label-text">活动标题</label>
          <input id="seckill-title" name="seckillTitle" v-model="seckillForm.title" maxlength="80" class="input-field !py-2.5 text-sm" placeholder="如：年末好书限时秒杀" />
        </div>
        <div>
          <label for="seckill-desc" class="label-text">活动说明（选填）</label>
          <textarea id="seckill-desc" name="seckillDesc" v-model="seckillForm.description" maxlength="300" rows="2" class="input-field !py-2.5 text-sm resize-none" placeholder="一句话说明活动规则"></textarea>
        </div>
        <div class="grid grid-cols-2 gap-3">
          <div>
            <label for="seckill-price" class="label-text">秒杀价（元）</label>
            <input id="seckill-price" name="seckillPrice" v-model="seckillForm.seckillPrice" type="number" min="0.01" step="0.01" class="input-field !py-2.5 text-sm tabular-nums" placeholder="0.00" />
          </div>
          <div>
            <label for="seckill-original" class="label-text">原价</label>
            <input id="seckill-original" name="seckillOriginal" :value="selectedBook ? `¥${formatPrice(selectedBook.price)}` : '—'" disabled class="input-field !py-2.5 text-sm tabular-nums opacity-70" />
          </div>
        </div>
        <div class="grid grid-cols-2 gap-3">
          <div>
            <label for="seckill-stock" class="label-text">秒杀库存（本）</label>
            <input id="seckill-stock" name="seckillStock" v-model="seckillForm.totalStock" type="number" min="1" step="1" class="input-field !py-2.5 text-sm tabular-nums" />
          </div>
          <div>
            <label for="seckill-limit" class="label-text">每人限购（本）</label>
            <input id="seckill-limit" name="seckillLimit" v-model="seckillForm.perUserLimit" type="number" min="1" step="1" class="input-field !py-2.5 text-sm tabular-nums" />
          </div>
        </div>
        <p v-if="selectedBook" class="text-xs leading-relaxed text-muted tabular-nums">
          图书当前库存 {{ selectedBook.stock ?? '未知' }} 本，本次预占 {{ seckillPreviewStock }} 本后剩余 {{ Math.max(0, (selectedBook.stock ?? 0) - seckillPreviewStock) }} 本可按原价购买。
        </p>
        <div class="grid grid-cols-1 gap-3">
          <div>
            <label for="seckill-start" class="label-text">开始时间</label>
            <input id="seckill-start" name="seckillStart" v-model="seckillForm.startsAt" type="datetime-local" class="input-field !py-2.5 text-sm" />
          </div>
          <div>
            <label for="seckill-end" class="label-text">结束时间</label>
            <input id="seckill-end" name="seckillEnd" v-model="seckillForm.endsAt" type="datetime-local" class="input-field !py-2.5 text-sm" />
          </div>
        </div>
        <button type="submit" class="btn-primary w-full" :disabled="seckillSaving">{{ seckillSaving ? '创建中…' : '创建秒杀活动' }}</button>
        </fieldset>
      </form>

      <div>
        <div class="flex items-baseline justify-between gap-3">
          <h2 class="font-display text-lg font-semibold">已创建的活动</h2>
          <span class="text-xs text-muted tabular-nums">{{ seckillList.length }} 场</span>
        </div>
        <div v-if="!seckillList.length" class="mt-2 py-5 text-sm text-muted">
          还没有秒杀活动。左侧创建后会立即出现在前台「限时秒杀」。
        </div>
        <div v-else class="mt-3 space-y-2.5">
          <article v-for="a in seckillList" :key="a.id" class="card-surface flex flex-wrap items-start justify-between gap-4 p-4 sm:p-5">
            <div class="min-w-0 flex-1">
              <div class="flex flex-wrap items-center gap-x-2.5 gap-y-1">
                <h3 class="font-display text-[15px] font-semibold text-ink">{{ a.title }}</h3>
                <span class="text-xs" :class="a.status === 'ONGOING' || a.status === 'UPCOMING' ? 'text-preview-teal-text' : 'text-muted'">{{ a.statusLabel }}</span>
              </div>
              <p class="mt-1 text-xs text-muted">《{{ a.bookName }}》 · 原价 ¥{{ formatPrice(a.originalPrice) }} → 秒杀价 <span class="font-semibold text-brand-text">¥{{ formatPrice(a.seckillPrice) }}</span></p>
              <p class="mt-1.5 text-xs leading-relaxed text-muted tabular-nums">
                库存 {{ a.stockLeft }} / {{ a.totalStock }} · 已售 {{ a.soldCount }} · 每人限购 {{ a.perUserLimit }} 本<br>
                {{ formatDateTime(a.startsAt) }} 至 {{ formatDateTime(a.endsAt) }}
              </p>
            </div>
            <button
              v-if="secKillCanClose(a)"
              type="button"
              class="btn-wine-line shrink-0"
              :disabled="closingId !== null"
              :aria-busy="closingId === a.id"
              :aria-label="`关停秒杀活动「${a.title}」并归还库存`"
              @click="closeSeckill(a)"
            >{{ closingId === a.id ? '处理中…' : '关停并归还库存' }}</button>
          </article>
        </div>
      </div>
    </div>

    <!-- 优惠券 -->
    <div v-else-if="loadedOnce && tab === 'coupons'" class="mt-6 grid grid-cols-1 items-start gap-6 xl:grid-cols-[380px_minmax(0,1fr)]">
      <form class="card-surface p-5 sm:p-6" :aria-busy="couponSaving" @submit.prevent="createCoupon">
        <fieldset class="space-y-4 min-w-0" :disabled="couponSaving">
        <div>
          <h2 class="font-display text-lg font-semibold">发放优惠券</h2>
          <p class="mt-1 text-xs text-muted">创建后立即出现在前台领券中心，用户登录后领取，结算时可核销。</p>
        </div>
        <div>
          <label for="coupon-name" class="label-text">券名称</label>
          <input id="coupon-name" name="couponName" v-model="couponForm.name" maxlength="80" class="input-field !py-2.5 text-sm" placeholder="如：满 100 减 20" />
        </div>
        <div>
          <label for="coupon-type" class="label-text">券类型</label>
          <select id="coupon-type" name="couponType" v-model="couponForm.type" class="input-field !py-2.5 text-sm" @change="onTypeChange">
            <option value="FIXED">满减券</option>
            <option value="PERCENT">折扣券</option>
          </select>
        </div>
        <div>
          <label for="coupon-desc" class="label-text">使用说明（选填）</label>
          <textarea id="coupon-desc" name="couponDesc" v-model="couponForm.description" maxlength="200" rows="2" class="input-field !py-2.5 text-sm resize-none" placeholder="一句话说明使用范围"></textarea>
        </div>
        <div class="grid grid-cols-2 gap-3">
          <div>
            <label for="coupon-threshold" class="label-text">使用门槛（元）</label>
            <input id="coupon-threshold" name="couponThreshold" v-model="couponForm.thresholdAmount" type="number" min="0" step="0.01" class="input-field !py-2.5 text-sm tabular-nums" />
          </div>
          <div>
            <label for="coupon-value" class="label-text">{{ couponForm.type === 'PERCENT' ? '折扣（折，如 8.5）' : '减免金额（元）' }}</label>
            <input id="coupon-value" name="couponValue" v-model="couponForm.value" type="number" min="0.01" step="0.01" class="input-field !py-2.5 text-sm tabular-nums" />
          </div>
        </div>
        <div class="grid grid-cols-2 gap-3">
          <div>
            <label for="coupon-total" class="label-text">发放总量（张）</label>
            <input id="coupon-total" name="couponTotal" v-model="couponForm.totalCount" type="number" min="1" step="1" class="input-field !py-2.5 text-sm tabular-nums" />
          </div>
          <div>
            <label for="coupon-limit" class="label-text">每人限领（张）</label>
            <input id="coupon-limit" name="couponLimit" v-model="couponForm.perUserLimit" type="number" min="1" step="1" class="input-field !py-2.5 text-sm tabular-nums" />
          </div>
        </div>
        <div class="grid grid-cols-1 gap-3">
          <div>
            <label for="coupon-from" class="label-text">生效时间</label>
            <input id="coupon-from" name="couponFrom" v-model="couponForm.validFrom" type="datetime-local" class="input-field !py-2.5 text-sm" />
          </div>
          <div>
            <label for="coupon-until" class="label-text">失效时间</label>
            <input id="coupon-until" name="couponUntil" v-model="couponForm.validUntil" type="datetime-local" class="input-field !py-2.5 text-sm" />
          </div>
        </div>
        <button type="submit" class="btn-primary w-full" :disabled="couponSaving">{{ couponSaving ? '发放中…' : '创建并开始发放' }}</button>
        </fieldset>
      </form>

      <div>
        <div class="flex items-baseline justify-between gap-3">
          <h2 class="font-display text-lg font-semibold">已发放的优惠券</h2>
          <span class="text-xs text-muted tabular-nums">{{ couponList.length }} 种</span>
        </div>
        <div v-if="!couponList.length" class="mt-2 py-5 text-sm text-muted">
          还没有优惠券模板。左侧创建后会立即开放领取。
        </div>
        <div v-else class="mt-3 space-y-2.5">
          <article v-for="c in couponList" :key="c.id" class="card-surface flex flex-wrap items-start justify-between gap-4 p-4 sm:p-5">
            <div class="min-w-0 flex-1">
              <div class="flex flex-wrap items-center gap-x-2.5 gap-y-1">
                <h3 class="font-display text-[15px] font-semibold text-ink">{{ c.name }}</h3>
                <span class="text-xs" :class="c.phase === 'CLAIMABLE' ? 'text-preview-teal-text' : 'text-muted'">{{ c.phaseLabel }}</span>
              </div>
              <p class="mt-1 text-xs text-muted">
                {{ c.type === 'PERCENT' ? '折扣券' : '满减券' }} · {{ couponValueLabel(c) }} · {{ c.thresholdAmount > 0 ? `满 ¥${formatPrice(c.thresholdAmount)} 可用` : '无门槛' }}
              </p>
              <p class="mt-1.5 text-xs leading-relaxed text-muted tabular-nums">
                已领 {{ c.issuedCount }} / {{ c.totalCount }} 张 · 每人限领 {{ c.perUserLimit }} 张<br>
                {{ formatDateTime(c.validFrom) }} 至 {{ formatDateTime(c.validUntil) }}
              </p>
            </div>
          </article>
        </div>
      </div>
    </div>
  </div>
</template>
