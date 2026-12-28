<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, formatPrice } from '@/api/client'
import { filtersToQuery, parseFilters } from '@/api/catalog'
import type { Book, BookListParams, CatalogFilters, Category, PageResponse } from '@/api/types'
import BookCard from '@/components/BookCard.vue'
import BookCover from '@/components/BookCover.vue'
import CatalogToolbar from '@/components/CatalogToolbar.vue'
import CategoryPills from '@/components/CategoryPills.vue'
import EmptyState from '@/components/EmptyState.vue'
import HeroCarousel from '@/components/HeroCarousel.vue'
import HotSearchKeywords from '@/components/HotSearchKeywords.vue'
import PaginationBar from '@/components/PaginationBar.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'
import { useToastStore } from '@/stores/toast'

type HeroSlideItem =
  | { key: string; kind: 'book'; book: Book }
  | { key: string; kind: 'category'; category: Category; books: Book[] }

interface TopicBlock {
  category: Category
  books: Book[]
  total: number
}

const route = useRoute()
const router = useRouter()
const toast = useToastStore()

const categories = ref<Category[]>([])
const result = ref<PageResponse<Book> | null>(null)
const loading = ref(true)
const page = ref(1)
const query = ref(typeof route.query.q === 'string' ? route.query.q : '')
const activeCategory = ref<string | null>(typeof route.query.categoryId === 'string' ? route.query.categoryId : null)
// 排序/筛选状态来自 URL query，刷新或分享链接都能原样恢复。
const filters = computed(() => parseFilters(route.query as Record<string, unknown>))

// URL 带非空 q 或 categoryId 时进入筛选视图：只保留紧凑搜索与书目区，避免结果被首页板块淹没。
const isFiltering = computed(() => {
  const q = typeof route.query.q === 'string' ? route.query.q.trim() : ''
  const cat = typeof route.query.categoryId === 'string' ? route.query.categoryId : ''
  return Boolean(q || cat)
})

// 首页发现区数据：每个板块独立容错，失败时置空并静默隐藏，不影响主书目列表。
const heroSlides = ref<HeroSlideItem[]>([])
const categoryCounts = ref<Record<string, number>>({})
const rankBooks = ref<Book[]>([])
const rankMode = ref<'rating' | 'picks'>('rating')
const editorBooks = ref<Book[]>([])
const topics = ref<TopicBlock[]>([])

const serviceItems = [
  { tag: 'AI 荐书', title: '先查知识库再作答', desc: '右下角 AI 助手先检索店内书目与 FAQ 知识库，查不到的不瞎编。' },
  { tag: '心愿单', title: '把想读的收藏起来', desc: '登录后点书卡右上角心形即可收藏，在「我的收藏」随时查看。' },
  { tag: '站内通知', title: '订单动态自动提醒', desc: '下单、发货、完成与取消状态流转自动产生通知，未读数一目了然。' },
  { tag: '地址簿', title: '常用收货地址管理', desc: '登录后可增删改地址、设默认（至多 10 条），下单留存真实地址快照。' },
]

async function safeBooks(params: BookListParams): Promise<PageResponse<Book> | null> {
  try {
    return await api.books(params)
  } catch {
    return null
  }
}

