<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, ApiError, formatPrice, stockLabel } from '@/api/client'
import type { Book, BookPreview, RelatedBook, RelatedBookReason } from '@/api/types'
import BookCover from '@/components/BookCover.vue'
import EmptyState from '@/components/EmptyState.vue'
import FavoriteButton from '@/components/FavoriteButton.vue'
import PreviewDrawer from '@/components/PreviewDrawer.vue'
import RatingBadge from '@/components/RatingBadge.vue'
import ReviewSection from '@/components/ReviewSection.vue'
import StockAlertButton from '@/components/StockAlertButton.vue'
import StockBadge from '@/components/StockBadge.vue'
import { useToastStore } from '@/stores/toast'
import { useCartStore } from '@/stores/cart'
import { usePreviewStore } from '@/stores/preview'

const route = useRoute()
const router = useRouter()
const cart = useCartStore()
const toast = useToastStore()
const previewStore = usePreviewStore()

const book = ref<Book | null>(null)
const loading = ref(true)
const quantity = ref(1)
const error = ref('')
// 404 才是「没有找到这本书」；500/断网显加载失败带重试，不误报不存在（详情第十轮）。
const notFound = ref(false)
// 同书刷新（到货提醒 409）失败保留旧详情，常驻明示上次内容带重试，不整页丢失。
const refreshError = ref('')
const related = ref<RelatedBook[]>([])
const relatedLoading = ref(true)
const relatedError = ref('')

// 公开试读数据：独立容错，失败只影响试读区，不影响书目/购买/评价。
const preview = ref<BookPreview | null>(null)
const previewLoading = ref(true)
const previewError = ref('')
const drawerOpen = ref(false)
const drawerInitialChapter = ref<number | null>(null)
const activeGalleryThumb = ref<'cover' | 'preview'>('cover')
const activeTab = ref<'detail' | 'preview' | 'specs' | 'reviews' | 'related'>('detail')

let detailSeq = 0
let hashAppliedForId = ''
let relatedSeq = 0
let previewSeq = 0

const outOfStock = computed(() => book.value?.stock === 0)
// 加购 pending 与书卡同口径（详情第八轮）：读 store addingBookId，
// 处理中桌面/移动购买钮与数量步进器全禁，本书显示「加入中…」。
const addingThis = computed(() => book.value !== null && cart.addingBookId === book.value.id)
const buyDisabled = computed(() => outOfStock.value || cart.addingBookId !== null)
const maxQuantity = computed(() => {
  const stock = book.value?.stock
  return stock === null || stock === undefined ? 99 : Math.min(99, stock)
})

const cleanDescription = computed(() =>
  (book.value?.description || '').replace(/。?\s*[^。]*来源见\s*docs\/cover-sources\.md。?/g, '。').trim())

const isDemoPreview = computed(() => {
  const list = preview.value?.chapters ?? []
  return list.some(c => c.title.includes('演示试读') || c.content.includes('【演示试读】'))
})


const detailTabs = [
  { key: 'detail', label: '商品详情', targetId: 'section-detail' },
  { key: 'preview', label: '目录与试读', targetId: 'section-preview' },
  { key: 'specs', label: '规格参数', targetId: 'section-specs' },
  { key: 'reviews', label: '评价', targetId: 'section-reviews' },
  { key: 'related', label: '相关推荐', targetId: 'section-related' },
] as const

const specRows = computed(() => {
  const b = book.value
  if (!b) return []
  return [
    { label: '商品名称', value: b.name },
    { label: '作者', value: b.author || '未维护' },
    { label: '所属分类', value: b.categoryName || '未分类' },
    { label: '商品价格', value: `¥${formatPrice(b.price)}` },
    { label: '库存状态', value: stockLabel(b.stock) },
    {
      label: '读者评分',
      value: b.averageRating !== null && b.reviewCount > 0 ? `${b.averageRating.toFixed(1)} 分` : '暂无评分',
    },
    { label: '评价条数', value: `${b.reviewCount ?? 0} 条` },
    { label: '商品编号', value: b.id },
  ]
})

