<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, formatPrice, stockLabel } from '@/api/client'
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
let relatedSeq = 0
let previewSeq = 0

const outOfStock = computed(() => book.value?.stock === 0)
const maxQuantity = computed(() => {
  const stock = book.value?.stock
  return stock === null || stock === undefined ? 99 : Math.min(99, stock)
})

const isDemoPreview = computed(() => {
  const list = preview.value?.chapters ?? []
  return list.some(c => c.title.includes('演示试读') || c.content.includes('【演示试读】'))
})

const serviceNotes = [
  { title: '真实价格库存', desc: '价格与库存按后台实时数据展示，库存未维护时如实标注「库存未知」。' },
  { title: '购物与订单', desc: '支持加入购物车合并下单，下单后可在「我的订单」查看订单状态。' },
  { title: '真实读者评价', desc: '评分与评价条数来自登录读者真实评价，无评价时如实显示暂无评分。' },
  { title: '免费试读前 10%', desc: '按试读章节总字数 10% 开放正文，目录全量可见，其余章节购买后解锁。' },
]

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
  loading.value = true
  error.value = ''
  try {
    const loaded = await api.book(String(route.params.id))
    if (seq !== detailSeq) return
    book.value = loaded
    quantity.value = 1
    activeGalleryThumb.value = 'cover'
  } catch (e) {
    if (seq !== detailSeq) return
    error.value = e instanceof Error ? e.message : '图书加载失败'
    book.value = null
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

function reasonClass(reason: RelatedBookReason) {
  if (reason === 'SAME_AUTHOR') return 'bg-jd-red-soft text-jd-red-text'
  if (reason === 'SAME_CATEGORY') return 'bg-mist text-secondary'
  return 'bg-mist text-muted'
}

async function addToCart(goToCart = false) {
  if (!book.value || outOfStock.value) return
  if (quantity.value > maxQuantity.value) {
    toast.show(`《${book.value.name}》当前库存只有 ${maxQuantity.value} 本，请调整数量`, 'error')
    quantity.value = Math.max(1, maxQuantity.value)
    return
  }
  await cart.add(book.value.id, quantity.value)
  if (goToCart) router.push('/cart')
}

function scrollToTab(key: typeof activeTab.value) {
  activeTab.value = key
  const item = detailTabs.find(t => t.key === key)
  if (!item) return
  document.getElementById(item.targetId)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}
</script>

<template>
  <div class="pb-4 lg:pb-0">
    <div class="flex items-center gap-2 text-xs text-muted">
      <RouterLink to="/" class="hover:text-jd-red-text transition">首页</RouterLink>
      <span>›</span>
      <RouterLink v-if="book?.categoryId" :to="`/category/${book.categoryId}`" class="hover:text-jd-red-text transition">{{ book.categoryName || '分类' }}</RouterLink>
      <span v-else>图书详情</span>
    </div>

    <!-- 加载骨架 -->
    <div v-if="loading" class="mt-4 grid grid-cols-1 lg:grid-cols-12 gap-4">
      <div class="lg:col-span-3 card-surface p-4"><div class="skeleton aspect-[3/4] rounded-lg"></div></div>
      <div class="lg:col-span-6 card-surface p-6 space-y-4">
        <div class="skeleton h-8 w-2/3 rounded"></div>
        <div class="skeleton h-16 w-full rounded"></div>
        <div class="skeleton h-24 w-full rounded"></div>
        <div class="skeleton h-12 w-3/4 rounded"></div>
      </div>
      <div class="hidden lg:block lg:col-span-3 card-surface p-4 space-y-3">
        <div class="skeleton h-5 w-1/3 rounded"></div>
        <div class="skeleton h-20 w-full rounded" v-for="n in 4" :key="n"></div>
      </div>
    </div>

    <EmptyState v-else-if="!book" title="没有找到这本书" :description="error" class="mt-6">
      <RouterLink to="/" class="btn-primary">去看看其他书</RouterLink>
    </EmptyState>

    <template v-else>
      <!-- 桌面三栏：左封面画廊 / 中购买区 / 右同类推荐 -->
      <div class="mt-3 grid grid-cols-1 lg:grid-cols-12 gap-3.5 sm:gap-4 items-start">
        <!-- 左：封面画廊 + 缩略图 + 免费试读前10% 条 -->
        <div class="lg:col-span-3">
          <div class="card-surface p-3.5 lg:sticky lg:top-20">
            <div class="max-w-[260px] sm:max-w-xs mx-auto lg:max-w-none">
              <BookCover
                v-if="activeGalleryThumb === 'cover'"
                :image="book.image"
                :title="book.name"
                :author="book.author"
                :seed="book.id"
              />
              <!-- 画廊第二个缩略态：试读预览卡（点击直接开阅读抽屉） -->
              <button
                v-else
                type="button"
                @click="openPreview()"
                class="w-full aspect-[3/4] rounded-lg border-2 border-preview-teal bg-preview-teal-soft/50 p-5 flex flex-col justify-between text-left transition hover:bg-preview-teal-soft"
              >
                <div>
                  <span class="inline-block rounded bg-preview-teal px-2 py-0.5 text-[11px] font-medium text-white">免费试读前10%</span>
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
                  class="w-12 h-16 rounded-md overflow-hidden border-2 transition shrink-0"
                  :class="activeGalleryThumb === 'cover' ? 'border-jd-red' : 'border-line'"
                  aria-label="查看封面大图"
                >
                  <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
                </button>
                <button
                  type="button"
                  @click="activeGalleryThumb = 'preview'; openPreview()"
                  class="w-12 h-16 rounded-md border-2 flex flex-col items-center justify-center transition shrink-0"
                  :class="activeGalleryThumb === 'preview' ? 'border-preview-teal bg-preview-teal-soft text-preview-teal-text' : 'border-line bg-canvas text-preview-teal-text hover:border-preview-teal'"
                  aria-label="试读预览"
                >
                  <span class="text-sm font-bold">读</span>
                  <span class="text-[10px] mt-0.5">试读</span>
                </button>
                <span v-if="preview?.hasPreview" class="text-xs text-muted leading-snug">支持在线试读<br>前 10% 内容</span>
                <span v-else class="text-xs text-muted leading-snug">试读内容<br>暂未开放</span>
              </div>
            </div>

            <!-- 入口 1：封面下方「免费试读前10%」条 -->
            <button
              type="button"
              @click="openPreview()"
              class="mt-4 w-full rounded-lg border border-preview-teal/40 bg-preview-teal-soft hover:bg-preview-teal-soft/70 px-3.5 py-3 flex items-center justify-between gap-2 text-left transition"
            >
              <span>
                <span class="block text-sm font-semibold text-preview-teal-text">免费试读前10%</span>
                <span class="block text-[11px] text-muted mt-0.5">
                  {{ preview?.hasPreview ? `${preview.totalChapters} 章目录 · 上限内可读` : '暂未上传试读章节，点击查看详情' }}
                </span>
              </span>
              <span class="text-preview-teal-text font-bold text-base">→</span>
            </button>
          </div>
        </div>

        <!-- 中：购买区 -->
        <div class="lg:col-span-6">
          <div class="card-surface p-4 sm:p-6">
            <div class="flex flex-wrap items-center gap-2">
              <RouterLink v-if="book.categoryId" :to="`/category/${book.categoryId}`" class="rounded bg-mist px-2 py-0.5 text-xs text-secondary hover:text-jd-red-text transition">
                {{ book.categoryName || '图书分类' }}
              </RouterLink>
              <span v-if="preview?.hasPreview" class="rounded bg-preview-teal-soft px-2 py-0.5 text-xs font-medium text-preview-teal-text">可试读</span>
              <span v-if="isDemoPreview" class="rounded bg-mist px-2 py-0.5 text-[11px] text-muted">含演示试读导读</span>
            </div>

            <h1 class="mt-2.5 text-xl sm:text-2xl font-bold text-ink leading-snug">{{ book.name }}</h1>
            <p class="mt-2 text-sm text-muted">作者：<span class="text-ink">{{ book.author }}</span></p>

            <div class="mt-3 flex items-center gap-3 flex-wrap">
              <RatingBadge :average-rating="book.averageRating" :review-count="book.reviewCount" />
              <StockBadge :stock="book.stock" />
            </div>

            <!-- 价格面板：只展示数据库真实售价，不附任何额外价格对比 -->
            <div class="mt-4 rounded-lg bg-canvas px-4 py-3.5 flex flex-wrap items-end justify-between gap-3">
              <div class="flex items-baseline gap-2">
                <span class="text-xs text-muted">价格</span>
                <span class="text-jd-red-text font-bold tabular-nums leading-none">
                  <span class="text-lg">¥</span><span class="text-3xl">{{ formatPrice(book.price) }}</span>
                </span>
              </div>
              <span class="text-[11px] text-muted">价格以本页与提交订单时显示为准</span>
            </div>

            <p class="mt-4 text-sm leading-relaxed text-muted line-clamp-3">{{ book.description || '暂无内容简介。' }}</p>

            <!-- 数量与库存 -->
            <div class="mt-5 flex flex-wrap items-center gap-3 text-sm">
              <span class="text-muted w-12 shrink-0">数量</span>
              <div class="flex items-center rounded-lg border border-line bg-surface overflow-hidden">
                <button @click="quantity = Math.max(1, quantity - 1)" :disabled="outOfStock || quantity <= 1" class="w-9 h-9 text-muted hover:text-ink disabled:opacity-40" aria-label="减少数量">−</button>
                <span class="w-10 text-center text-sm font-medium text-ink tabular-nums">{{ quantity }}</span>
                <button @click="quantity = Math.min(maxQuantity, quantity + 1)" :disabled="outOfStock || quantity >= maxQuantity" class="w-9 h-9 text-muted hover:text-ink disabled:opacity-40" aria-label="增加数量">+</button>
              </div>
              <span class="text-xs text-muted">
                {{ stockLabel(book.stock) }}
                <template v-if="book.stock !== null && book.stock > 0 && quantity >= book.stock">（已达当前库存上限 {{ book.stock }} 本）</template>
                <template v-else-if="book.stock !== null && book.stock > 0">（最多可购 {{ maxQuantity }} 本）</template>
              </span>
            </div>

            <!-- 购买按钮行：加购红实心 / 立即购买红实心 / 试读描边 -->
            <div class="mt-6 flex flex-wrap items-center gap-2.5 sm:gap-3">
              <button type="button" class="btn-preview flex-1 sm:flex-none sm:min-w-[112px]" @click="openPreview()">
                <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H20v16H6.5A2.5 2.5 0 0 0 4 21.5v-16Z"/><path d="M4 19h16"/></svg>
                试读
              </button>
              <button type="button" class="btn-primary flex-1 sm:flex-none sm:min-w-[136px]" :disabled="outOfStock" @click="addToCart(false)">
                {{ outOfStock ? '暂时缺货' : '加入购物车' }}
              </button>
              <button type="button" class="btn-primary flex-1 sm:flex-none sm:min-w-[124px]" :disabled="outOfStock" @click="addToCart(true)">
                {{ outOfStock ? '暂时缺货' : '立即购买' }}
              </button>
              <StockAlertButton :key="book.id" :book-id="book.id" :stock="book.stock" @refresh="load" />
              <FavoriteButton :book-id="book.id" variant="label" />
            </div>

            <p v-if="outOfStock" class="mt-3 text-xs text-muted leading-relaxed">
              当前缺货，可点击「到货提醒我」订阅；后台补货后会在「消息通知」中提醒你（站内提醒，不发送短信）。
            </p>

            <!-- 服务说明：只写真实已上线功能 -->
            <div class="mt-6 pt-4 border-t border-line grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div v-for="item in serviceNotes" :key="item.title" class="flex items-start gap-2">
                <svg class="w-4 h-4 mt-0.5 text-preview-teal shrink-0" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M20 6 9 17l-5-5"/></svg>
                <div>
                  <p class="text-xs font-medium text-ink">{{ item.title }}</p>
                  <p class="text-[11px] text-muted leading-relaxed mt-0.5">{{ item.desc }}</p>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- 右：同类推荐（复用 related 接口） -->
        <aside class="lg:col-span-3" aria-label="同类推荐">
          <div class="card-surface p-4">
            <div class="flex items-center justify-between">
              <h2 class="text-sm font-bold text-ink">同类推荐</h2>
              <button type="button" @click="scrollToTab('related')" class="text-xs text-muted hover:text-jd-red-text">更多 →</button>
            </div>

            <div v-if="relatedLoading" class="mt-3 space-y-3">
              <div v-for="n in 4" :key="n" class="flex gap-2.5">
                <div class="skeleton w-11 h-16 rounded"></div>
                <div class="flex-1 space-y-2 py-1">
                  <div class="skeleton h-3.5 w-4/5 rounded"></div>
                  <div class="skeleton h-3 w-1/2 rounded"></div>
                </div>
              </div>
            </div>

            <div v-else-if="relatedError" class="mt-3 text-xs text-muted leading-relaxed">
              <p>推荐暂未加载出来</p>
              <button type="button" class="mt-1.5 text-jd-red-text" @click="loadRelated">点击重试</button>
            </div>

            <p v-else-if="!related.length" class="mt-4 text-xs text-muted py-4 text-center">暂时没有更多同类推荐</p>

            <ul v-else class="mt-3 divide-y divide-line">
              <li v-for="item in related.slice(0, 4)" :key="item.id">
                <RouterLink :to="`/books/${item.id}`" class="group py-2.5 first:pt-1 flex items-start gap-2.5">
                  <div class="w-11 shrink-0">
                    <BookCover :image="item.image" :title="item.name" :author="item.author" :seed="item.id" />
                  </div>
                  <div class="min-w-0 flex-1">
                    <p class="text-xs font-medium text-ink line-clamp-2 leading-snug group-hover:text-jd-red-text transition">{{ item.name }}</p>
                    <p class="text-[10px] text-muted mt-1 truncate">{{ reasonText(item.reason) }} · {{ item.author }}</p>
                    <p class="text-sm font-bold text-jd-red-text tabular-nums mt-0.5">¥{{ formatPrice(item.price) }}</p>
                  </div>
                </RouterLink>
              </li>
            </ul>
          </div>
        </aside>
      </div>

      <!-- 吸顶 Tab 栏 -->
      <div class="sticky top-16 z-30 mt-5 bg-surface border border-line rounded-xl px-2 sm:px-4 flex items-center gap-1 sm:gap-6 overflow-x-auto shadow-soft">
        <button
          v-for="t in detailTabs"
          :key="t.key"
          type="button"
          @click="scrollToTab(t.key)"
          class="py-3.5 px-3 sm:px-2 text-sm whitespace-nowrap border-b-2 transition shrink-0"
          :class="activeTab === t.key ? 'border-jd-red text-jd-red-text font-semibold' : 'border-transparent text-muted hover:text-ink'"
        >
          {{ t.label }}
          <span v-if="t.key === 'preview' && preview?.hasPreview" class="ml-1 rounded bg-preview-teal-soft px-1.5 py-0.5 text-[10px] text-preview-teal-text font-medium">前10%</span>
          <span v-if="t.key === 'reviews' && book.reviewCount > 0" class="ml-1 text-xs text-muted">({{ book.reviewCount }})</span>
        </button>
      </div>

      <!-- 商品详情 -->
      <section id="section-detail" class="mt-4 card-surface p-4 sm:p-6 scroll-mt-32">
        <h2 class="text-base font-bold text-ink flex items-center gap-2">
          <span class="w-1 h-4 rounded bg-jd-red inline-block"></span>商品详情
        </h2>
        <div class="mt-4 text-sm leading-7 text-ink/90 whitespace-pre-wrap">{{ book.description || '暂无内容简介。' }}</div>
        <div class="mt-5 rounded-lg bg-canvas p-4 text-xs text-muted leading-relaxed">
          试读口径说明：公开试读上限为本书全部试读章节总字数的 10%（向下取整），跨界章节正文精确截断到上限；目录展示全部试读章节标题，未进入上限的章节仅显示「购买后解锁」，公开页面不会返回其正文。
        </div>
      </section>

      <!-- 入口 3：目录与试读区（每章标「试读/购买后解锁」） -->
      <section id="section-preview" class="mt-4 card-surface p-4 sm:p-6 scroll-mt-32">
        <div class="flex flex-wrap items-center justify-between gap-3">
          <div class="flex items-center gap-2">
            <span class="w-1 h-4 rounded bg-preview-teal inline-block"></span>
            <h2 class="text-base font-bold text-ink">目录与试读</h2>
            <span class="rounded bg-preview-teal-soft px-2 py-0.5 text-xs font-medium text-preview-teal-text">免费试读前10%</span>
          </div>
          <button v-if="preview?.hasPreview" type="button" class="btn-preview !py-1.5 !px-3.5 !text-xs" @click="openPreview()">
            打开试读抽屉
          </button>
        </div>

        <div v-if="previewLoading" class="mt-4 space-y-2">
          <div v-for="n in 3" :key="n" class="skeleton h-12 w-full rounded-lg"></div>
        </div>

        <div v-else-if="previewError" class="mt-4 rounded-lg bg-canvas p-4 text-sm text-muted flex flex-wrap items-center justify-between gap-3">
          <span>试读内容加载失败：{{ previewError }}</span>
          <button type="button" class="btn-ghost !py-1.5 !px-3 !text-xs" @click="loadPreview">重新加载</button>
        </div>

        <div v-else-if="!preview || !preview.hasPreview" class="mt-4 rounded-lg bg-canvas p-8 text-center">
          <p class="text-sm font-medium text-ink">这本书暂未开放试读章节</p>
          <p class="mt-1.5 text-xs text-muted">可先查看上方内容简介与下方读者真实评价，或去相关推荐逛逛其他好书。</p>
        </div>

        <template v-else>
          <p class="mt-3 text-xs text-muted leading-relaxed">
            试读正文总字数 {{ preview.totalChars }} 字，公开上限 {{ preview.previewLimitChars }} 字（{{ preview.previewPercent }}%）。点击标「试读」的章节立即阅读，标「购买后解锁」的章节可预览目录。
          </p>
          <!-- 演示内容明确标注 -->
          <div v-if="isDemoPreview" class="mt-3 rounded-lg bg-preview-teal-soft px-3.5 py-2.5 text-xs text-preview-teal-text leading-relaxed">
            <strong>演示内容标注：</strong>本书试读章节为「演示试读」原创导读示例（非原著正文、不抄录原著段落），每章标题与导读开头均含「演示试读」字样，仅用于帮助读者了解内容方向。
          </div>

          <ul class="mt-3 divide-y divide-line border border-line rounded-xl overflow-hidden">
            <li v-for="ch in preview.chapters" :key="ch.chapterNo">
              <button
                type="button"
                @click="openPreview(ch.chapterNo)"
                class="w-full px-3.5 sm:px-4 py-3 flex items-center justify-between gap-3 text-left hover:bg-canvas/80 transition"
              >
                <span class="min-w-0">
                  <span class="block text-sm text-ink font-medium truncate">第 {{ ch.chapterNo }} 章 · {{ ch.title }}</span>
                  <span class="block text-xs text-muted mt-0.5">全章 {{ ch.charCount }} 字<span v-if="ch.readable && ch.truncated"> · 试读展示前部正文</span><span v-else-if="ch.readable"> · 可完整阅读本章</span></span>
                </span>
                <span class="flex items-center gap-2 shrink-0">
                  <span
                    class="rounded px-2 py-0.5 text-xs font-medium"
                    :class="ch.readable ? 'bg-preview-teal-soft text-preview-teal-text' : 'bg-mist text-muted'"
                  >{{ ch.readable ? '试读' : '购买后解锁' }}</span>
                </span>
              </button>
            </li>
          </ul>
        </template>
      </section>

      <!-- 规格参数：只用真实字段，无 ISBN 不编造 -->
      <section id="section-specs" class="mt-4 card-surface p-4 sm:p-6 scroll-mt-32">
        <h2 class="text-base font-bold text-ink flex items-center gap-2">
          <span class="w-1 h-4 rounded bg-jd-red inline-block"></span>规格参数
        </h2>
        <dl class="mt-4 grid grid-cols-1 sm:grid-cols-2 gap-x-8 gap-y-3">
          <div v-for="row in specRows" :key="row.label" class="flex items-start text-sm border-b border-line/70 pb-3">
            <dt class="w-20 shrink-0 text-muted">{{ row.label }}</dt>
            <dd class="flex-1 text-ink break-all">{{ row.value }}</dd>
          </div>
        </dl>
      </section>

      <!-- 评价 -->
      <div id="section-reviews" class="scroll-mt-24 [&>section]:mt-4">
        <ReviewSection :key="book.id" :book-id="book.id" />
      </div>

      <!-- 相关推荐 -->
      <section id="section-related" class="mt-4 scroll-mt-24" aria-label="相关推荐">
        <div class="card-surface p-4 sm:p-6">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h2 class="text-base font-bold text-ink flex items-center gap-2">
              <span class="w-1 h-4 rounded bg-jd-red inline-block"></span>相关推荐
            </h2>
            <span class="text-xs text-muted">同作者优先 · 同分类相邻 · 按真实读者评分口碑排序</span>
          </div>

          <div v-if="relatedLoading" class="mt-4 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3">
            <div v-for="n in 6" :key="n" class="skeleton h-56 rounded-xl"></div>
          </div>

          <div v-else-if="relatedError" class="mt-4 flex flex-wrap items-center justify-between gap-3 text-sm text-muted">
            <span>相关推荐暂时没加载出来（{{ relatedError }}），不影响继续查看本书。</span>
            <button type="button" class="btn-ghost !py-1.5 !px-3 !text-xs" @click="loadRelated">重新加载推荐</button>
          </div>

          <p v-else-if="related.length === 0" class="mt-6 text-center text-sm text-muted py-6">店里目前可推荐的其他书不多，欢迎回首页书目看看。</p>

          <div v-else class="mt-4 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3 sm:gap-4">
            <article v-for="item in related" :key="item.id" class="group border border-line rounded-xl p-3 flex flex-col bg-surface hover:border-jd-red/30 hover:shadow-soft transition">
              <RouterLink :to="`/books/${item.id}`" class="relative block overflow-hidden rounded-md">
                <BookCover :image="item.image" :title="item.name" :author="item.author" :seed="item.id" />
                <span class="absolute top-1.5 left-1.5 rounded px-1.5 py-0.5 text-[10px] font-medium" :class="reasonClass(item.reason)">
                  {{ reasonText(item.reason) }}
                </span>
              </RouterLink>
              <div class="flex-1 flex flex-col pt-2.5">
                <RouterLink :to="`/books/${item.id}`" class="text-xs font-medium text-ink leading-snug group-hover:text-jd-red-text transition line-clamp-2">
                  {{ item.name }}
                </RouterLink>
                <p class="text-xs text-muted mt-1 truncate">{{ item.author }}</p>
                <div class="mt-auto pt-2 flex items-center justify-between gap-1">
                  <span class="text-sm font-bold text-jd-red-text tabular-nums">¥{{ formatPrice(item.price) }}</span>
                  <StockBadge :stock="item.stock" />
                </div>
              </div>
            </article>
          </div>
        </div>
      </section>

      <!-- 移动端底部固定购买栏：试读 | 加入购物车 | 立即购买 -->
      <div class="fixed bottom-0 inset-x-0 z-40 lg:hidden bg-surface border-t border-line px-3 py-2.5 flex items-center gap-2 shadow-soft">
        <button type="button" class="btn-preview flex-1 !py-2.5 !px-2" @click="openPreview()">试读</button>
        <button type="button" class="btn-primary flex-1 !py-2.5 !px-2" :disabled="outOfStock" @click="addToCart(false)">
          {{ outOfStock ? '暂时缺货' : '加入购物车' }}
        </button>
        <button type="button" class="btn-primary flex-1 !py-2.5 !px-2" :disabled="outOfStock" @click="addToCart(true)">
          {{ outOfStock ? '暂时缺货' : '立即购买' }}
        </button>
      </div>

      <!-- 阅读抽屉 -->
      <PreviewDrawer
        :open="drawerOpen"
        :book="book"
        :preview="preview"
        :loading="previewLoading"
        :initial-chapter-no="drawerInitialChapter"
        @close="drawerOpen = false"
      />
    </template>
  </div>
</template>