async function loadDiscovery() {
  let cats = categories.value
  if (!cats.length) {
    try {
      cats = await api.categories()
    } catch {
      cats = []
    }
  }

  // 1) 分类入口：书目数取 /api/books?categoryId=&size=1 的真实 totalElements，失败则不显示数量。
  try {
    const countEntries = await Promise.all(cats.map(async (cat) => {
      const pageData = await safeBooks({ categoryId: cat.id, size: 1 })
      return { id: cat.id, total: pageData ? pageData.totalElements : undefined }
    }))
    const counts: Record<string, number> = {}
    for (const entry of countEntries) {
      if (typeof entry.total === 'number') counts[entry.id] = entry.total
    }
    categoryCounts.value = counts
  } catch {
    categoryCounts.value = {}
  }

  // 2) 高评分榜：sort=ratingDesc 取真实有评分的前 5；全无评价则回退「编辑推荐」口径（reviewCountDesc，不显示分数）。
  try {
    const ratingPage = await safeBooks({ sort: 'ratingDesc', size: 5 })
    const rated = (ratingPage?.items || []).filter(b => b.averageRating !== null && b.reviewCount > 0)
    if (rated.length) {
      rankBooks.value = rated.slice(0, 5)
      rankMode.value = 'rating'
    } else {
      const popularPage = await safeBooks({ sort: 'reviewCountDesc', size: 5 })
      rankBooks.value = (popularPage?.items || []).slice(0, 5)
      rankMode.value = 'picks'
    }
  } catch {
    rankBooks.value = []
  }

  // 3) 编辑推荐横滑书卡：reviewCountDesc 前 8 本（库存/评分由 BookCard 如实展示）。
  try {
    const editorPage = await safeBooks({ sort: 'reviewCountDesc', size: 8 })
    editorBooks.value = editorPage?.items || []
  } catch {
    editorBooks.value = []
  }

  // 4) 专题书单：前 3 个分类各取 4 本（专题块陈列前 3 本封面，并复用给轮播分类 slide），单分类失败不影响其他专题。
  const topicResults: TopicBlock[] = []
  try {
    const settled = await Promise.all(cats.slice(0, 3).map(async (cat) => {
      const topicPage = await safeBooks({ categoryId: cat.id, size: 4, sort: 'ratingDesc' })
      if (!topicPage || !topicPage.items.length) return null
      return { category: cat, books: topicPage.items, total: topicPage.totalElements }
    }))
    for (const item of settled) if (item) topicResults.push(item)
    topics.value = topicResults.slice(0, 3)
  } catch {
    topics.value = []
  }

  // 5) Hero 轮播：优先真实有封面图书（sort=ratingDesc 取候选，有 image 排前），取 3 本图书 + 2 个分类专题交错组成 3–5 张。
  try {
    const heroPage = await safeBooks({ sort: 'ratingDesc', size: 12 })
      .then(res => res || safeBooks({ sort: 'reviewCountDesc', size: 12 }))
    const candidates = [...(heroPage?.items || [])]
      .sort((a, b) => Number(Boolean(b.image)) - Number(Boolean(a.image)))
      .slice(0, 3)
    const bookSlides: HeroSlideItem[] = candidates.map(book => ({
      key: `book-${book.id}`,
      kind: 'book',
      book,
    }))
    const categorySlides: HeroSlideItem[] = topicResults.slice(0, 2).map(topic => ({
      key: `category-${topic.category.id}`,
      kind: 'category',
      category: topic.category,
      books: topic.books,
    }))
    const mixed: (HeroSlideItem | undefined)[] = [
      bookSlides[0], categorySlides[0], bookSlides[1], categorySlides[1], bookSlides[2],
    ]
    heroSlides.value = mixed.filter((s): s is HeroSlideItem => Boolean(s)).slice(0, 5)
  } catch {
    heroSlides.value = []
  }
}

// 带 URL q 搜索零结果时的兜底推荐（真实评分排序图书；失败或无书静默隐藏）。
const zeroResultBooks = ref<Book[]>([])
let zeroResultFallbackSeq = 0

/** URL q（trim 后）非空且当前搜索结果为 0 时返回该关键词；分类为空（无 q）或有结果时为空串。 */
const emptySearchQuery = computed(() => {
  if (loading.value || !result.value || result.value.items.length !== 0) return ''
  return typeof route.query.q === 'string' ? route.query.q.trim() : ''
})