async function load() {
  const seq = ++detailSeq
  // 同书刷新保留旧详情与数量、不整页骨架；首载/跳另一本书才骨架（不显旧书冒充新书）。
  const isRefresh = book.value !== null && book.value.id === String(route.params.id)
  if (!isRefresh) loading.value = true
  error.value = ''
  refreshError.value = ''
  try {
    const loaded = await api.book(String(route.params.id))
    if (seq !== detailSeq) return
    book.value = loaded
    notFound.value = false
    if (!isRefresh) {
      quantity.value = 1
      activeGalleryThumb.value = 'cover'
    } else if (loaded.stock !== null && loaded.stock > 0) {
      // 刷新后库存可能变小：数量钳制到可购上限，不保留超库存数量。
      quantity.value = Math.min(quantity.value, Math.max(1, Math.min(99, loaded.stock)))
    }
    // 分区在图书渲染后才存在：hash 深链（如 #section-reviews）须等渲染完再落位，
    // 路由 scrollBehavior 恒回顶部、浏览器原生锚点此时也找不到目标。
    void nextTick(() => {
      if (seq !== detailSeq) return
      setupScrollSpy()
      // 只在每本书首次渲染时落 hash：到货提醒 409 触发的刷新不把用户拽回旧分区。
      if (hashAppliedForId !== String(route.params.id)) {
        hashAppliedForId = String(route.params.id)
        applyHashSection()
      }
    })
  } catch (e) {
    if (seq !== detailSeq) return
    const message = e instanceof Error && e.message ? e.message : '图书加载失败，请稍后重试'
    if (isRefresh) {
      // 刷新失败保留旧详情常驻明示，不把已打开的书整页丢掉。
      refreshError.value = message
    } else {
      error.value = message
      notFound.value = e instanceof ApiError && e.status === 404
      book.value = null
      teardownScrollSpy()
    }
  } finally {
    if (seq === detailSeq) loading.value = false
  }
}

async function loadRelated() {
  const seq = ++relatedSeq
  relatedLoading.value = true
  relatedError.value = ''
  related.value = []
  try {
    const rows = await api.relatedBooks(String(route.params.id), 6)
    if (seq !== relatedSeq) return
    related.value = rows
  } catch (e) {
    if (seq !== relatedSeq) return
    relatedError.value = e instanceof Error && e.message ? e.message : '相关推荐暂时加载不出来，请稍后重试'
  } finally {
    if (seq === relatedSeq) relatedLoading.value = false
  }
}

async function loadPreview() {
  const seq = ++previewSeq
  previewLoading.value = true
  previewError.value = ''
  preview.value = null
  try {
    const data = await api.bookPreview(String(route.params.id))
    if (seq !== previewSeq) return
    preview.value = data
    if (data.hasPreview) void previewStore.refresh()
  } catch (e) {
    if (seq !== previewSeq) return
    previewError.value = e instanceof Error ? e.message : '试读内容暂时加载失败，请稍后重试'
  } finally {
    if (seq === previewSeq) previewLoading.value = false
  }
}

function loadPage() {
  void load()
  void loadRelated()
  void loadPreview()
}

// 从推荐卡片跳另一本书时 route.params.id 变化，重新拉取详情、试读与相关推荐。
onMounted(loadPage)
watch(() => route.params.id, () => {
  drawerOpen.value = false
  // 跳另一本书不带上一本的分区：清 hash、Tab 回商品详情，从页首看新书。
  activeTab.value = 'detail'
  if (detailTabs.some(t => `#${t.targetId}` === window.location.hash)) {
    window.history.replaceState(null, '', `${window.location.pathname}${window.location.search}`)
  }
  loadPage()
})

function openPreview(chapterNo?: number) {
  drawerInitialChapter.value = chapterNo ?? null
  drawerOpen.value = true
}

function reasonText(reason: RelatedBookReason) {
  if (reason === 'SAME_AUTHOR') return '同作者'
  if (reason === 'SAME_CATEGORY') return '同分类'
  return '热门推荐'
}

async function addToCart(goToCart = false) {
  if (!book.value || outOfStock.value) return
  if (quantity.value > maxQuantity.value) {
    toast.show(`《${book.value.name}》当前库存只有 ${maxQuantity.value} 本，请调整数量`, 'error')
    quantity.value = Math.max(1, maxQuantity.value)
    return
  }
  const added = await cart.add(book.value.id, quantity.value)
  if (goToCart && added) router.push('/cart')
}

function revealTab(key: typeof activeTab.value) {
  // 移动端 Tab 栏横滑：高亮分区（如 hash 直达评价）须滚进可见区，不停在栏外只露半个字。
  // 只调栏自身 scrollLeft，不用 scrollIntoView（会连带滚动整页、与分区定位打架）。
  const btn = document.querySelector<HTMLElement>(`[data-tab="${key}"]`)
  const bar = btn?.parentElement
  if (!btn || !bar) return
  const left = btn.offsetLeft - (bar.clientWidth - btn.clientWidth) / 2
  bar.scrollTo({ left: Math.max(0, left), behavior: 'auto' })
}