async function loadZeroResultFallback() {
  const seq = ++zeroResultFallbackSeq
  const q = typeof route.query.q === 'string' ? route.query.q.trim() : ''
  if (!q) {
    zeroResultBooks.value = []
    return
  }
  try {
    // 复用现有 api.books → GET /api/books：不带 q / categoryId，按真实评分降序取前 4 本。
    const pageData = await api.books({ page: 1, size: 4, sort: 'ratingDesc' })
    if (seq !== zeroResultFallbackSeq) return
    zeroResultBooks.value = Array.isArray(pageData?.items) ? pageData.items.slice(0, 4) : []
  } catch {
    // 推荐区加载失败整区静默隐藏，不弹 toast、不编造书名
    if (seq === zeroResultFallbackSeq) zeroResultBooks.value = []
  }
}

async function load() {
  loading.value = true
  try {
    const [cats, data] = await Promise.all([
      api.categories(),
      api.books({
        page: page.value,
        size: 9,
        categoryId: activeCategory.value || undefined,
        q: query.value || undefined,
        ...filters.value,
      }),
    ])
    categories.value = cats
    result.value = data
    // 仅当 URL q 非空且本次真实结果为 0 时才拉兜底推荐；其它情况清空并作废在途推荐请求。
    const urlQ = typeof route.query.q === 'string' ? route.query.q.trim() : ''
    if (urlQ && data.items.length === 0) {
      loadZeroResultFallback()
    } else {
      zeroResultFallbackSeq++
      zeroResultBooks.value = []
    }
  } catch (e) {
    zeroResultFallbackSeq++
    zeroResultBooks.value = []
    toast.show(e instanceof Error ? e.message : '书目加载失败', 'error')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  load()
  loadDiscovery()
})

watch(() => route.query, () => {
  query.value = typeof route.query.q === 'string' ? route.query.q : ''
  activeCategory.value = typeof route.query.categoryId === 'string' ? route.query.categoryId : null
  // 切换任何条件都回到第 1 页，避免停在不存在的页码上。
  page.value = 1
  load()
})

/** 把搜索词 / 分类 / 排序筛选状态一起写进 URL query。 */
function navQuery(f: CatalogFilters, opts: { q?: string; categoryId?: string | null } = {}) {
  // 默认以 URL 现状为准，避免把搜索框里尚未提交的输入草稿带进链接。
  const q = opts.q ?? (typeof route.query.q === 'string' ? route.query.q : '')
  const categoryId = opts.categoryId === undefined
    ? (typeof route.query.categoryId === 'string' ? route.query.categoryId : null)
    : opts.categoryId
  return {
    q: q.trim() || undefined,
    categoryId: categoryId || undefined,
    ...filtersToQuery(f),
  }
}

function submitSearch() {
  router.push({ path: '/', query: navQuery(filters.value, { q: query.value }) })
}

function selectCategory(id: string | null) {
  router.push({ path: '/', query: navQuery(filters.value, { categoryId: id }) })
}

/** 首页发现区跳分类：清空旧搜索词，直接以干净 categoryId 进入书目区并滚动到列表。 */
async function goCategory(id: string | null) {
  await router.push({ path: '/', query: id ? { categoryId: id } : {} }).catch(() => undefined)
  await nextTick()
  document.getElementById('catalog')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function changeFilters(patch: Partial<CatalogFilters>) {
  router.push({ path: '/', query: navQuery({ ...filters.value, ...patch }) })
}

function clearFilters() {
  query.value = ''
  activeCategory.value = null
  router.push({ path: '/', query: {} })
}

function changePage(p: number) {
  page.value = p
  load()
  window.scrollTo({ top: 320, behavior: 'smooth' })
}
</script>

<template>
  <div>
    <template v-if="!isFiltering">
      <HeroCarousel :slides="heroSlides" @select-category="goCategory">
        <template #fallback>
          <section class="relative min-h-[400px] flex items-center overflow-hidden rounded-lg border border-line bg-surface px-6 py-10 sm:px-12 sm:py-14">
            <div class="absolute -right-20 -top-24 w-80 h-80 rounded-full bg-camel/15 blur-3xl"></div>
            <div class="absolute -left-24 bottom-0 w-64 h-64 rounded-full bg-camel/10 blur-3xl"></div>
            <div class="relative max-w-2xl">
              <span class="inline-flex items-center gap-2 rounded-full border border-line bg-canvas px-3.5 py-1 text-xs font-medium tracking-widest text-accent-muted">
                知识库 + AI 荐书
              </span>
              <h1 class="mt-5 font-display text-4xl sm:text-5xl font-semibold tracking-tight leading-tight">
                把好书，<span class="text-accent-muted">带回家</span>
              </h1>
              <p class="mt-4 text-sm sm:text-base text-muted leading-relaxed max-w-lg">
                按分类慢慢逛，或直接搜索书名、作者。右下角的 AI 助手会先查书店知识库再作答，查不到的绝不瞎编。
              </p>
              <form class="mt-7 flex flex-col sm:flex-row gap-2.5 max-w-lg" @submit.prevent="submitSearch">
                <input v-model="query" type="search" placeholder="试试「算法」「人工智能」「三体」…" class="input-field flex-1 min-w-0" />
                <button type="submit" class="btn-primary !px-6 shrink-0">搜索</button>
              </form>
              <HotSearchKeywords />
            </div>
          </section>
        </template>
      </HeroCarousel>

      <!-- 轮播在架时的常驻搜索入口（回退静态 Hero 自带搜索框，不重复渲染） -->
      <section v-if="heroSlides.length" class="mt-5 card-surface px-4 py-3.5 sm:px-6 sm:py-4">
        <form class="flex flex-col sm:flex-row items-stretch sm:items-center gap-3" @submit.prevent="submitSearch">
          <div class="flex items-center gap-2 shrink-0 text-xs font-medium tracking-widest text-muted sm:pr-4 sm:border-r border-line">
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true">
              <circle cx="11" cy="11" r="7" />
              <line x1="20" y1="20" x2="16.5" y2="16.5" />
            </svg>
            <span>找一本书</span>
          </div>
          <label for="hero-search-input" class="sr-only">搜索书名、作者或关键词</label>
          <input id="hero-search-input" v-model="query" type="search" placeholder="搜索书名、作者或关键词，如「算法」「三体」…" class="input-field !py-2.5 flex-1 min-w-0" />
          <button type="submit" class="btn-primary !py-2.5 shrink-0">搜索</button>
        </form>
        <HotSearchKeywords />
      </section>

      <!-- 分类入口区：圆形图标胶囊，数量为真实分页 totalElements（取不到则不显示） -->
      <section v-if="categories.length" class="mt-12 sm:mt-16">
        <div class="flex items-end justify-between gap-4 mb-5">
          <div>
            <p class="eyebrow">Browse by Category</p>
            <h2 class="font-display text-2xl sm:text-3xl font-semibold mt-2">按分类，慢慢逛</h2>
          </div>
          <span class="hidden sm:inline text-xs text-muted">共 {{ categories.length }} 个分类</span>
        </div>
        <div class="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3.5 sm:gap-4">
          <button
            v-for="(cat, idx) in categories"
            :key="cat.id"
            type="button"
            class="group card-surface p-4 sm:p-5 flex items-center gap-3.5 text-left transition-all duration-300 hover:border-accent-muted/50"
            @click="goCategory(cat.id)"
          >
            <span class="w-12 h-12 sm:w-14 sm:h-14 rounded-full border border-line bg-mist text-secondary flex items-center justify-center shrink-0 transition-colors group-hover:bg-primary group-hover:border-primary group-hover:text-on-primary" aria-hidden="true">
              <svg v-if="idx % 4 === 0" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
                <path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20" />
                <path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z" />
              </svg>
              <svg v-else-if="idx % 4 === 1" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
                <circle cx="12" cy="12" r="9" />
                <polygon points="16.24 7.76 14.12 14.12 7.76 16.24 9.88 9.88 16.24 7.76" />
              </svg>
              <svg v-else-if="idx % 4 === 2" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
                <path d="M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z" />
              </svg>
              <svg v-else width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
                <polygon points="12 2 2 7 12 12 22 7 12 2" />
                <polyline points="2 17 12 22 22 17" />
                <polyline points="2 12 12 17 22 12" />
              </svg>
            </span>
            <span class="min-w-0">
              <span class="block font-display font-semibold text-sm sm:text-base truncate group-hover:text-accent-muted transition-colors">{{ cat.name }}</span>
              <span v-if="categoryCounts[cat.id] !== undefined" class="block text-xs text-muted mt-0.5">{{ categoryCounts[cat.id] }} 本书</span>
              <span v-else class="block text-xs text-muted mt-0.5">进入分类 →</span>
            </span>
          </button>
        </div>
      </section>

      <!-- 高评分榜（全无真实评价时自动改为「编辑推荐」口径，不编造分数） -->
      <section v-if="rankBooks.length" class="mt-12 sm:mt-16 rounded-lg bg-primary text-on-primary p-6 sm:p-10 border border-accent/25 relative overflow-hidden">
        <div class="pointer-events-none absolute -right-24 -bottom-24 w-80 h-80 rounded-full border border-accent/15"></div>
        <div class="relative grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
          <div class="lg:col-span-4 min-w-0">
            <p class="dark-section-eyebrow">
              {{ rankMode === 'rating' ? 'Top Rated Shelf' : 'Editors’ Picks' }}
            </p>
            <h2 class="mt-3 font-display text-3xl sm:text-4xl font-semibold leading-tight text-on-primary">
              {{ rankMode === 'rating' ? '读者高评分榜' : '编辑推荐书单' }}
            </h2>
            <p class="mt-4 text-xs sm:text-sm text-on-primary/80 leading-relaxed max-w-sm">
              {{ rankMode === 'rating'
                ? '只收录已有真实读者评价的图书，按后端真实平均分排序展示，分数与评价条数实时来自接口。'
                : '当前书目还没有读者评价，暂不展示分数；以下为按真实评价热度整理的候选与店内书目。' }}
            </p>
            <button
              type="button"
              class="mt-6 inline-flex items-center gap-2 rounded-md border border-accent/40 px-4 py-2 text-xs text-on-primary transition hover:border-accent hover:bg-on-primary/5"
              @click="changeFilters({ sort: rankMode === 'rating' ? 'ratingDesc' : 'reviewCountDesc' })"
            >
              在全部书目中按此排序
              <span aria-hidden="true">→</span>
            </button>
          </div>

          <ol class="lg:col-span-8 divide-y divide-accent/15 min-w-0">
            <li v-for="(book, i) in rankBooks" :key="book.id">
              <RouterLink :to="`/books/${book.id}`" class="group flex items-center gap-3.5 sm:gap-5 py-3.5 first:pt-0 last:pb-0">
                <span class="font-display text-2xl sm:text-3xl font-semibold text-accent w-9 shrink-0 tabular-nums">
                  {{ String(i + 1).padStart(2, '0') }}
                </span>
                <div class="w-12 sm:w-14 shrink-0">
                  <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
                </div>
                <div class="flex-1 min-w-0">
                  <p class="font-display text-base sm:text-lg font-semibold truncate group-hover:text-accent transition-colors">{{ book.name }}</p>
                  <p class="text-xs text-on-primary/75 mt-0.5 truncate">{{ book.author }}<span v-if="book.categoryName"> · {{ book.categoryName }}</span></p>
                </div>
                <div class="text-right shrink-0">
                  <div v-if="rankMode === 'rating' && book.averageRating !== null" class="inline-flex items-center gap-1 text-xs sm:text-sm text-accent font-semibold tabular-nums">
                    <svg width="12" height="12" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                      <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
                    </svg>
                    {{ book.averageRating.toFixed(1) }}
                    <span class="hidden sm:inline font-normal text-on-primary/75 ml-1">（{{ book.reviewCount }} 条）</span>
                  </div>
                  <p class="text-xs sm:text-sm text-on-primary mt-0.5 tabular-nums">¥{{ formatPrice(book.price) }}</p>
                </div>
              </RouterLink>
            </li>
          </ol>
        </div>
      </section>

      <!-- 编辑推荐 / 热门书单：横向滚动书卡行，复用 BookCard -->
      <section v-if="editorBooks.length" class="mt-12 sm:mt-16">
        <div class="flex items-end justify-between gap-4 mb-5">
          <div>
            <p class="eyebrow">Handpicked Shelf</p>
            <h2 class="font-display text-2xl sm:text-3xl font-semibold mt-1">编辑推荐 · 热门书单</h2>
          </div>
          <span class="text-xs text-muted shrink-0">左右滑动浏览 →</span>
        </div>
        <div class="home-hscroll flex gap-5 overflow-x-auto pb-4 -mx-1 px-1 snap-x snap-mandatory">
          <div v-for="book in editorBooks" :key="book.id" class="w-[236px] sm:w-[260px] shrink-0 snap-start">
            <BookCard :book="book" />
          </div>
        </div>
      </section>

      <!-- 专题书单：按真实分类取书做 3 个杂志式专题块 -->
      <section v-if="topics.length" class="mt-12 sm:mt-16">
        <div class="flex items-end justify-between gap-4 mb-6">
          <div>
            <p class="eyebrow">Category Features</p>
            <h2 class="font-display text-2xl sm:text-3xl font-semibold mt-1">主题书架</h2>
          </div>
        </div>
        <div class="grid grid-cols-1 lg:grid-cols-3 gap-6">
          <article v-for="topic in topics" :key="topic.category.id" class="card-surface p-5 sm:p-6 flex flex-col overflow-hidden">
            <div class="flex items-baseline justify-between gap-2">
              <p class="eyebrow">专题分类</p>
              <span class="text-[11px] text-muted">共 {{ topic.total }} 本</span>
            </div>
            <h3 class="mt-2 font-display text-xl sm:text-2xl font-semibold">{{ topic.category.name }}</h3>
            <p class="mt-2 text-xs text-muted leading-relaxed line-clamp-2 min-h-[2.4rem]">
              {{ topic.category.description || '从分类里挑几本，翻翻看哪本合心意。' }}
            </p>

            <div class="mt-5 grid grid-cols-3 gap-3 items-end">
              <RouterLink
                v-for="(book, i) in topic.books.slice(0, 3)"
                :key="book.id"
                :to="`/books/${book.id}`"
                class="block transition-transform duration-300 hover:-translate-y-1.5"
                :class="i === 1 ? '-translate-y-3' : ''"
                :title="book.name"
              >
                <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
              </RouterLink>
            </div>
            <p class="mt-3 text-xs text-muted truncate">
              {{ topic.books.slice(0, 3).map(b => b.name).join(' / ') }}
            </p>

            <div class="mt-auto pt-5">
              <button
                type="button"
                class="btn-wine-line w-full !py-2.5"
                @click="goCategory(topic.category.id)"
              >
                查看全部「{{ topic.category.name }}」 →
              </button>
            </div>
          </article>
        </div>
      </section>

      <!-- 服务说明条：只陈述当前已上线的真实功能，不写运费/包邮/退换承诺 -->
      <section class="mt-12 sm:mt-16 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <div v-for="item in serviceItems" :key="item.tag" class="rounded-lg border border-line bg-surface px-5 py-5">
          <span class="inline-block rounded-sm bg-canvas px-2 py-0.5 text-[10px] font-medium tracking-widest text-accent-muted">{{ item.tag }}</span>
          <h3 class="mt-2.5 font-display text-base font-semibold">{{ item.title }}</h3>
          <p class="mt-1.5 text-xs text-muted leading-relaxed">{{ item.desc }}</p>
        </div>
      </section>
    </template>

    <!-- 筛选视图顶部紧凑搜索条：保留搜索入口又不让首屏板块淹没筛选结果 -->
    <section v-else class="card-surface p-4 sm:p-6">
      <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3 mb-4">
        <div>
          <p class="eyebrow">Search & Filter</p>
          <h1 class="font-display text-xl sm:text-2xl font-semibold mt-1.5">搜索与分类筛选</h1>
        </div>
        <button type="button" class="btn-ghost !py-2 !px-4 text-xs self-start sm:self-auto" @click="clearFilters">返回完整首页</button>
      </div>
      <form class="flex flex-col sm:flex-row gap-2.5" @submit.prevent="submitSearch">
        <label for="filter-search-input" class="sr-only">搜索书名、作者或关键词</label>
        <input id="filter-search-input" v-model="query" type="search" placeholder="搜索书名、作者或关键词…" class="input-field flex-1 min-w-0" />
        <button type="submit" class="btn-primary shrink-0">搜索</button>
      </form>
      <HotSearchKeywords />
    </section>

    <section id="catalog" class="mt-12 sm:mt-16 scroll-mt-24">
      <div class="flex flex-col sm:flex-row sm:items-end justify-between gap-4 mb-6">
        <div>
          <p class="eyebrow">Curated Shelf</p>
          <h2 class="font-display text-2xl sm:text-3xl font-semibold mt-1">{{ activeCategory ? categories.find(c => c.id === activeCategory)?.name || '分类书目' : '全部书目' }}</h2>
        </div>
        <span v-if="result" class="text-xs text-muted">共 {{ result.totalElements }} 本</span>
      </div>

      <CategoryPills :categories="categories" :active-id="activeCategory" @select="selectCategory" />
      <CatalogToolbar :filters="filters" @change="changeFilters" />

      <div v-if="loading" class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-6">
        <SkeletonCard v-for="n in 6" :key="n" />
      </div>
      <template v-else-if="!result || result.items.length === 0">
        <!-- 区分「搜索零结果（URL q 非空）」与「分类/筛选为空」；q 用 Vue 插值天然转义，不用 v-html -->
        <EmptyState
          :title="emptySearchQuery ? `没找到「${emptySearchQuery}」相关的书` : '这个书架还是空的'"
          :description="emptySearchQuery
            ? '换个关键词或清除筛选再试试，也可以看看下面评分靠前的书。'
            : '换个分类、关键词、排序或价格区间试试，也可以清除筛选浏览全部书目。'"
          class="mt-6"
        >
          <button class="btn-primary" @click="clearFilters">清除筛选</button>
        </EmptyState>

        <!-- 搜索零结果兜底推荐：全部来自现有 GET /api/books?sort=ratingDesc 真实图书，失败或无书整区隐藏 -->
        <section v-if="emptySearchQuery && zeroResultBooks.length" class="mt-8 sm:mt-10" aria-label="评分靠前的书">
          <div class="mb-5">
            <p class="eyebrow">Top Rated Picks</p>
            <h3 class="font-display text-xl sm:text-2xl font-semibold mt-1.5">评分靠前的书</h3>
            <p class="text-xs text-muted mt-1.5">来自店内真实书目的评分排序结果，或许有你想读的那本。</p>
          </div>
          <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5 sm:gap-6">
            <BookCard v-for="book in zeroResultBooks" :key="book.id" :book="book" />
          </div>
        </section>
      </template>
      <template v-else>
        <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-6">
          <BookCard v-for="book in result.items" :key="book.id" :book="book" />
        </div>
        <PaginationBar
          :page="result.page"
          :total-pages="result.totalPages"
          :total-elements="result.totalElements"
          @change="changePage"
        />
      </template>
    </section>
  </div>
</template>

<style scoped>
.home-hscroll {
  scrollbar-width: thin;
}
.home-hscroll::-webkit-scrollbar {
  height: 5px;
}
.home-hscroll::-webkit-scrollbar-thumb {
  background: rgb(var(--line));
  border-radius: 99px;
}
</style>