function scrollToTab(key: typeof activeTab.value) {
  activeTab.value = key
  revealTab(key)
  const item = detailTabs.find(t => t.key === key)
  if (!item) return
  // 分区写入 hash 供刷新/分享落回同一区；用 replaceState 不走 router，
  // 避免 scrollBehavior 回顶部与平滑滚动打架，也不污染后退栈。
  window.history.replaceState(null, '', `#${item.targetId}`)
  spySuppressedUntil = Date.now() + 900
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  document.getElementById(item.targetId)?.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'start' })
}

// 手动滚动时 Tab 高亮随所见分区走（此前只在点击时更新、与所见不一致）。
let scrollSpy: IntersectionObserver | null = null
let spySuppressedUntil = 0

function teardownScrollSpy() {
  scrollSpy?.disconnect()
  scrollSpy = null
}

function setupScrollSpy() {
  teardownScrollSpy()
  if (typeof IntersectionObserver === 'undefined') return
  scrollSpy = new IntersectionObserver((entries) => {
    if (Date.now() < spySuppressedUntil) return
    for (const entry of entries) {
      if (!entry.isIntersecting) continue
      const tab = detailTabs.find(t => t.targetId === entry.target.id)
      if (tab && tab.key !== activeTab.value) {
        activeTab.value = tab.key
        revealTab(tab.key)
      }
    }
  }, { rootMargin: '-25% 0px -65% 0px' })
  for (const tab of detailTabs) {
    const el = document.getElementById(tab.targetId)
    if (el) scrollSpy.observe(el)
  }
}

function applyHashSection() {
  const tab = detailTabs.find(t => `#${t.targetId}` === window.location.hash)
  if (!tab) return
  activeTab.value = tab.key
  revealTab(tab.key)
  spySuppressedUntil = Date.now() + 1600
  document.getElementById(tab.targetId)?.scrollIntoView({ behavior: 'auto', block: 'start' })
  // 试读/相关推荐异步展开会把目标分区顶偏（移动端尤甚），落稳后再对齐一次；
  // hash 已被用户改动（点了别的 Tab）则不抢滚动。
  window.setTimeout(() => {
    if (window.location.hash === `#${tab.targetId}`) {
      document.getElementById(tab.targetId)?.scrollIntoView({ behavior: 'auto', block: 'start' })
    }
  }, 700)
}

onBeforeUnmount(teardownScrollSpy)
</script>

<template>
  <div class="pb-28 lg:pb-0">
    <nav class="flex items-center gap-2 text-xs text-muted min-w-0" aria-label="面包屑">
      <RouterLink to="/" class="rounded shrink-0 hover:text-brand-text transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">首页</RouterLink>
      <span aria-hidden="true">›</span>
      <RouterLink v-if="book?.categoryId" :to="`/category/${book.categoryId}`" class="rounded shrink-0 hover:text-brand-text transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">{{ book.categoryName || '分类' }}</RouterLink>
      <span v-else class="shrink-0">图书详情</span>
      <template v-if="book">
        <span aria-hidden="true">›</span>
        <span class="truncate text-ink/80" aria-current="page">{{ book.name }}</span>
      </template>
    </nav>

    <!-- 加载骨架 -->
    <div v-if="loading" class="mt-2 grid grid-cols-1 lg:grid-cols-12 gap-7 xl:gap-9 items-start" aria-busy="true">
      <span class="sr-only" role="status">正在加载图书详情…</span>
      <div class="lg:col-span-3" aria-hidden="true"><div class="skeleton aspect-[3/4] max-w-[260px] sm:max-w-xs mx-auto lg:max-w-none rounded-md"></div></div>
      <div class="lg:col-span-6 py-1 sm:py-2 space-y-4" aria-hidden="true">
        <div class="skeleton h-8 w-2/3 rounded"></div>
        <div class="skeleton h-16 w-full rounded"></div>
        <div class="skeleton h-24 w-full rounded"></div>
        <div class="skeleton h-12 w-3/4 rounded"></div>
      </div>
      <div class="hidden lg:block lg:col-span-3 space-y-3" aria-hidden="true">
        <div class="skeleton h-5 w-1/3 rounded"></div>
        <div v-for="n in 4" :key="n" class="flex gap-3 py-1"><div class="skeleton w-16 aspect-[3/4] rounded shrink-0"></div><div class="flex-1 space-y-2 py-1"><div class="skeleton h-3.5 w-4/5 rounded"></div><div class="skeleton h-3 w-1/2 rounded"></div></div></div>
      </div>
    </div>

    <EmptyState v-else-if="!book" :title="notFound ? '没有找到这本书' : '图书加载失败'" :description="error" class="mt-6">
      <div class="flex flex-wrap items-center justify-center gap-3">
        <button type="button" class="btn-primary" @click="loadPage">重新加载</button>
        <RouterLink to="/" class="btn-ghost">去看看其他书</RouterLink>
      </div>
    </EmptyState>

    <template v-else>
      <!-- 同书刷新失败：保留旧详情，常驻明示上次内容带重试 -->
      <div v-if="refreshError" class="mt-3 flex flex-wrap items-center justify-between gap-3 rounded-lg bg-accent-muted/10 px-3.5 py-2.5 text-xs text-muted leading-relaxed" role="alert">
        <span>图书信息刷新失败（{{ refreshError }}），以下为上次加载的内容，库存与价格可能已变化。</span>
        <button type="button" class="rounded font-medium text-brand-text focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" aria-label="重新加载图书信息" @click="load">重新加载</button>
      </div>
      <!-- 桌面三栏：左封面画廊 / 中购买区 / 右同类推荐 -->
      <div class="mt-2 grid grid-cols-1 lg:grid-cols-12 gap-7 xl:gap-9 items-start">
        <!-- 左：封面画廊 + 缩略图 + 免费试读前10% 条 -->
        <div class="lg:col-span-3">
          <div class="lg:sticky lg:top-20">
            <div class="max-w-[260px] sm:max-w-xs mx-auto lg:max-w-none">
              <div v-if="activeGalleryThumb === 'cover'" class="rounded-md shadow-[0_18px_44px_-20px_rgba(7,11,18,0.55)]">
                <BookCover
                  :image="book.image"
                  :title="book.name"
                  :author="book.author"
                  :seed="book.id"
                />
              </div>
              <!-- 画廊第二个缩略态：试读预览卡（点击直接开阅读抽屉） -->
              <button
                v-else
                type="button"
                @click="openPreview()"
                :aria-label="`试读《${book.name}》前 10%`"
                class="w-full aspect-[3/4] rounded-lg border border-preview-teal/40 bg-preview-teal-soft/50 p-5 flex flex-col justify-between text-left transition hover:bg-preview-teal-soft focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
              >
                <div>
                  <span class="inline-block rounded bg-preview-teal px-2 py-0.5 text-xs font-medium text-white">免费试读前10%</span>
                  <p class="mt-4 text-base font-bold text-ink leading-snug line-clamp-3">{{ book.name }}</p>
                  <p class="mt-2 text-xs text-muted">{{ preview?.totalChapters ?? 0 }} 章试读目录 · 点击翻开试读</p>
                </div>
                <span class="text-sm font-semibold text-preview-teal-text">立即开始试读 →</span>
              </button>

              <!-- 缩略图行 -->
              <div class="mt-3 flex items-center gap-2.5">
                <button
                  type="button"
                  @click="activeGalleryThumb = 'cover'"
                  class="w-12 h-16 rounded-md overflow-hidden border-2 transition shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
                  :class="activeGalleryThumb === 'cover' ? 'border-brand' : 'border-line/60'"
                  :aria-pressed="activeGalleryThumb === 'cover'"
                  :aria-label="`查看《${book.name}》封面大图`"
                >
                  <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
                </button>
                <button
                  type="button"
                  @click="activeGalleryThumb = 'preview'; openPreview()"
                  class="w-12 h-16 rounded-md border-2 flex flex-col items-center justify-center transition shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
                  :class="activeGalleryThumb === 'preview' ? 'border-preview-teal bg-preview-teal-soft text-preview-teal-text' : 'border-line/60 bg-canvas text-preview-teal-text hover:border-preview-teal'"
                  :aria-pressed="activeGalleryThumb === 'preview'"
                  :aria-label="`试读《${book.name}》预览`"
                >
                  <span class="text-sm font-bold">读</span>
                  <span class="text-xs mt-0.5">试读</span>
                </button>
                <span v-if="preview?.hasPreview" class="text-xs text-muted leading-snug">支持在线试读<br>前 10% 内容</span>
                <span v-else-if="previewLoading" class="text-xs text-muted leading-snug">试读内容<br>加载中…</span>
                <span v-else-if="previewError" class="text-xs text-muted leading-snug">试读内容<br>加载失败</span>
                <span v-else class="text-xs text-muted leading-snug">试读内容<br>暂未开放</span>
              </div>
            </div>

          </div>
        </div>

        <!-- 中：购买区 -->
        <div class="lg:col-span-6">
          <div class="py-1 sm:py-2">
            <div class="flex flex-wrap items-center gap-2">
              <RouterLink v-if="book.categoryId" :to="`/category/${book.categoryId}`" class="rounded text-xs text-muted hover:text-brand-text transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                {{ book.categoryName || '图书分类' }}
              </RouterLink>
              <span v-if="preview?.hasPreview" class="text-xs font-medium text-preview-teal-text">可试读</span>
              <span v-if="isDemoPreview" class="text-xs text-muted">含演示试读导读</span>
            </div>

            <h1 class="mt-2.5 text-xl sm:text-2xl font-bold text-ink leading-snug">{{ book.name }}</h1>
            <p class="mt-2 text-sm text-muted">作者：<span class="text-ink">{{ book.author }}</span></p>

            <div class="mt-3 flex items-center gap-3 flex-wrap">
              <RatingBadge :average-rating="book.averageRating" :review-count="book.reviewCount" />
              <StockBadge :stock="book.stock" />
            </div>

            <!-- 价格面板：只展示数据库真实售价，不附任何额外价格对比 -->
            <div class="mt-5 flex flex-wrap items-end gap-x-4 gap-y-1">
              <div class="flex items-baseline gap-2">
                <span class="text-xs text-muted">价格</span>
                <span class="text-brand-text font-bold tabular-nums leading-none">
                  <span class="text-lg">¥</span><span class="text-3xl">{{ formatPrice(book.price) }}</span>
                </span>
              </div>
              <span class="text-xs text-muted">价格以本页与提交订单时显示为准</span>
            </div>

            <p class="mt-4 text-sm leading-relaxed text-muted line-clamp-3">{{ cleanDescription || '暂无内容简介。' }}</p>

            <!-- 数量与库存 -->
            <div class="mt-5 flex flex-wrap items-center gap-3 text-sm">
              <span class="text-muted w-12 shrink-0">数量</span>
              <div class="flex items-center rounded-lg border border-line/60 bg-surface overflow-hidden" role="group" aria-label="购买数量" :aria-describedby="book.stock !== null && book.stock > 0 ? 'quantity-hint' : undefined">
                <button type="button" @click="quantity = Math.max(1, quantity - 1)" :disabled="outOfStock || addingThis || quantity <= 1" class="w-9 h-9 text-muted hover:text-ink hover:bg-canvas/60 transition disabled:opacity-40 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50" aria-label="减少数量">−</button>
                <span class="w-10 text-center text-sm font-medium text-ink tabular-nums" aria-live="polite"><span class="sr-only">当前数量 {{ quantity }} 本</span><span aria-hidden="true">{{ quantity }}</span></span>
                <button type="button" @click="quantity = Math.min(maxQuantity, quantity + 1)" :disabled="outOfStock || addingThis || quantity >= maxQuantity" class="w-9 h-9 text-muted hover:text-ink hover:bg-canvas/60 transition disabled:opacity-40 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50" aria-label="增加数量">+</button>
              </div>
              <!-- 库存状态只在上方 StockBadge 标一处，这里只留可购上限提示 -->
              <span v-if="book.stock !== null && book.stock > 0" id="quantity-hint" class="text-xs text-muted tabular-nums">
                <template v-if="quantity >= book.stock">已达当前库存上限 {{ book.stock }} 本</template>
                <template v-else>最多可购 {{ maxQuantity }} 本</template>
              </span>
            </div>

            <!-- 购买按钮行：加购/立即购买墨黑胶囊 / 试读描边 -->
            <div class="mt-6 flex flex-wrap items-center gap-2.5 sm:gap-3">
              <button type="button" class="btn-preview flex-1 sm:flex-none sm:min-w-[112px]" :aria-label="`试读《${book.name}》`" @click="openPreview()">
                <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H20v16H6.5A2.5 2.5 0 0 0 4 21.5v-16Z"/><path d="M4 19h16"/></svg>
                试读
              </button>
              <button type="button" class="btn-primary flex-1 sm:flex-none sm:min-w-[136px]" :disabled="buyDisabled" :aria-busy="addingThis" :aria-label="outOfStock ? `《${book.name}》暂时缺货` : addingThis ? `正在将《${book.name}》加入购物车` : `将《${book.name}》加入购物车`" @click="addToCart(false)">
                {{ outOfStock ? '暂时缺货' : addingThis ? '加入中…' : '加入购物车' }}
              </button>
              <button type="button" class="btn-ghost flex-1 sm:flex-none sm:min-w-[124px]" :disabled="buyDisabled" :aria-busy="addingThis" :aria-label="outOfStock ? `《${book.name}》暂时缺货` : `立即购买《${book.name}》`" @click="addToCart(true)">
                {{ outOfStock ? '暂时缺货' : '立即购买' }}
              </button>
              <StockAlertButton :key="book.id" :book-id="book.id" :book-name="book.name" :stock="book.stock" @refresh="load" />
              <FavoriteButton :book-id="book.id" :book-name="book.name" variant="label" />
            </div>

            <p v-if="outOfStock" class="mt-3 text-xs text-muted leading-relaxed">
              当前缺货，可点击「到货提醒我」订阅；后台补货后会在「消息通知」中提醒你（站内提醒，不发送短信）。
            </p>

            <!-- 服务说明压成一行小字（诚实口径保留：库存未知如实标注） -->
            <p class="mt-6 text-xs text-muted leading-relaxed">
              库存未维护时如实标「库存未知」；评价为读者真实评价。
            </p>
          </div>
        </div>

        <!-- 右：同类推荐（复用 related 接口） -->
        <aside class="lg:col-span-3" aria-labelledby="same-category-heading">
          <div class="lg:sticky lg:top-20">
            <div class="flex items-center justify-between">
              <h2 id="same-category-heading" class="text-sm font-bold text-ink">同类推荐</h2>
              <button type="button" @click="scrollToTab('related')" aria-label="查看更多相关推荐" class="rounded text-xs text-muted hover:text-brand-text transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">更多 →</button>
            </div>

            <div v-if="relatedLoading" class="mt-3 space-y-3" aria-busy="true">
              <span class="sr-only" role="status">正在加载同类推荐…</span>
              <div v-for="n in 4" :key="n" class="flex gap-2.5">
                <div class="skeleton w-16 aspect-[3/4] rounded shrink-0"></div>
                <div class="flex-1 space-y-2 py-1">
                  <div class="skeleton h-3.5 w-4/5 rounded"></div>
                  <div class="skeleton h-3 w-1/2 rounded"></div>
                </div>
              </div>
            </div>

            <div v-else-if="relatedError" class="mt-3 text-xs text-muted leading-relaxed">
              <p>推荐暂未加载出来</p>
              <button type="button" class="mt-1.5 rounded text-brand-text focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" aria-label="重新加载同类推荐" @click="loadRelated">点击重试</button>
            </div>

            <p v-else-if="!related.length" class="mt-4 text-xs text-muted py-4">暂时没有更多同类推荐</p>

            <ul v-else class="mt-2 divide-y divide-line/60">
              <li v-for="item in related.slice(0, 4)" :key="item.id">
                <RouterLink :to="`/books/${item.id}`" :aria-label="`《${item.name}》，${item.author}，¥${formatPrice(item.price)}`" class="group py-3 flex items-start gap-3 rounded-md focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                  <div class="w-16 shrink-0">
                    <BookCover :image="item.image" :title="item.name" :author="item.author" :seed="item.id" />
                  </div>
                  <div class="min-w-0 flex-1">
                    <p class="text-sm font-medium text-ink line-clamp-2 leading-snug group-hover:text-brand-text transition">{{ item.name }}</p>
                    <p class="text-xs text-muted mt-1 truncate">{{ reasonText(item.reason) }} · {{ item.author }}</p>
                    <p class="text-[15px] font-bold text-brand-text tabular-nums mt-1">¥{{ formatPrice(item.price) }}</p>
                  </div>
                </RouterLink>
              </li>
            </ul>
          </div>
        </aside>
      </div>

      <!-- 吸顶 Tab 栏 -->
      <nav class="sticky top-[64px] z-30 mt-7 flex items-center gap-1 sm:gap-6 overflow-x-auto bg-canvas/95 backdrop-blur border-b border-line/60" aria-label="详情页导航">
        <button
          v-for="t in detailTabs"
          :key="t.key"
          type="button"
          :data-tab="t.key"
          :aria-current="activeTab === t.key ? 'true' : undefined"
          @click="scrollToTab(t.key)"
          class="py-3.5 px-3 sm:px-2 text-sm whitespace-nowrap border-b-2 transition shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50"
          :class="activeTab === t.key ? 'border-brand text-brand-text font-semibold' : 'border-transparent text-muted hover:text-ink'"
        >
          {{ t.label }}
          <span v-if="t.key === 'preview' && preview?.hasPreview" class="ml-1 rounded bg-preview-teal-soft px-1.5 py-0.5 text-xs text-preview-teal-text font-medium">前10%</span>
          <span v-if="t.key === 'reviews' && book.reviewCount > 0" class="ml-1 text-xs text-muted tabular-nums">({{ book.reviewCount }})</span>
        </button>
      </nav>

      <!-- 商品详情 -->
      <section id="section-detail" class="mt-7 scroll-mt-32" aria-labelledby="detail-heading">
        <h2 id="detail-heading" class="text-base font-bold text-ink">
          商品详情
        </h2>
        <div class="mt-4 max-w-3xl text-sm leading-7 text-ink/90 whitespace-pre-wrap">{{ cleanDescription || '暂无内容简介。' }}</div>
        <p class="mt-4 text-xs text-muted leading-relaxed max-w-3xl">
          试读口径说明：公开试读上限为本书全部试读章节总字数的 10%（向下取整），跨界章节正文精确截断到上限；目录展示全部试读章节标题，未进入上限的章节仅显示「购买后解锁」，公开页面不会返回其正文。
        </p>
      </section>

      <!-- 入口 3：目录与试读区（每章标「试读/购买后解锁」） -->
      <section id="section-preview" class="mt-7 scroll-mt-32" aria-labelledby="preview-heading">
        <div class="flex flex-wrap items-center justify-between gap-3">
          <div class="flex items-center gap-2">
            
            <h2 id="preview-heading" class="text-base font-bold text-ink">目录与试读</h2>
            <span class="rounded bg-preview-teal-soft px-2 py-0.5 text-xs font-medium text-preview-teal-text">免费试读前10%</span>
          </div>
          <button v-if="preview?.hasPreview" type="button" class="btn-preview !py-1.5 !px-3.5 !text-xs" :aria-label="`打开《${book.name}》试读抽屉`" @click="openPreview()">
            打开试读抽屉
          </button>
        </div>

        <div v-if="previewLoading" class="mt-4 space-y-2" aria-busy="true">
          <span class="sr-only" role="status">正在加载试读目录…</span>
          <div v-for="n in 3" :key="n" class="skeleton h-12 w-full rounded-lg"></div>
        </div>

        <div v-else-if="previewError" class="mt-4 text-sm text-muted flex flex-wrap items-center justify-between gap-3">
          <span>试读内容加载失败：{{ previewError }}</span>
          <button type="button" class="btn-ghost !py-1.5 !px-3 !text-xs" aria-label="重新加载试读内容" @click="loadPreview">重新加载</button>
        </div>

        <div v-else-if="!preview || !preview.hasPreview" class="mt-4 py-6">
          <p class="text-sm font-medium text-ink">这本书暂未开放试读章节</p>
          <p class="mt-1.5 text-xs text-muted">可先查看上方内容简介与下方读者真实评价，或去相关推荐逛逛其他好书。</p>
        </div>

        <template v-else>
          <p class="mt-3 text-xs text-muted leading-relaxed tabular-nums">
            试读正文总字数 {{ preview.totalChars }} 字，公开上限 {{ preview.previewLimitChars }} 字（{{ preview.previewPercent }}%）。点击标「试读」的章节立即阅读，标「购买后解锁」的章节可预览目录。
          </p>
          <!-- 演示内容明确标注 -->
          <div v-if="isDemoPreview" class="mt-3 rounded-lg bg-preview-teal-soft px-3.5 py-2.5 text-xs text-preview-teal-text leading-relaxed">
            <strong>演示内容标注：</strong>本书试读章节为「演示试读」原创导读示例（非原著正文、不抄录原著段落），每章标题与导读开头均含「演示试读」字样，仅用于帮助读者了解内容方向。
          </div>

          <ul class="mt-2 divide-y divide-line/60">
            <li v-for="ch in preview.chapters" :key="ch.chapterNo">
              <button
                type="button"
                :aria-label="`第 ${ch.chapterNo} 章 ${ch.title}，${ch.readable ? '可试读' : '购买后解锁'}`"
                @click="openPreview(ch.chapterNo)"
                class="w-full px-3.5 sm:px-4 py-3 flex items-center justify-between gap-3 text-left hover:bg-surface/70 transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50"
              >
                <span class="min-w-0">
                  <span class="block text-sm text-ink font-medium truncate">第 {{ ch.chapterNo }} 章 · {{ ch.title }}</span>
                  <span class="block text-xs text-muted mt-0.5 tabular-nums">全章 {{ ch.charCount }} 字<span v-if="ch.readable && ch.truncated"> · 试读展示前部正文</span><span v-else-if="ch.readable"> · 可完整阅读本章</span></span>
                </span>
                <span class="shrink-0 text-xs font-medium" :class="ch.readable ? 'text-preview-teal-text' : 'text-muted'">{{ ch.readable ? '试读' : '购买后解锁' }}</span>
              </button>
            </li>
          </ul>
        </template>
      </section>

      <!-- 规格参数：只用真实字段，无 ISBN 不编造 -->
      <section id="section-specs" class="mt-7 scroll-mt-32" aria-labelledby="specs-heading">
        <h2 id="specs-heading" class="text-base font-bold text-ink">
          规格参数
        </h2>
        <dl class="mt-4 grid grid-cols-1 sm:grid-cols-2 gap-x-8 gap-y-3">
          <div v-for="row in specRows" :key="row.label" class="flex items-start text-sm border-b border-line/60 pb-3">
            <dt class="w-20 shrink-0 text-muted">{{ row.label }}</dt>
            <dd class="flex-1 text-ink break-all tabular-nums">{{ row.value }}</dd>
          </div>
        </dl>
      </section>

      <!-- 评价 -->
      <div id="section-reviews" class="scroll-mt-24 [&>section]:mt-4">
        <ReviewSection :key="book.id" :book-id="book.id" :book-name="book.name" />
      </div>

      <!-- 相关推荐 -->
      <section id="section-related" class="mt-4 scroll-mt-24" aria-labelledby="related-heading">
        <div class="py-1 sm:py-2">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h2 id="related-heading" class="text-base font-bold text-ink">
              相关推荐
            </h2>
            <span class="text-xs text-muted">同作者优先 · 同分类相邻 · 按真实读者评分口碑排序</span>
          </div>

          <div v-if="relatedLoading" class="mt-4 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3" aria-busy="true">
            <span class="sr-only" role="status">正在加载相关推荐…</span>
            <div v-for="n in 6" :key="n" class="skeleton h-56 rounded-xl"></div>
          </div>

          <div v-else-if="relatedError" class="mt-4 flex flex-wrap items-center justify-between gap-3 text-sm text-muted">
            <span>相关推荐暂时没加载出来（{{ relatedError }}），不影响继续查看本书。</span>
            <button type="button" class="btn-ghost !py-1.5 !px-3 !text-xs" aria-label="重新加载相关推荐" @click="loadRelated">重新加载推荐</button>
          </div>

          <p v-else-if="related.length === 0" class="mt-6 text-sm text-muted py-6">店里目前可推荐的其他书不多，欢迎回首页书目看看。</p>

          <div v-else class="mt-4 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3 sm:gap-4">
            <article v-for="item in related" :key="item.id" class="group flex flex-col">
              <RouterLink :to="`/books/${item.id}`" :aria-label="`查看《${item.name}》详情`" class="relative block overflow-hidden rounded-md focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                <BookCover :image="item.image" :title="item.name" :author="item.author" :seed="item.id" />
              </RouterLink>
              <div class="flex-1 flex flex-col pt-2.5">
                <RouterLink :to="`/books/${item.id}`" class="rounded text-sm font-medium text-ink leading-snug group-hover:text-brand-text transition line-clamp-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                  {{ item.name }}
                </RouterLink>
                <p class="text-xs text-muted mt-1 truncate">{{ reasonText(item.reason) }} · {{ item.author }}</p>
                <div class="mt-auto pt-2 flex items-center justify-between gap-1">
                  <span class="text-[15px] font-bold text-brand-text tabular-nums">¥{{ formatPrice(item.price) }}</span>
                  <StockBadge :stock="item.stock" />
                </div>
              </div>
            </article>
          </div>
        </div>
      </section>

      <!-- 移动端底部液态玻璃购买浮条（与购物车 sticky 条同口径）：试读 | 加入购物车 | 立即购买 -->
      <div class="fixed bottom-3 left-3 right-3 z-40 lg:hidden liquid-glass rounded-2xl px-3 py-2.5 flex items-center gap-2" role="region" aria-label="购买操作">
        <button type="button" class="btn-preview flex-1 !py-2.5 !px-2" :aria-label="`试读《${book.name}》`" @click="openPreview()">试读</button>
        <button type="button" class="btn-primary flex-1 !py-2.5 !px-2" :disabled="buyDisabled" :aria-busy="addingThis" :aria-label="outOfStock ? `《${book.name}》暂时缺货` : addingThis ? `正在将《${book.name}》加入购物车` : `将《${book.name}》加入购物车`" @click="addToCart(false)">
          {{ outOfStock ? '暂时缺货' : addingThis ? '加入中…' : '加入购物车' }}
        </button>
        <button type="button" class="btn-ghost flex-1 !py-2.5 !px-2" :disabled="buyDisabled" :aria-busy="addingThis" :aria-label="outOfStock ? `《${book.name}》暂时缺货` : `立即购买《${book.name}》`" @click="addToCart(true)">
          {{ outOfStock ? '暂时缺货' : '立即购买' }}
        </button>
      </div>

      <!-- 阅读抽屉 -->
      <PreviewDrawer
        :open="drawerOpen"
        :book="book"
        :preview="preview"
        :loading="previewLoading"
        :error="previewError"
        :initial-chapter-no="drawerInitialChapter"
        @close="drawerOpen = false"
        @retry="loadPreview"
      />
    </template>
  </div>
</template>
