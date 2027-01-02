<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, formatPrice } from '@/api/client'
import { filtersToQuery, parseFilters } from '@/api/catalog'
import type { Book, BookListParams, CatalogFilters, Category, HotKeyword, PageResponse } from '@/api/types'
import BookCard from '@/components/BookCard.vue'
import BookCover from '@/components/BookCover.vue'
import CatalogToolbar from '@/components/CatalogToolbar.vue'
import EmptyState from '@/components/EmptyState.vue'
import HeroCarousel from '@/components/HeroCarousel.vue'
import HotSearchKeywords from '@/components/HotSearchKeywords.vue'
import PaginationBar from '@/components/PaginationBar.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'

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

const categories = ref<Category[]>([])
const result = ref<PageResponse<Book> | null>(null)
const loading = ref(true)
// 书目加载失败常驻错误（首页第十轮）：首载失败显加载失败不伪装无商品，
// 刷新失败保留旧网格并明示上次内容+重试，不只靠 toast（与各列表第九轮同口径）。
const loadError = ref('')
// 页码与排序筛选同口径入 URL（首页第九轮）：刷新/分享/后退都能恢复，page=1 省略保干净。
function parsePage(raw: unknown): number {
  const n = typeof raw === 'string' ? Number(raw) : NaN
  return Number.isInteger(n) && n >= 1 && n <= 10000 ? n : 1
}
const page = ref(parsePage(route.query.page))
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
// Hero 底部信息带真实数据：统计/热门词/试读入口，失败整项隐藏不编造。
const heroStats = ref<{ label: string; value: number }[]>([])
const heroHotKeywords = ref<HotKeyword[]>([])
const heroPreviewBook = ref<Book | null>(null)

const serviceItems = [
  { tag: '免费试读', title: '先试读前 10% 再买', desc: '支持试读的图书可在详情页免费阅读上限内章节，看好再加入购物车。' },
  { tag: 'AI 荐书', title: '先查知识库再作答', desc: '右下角 AI 助手先检索店内书目、FAQ 与公开试读知识库，查不到的不瞎编。' },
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

  // 4b) Hero 信息带：图书总数/有货数/可试读数/分类数全为接口真数；热门词真实聚合。
  try {
    const [allPage, inStockPage, previewIds, hot] = await Promise.all([
      safeBooks({ size: 1 }),
      safeBooks({ size: 1, inStockOnly: true }),
      api.previewableBookIds().catch(() => [] as string[]),
      api.hotKeywords(4).catch(() => [] as HotKeyword[]),
    ])
    const stats: { label: string; value: number }[] = []
    if (allPage) stats.push({ label: '在架图书', value: allPage.totalElements })
    if (cats.length) stats.push({ label: '分类', value: cats.length })
    if (previewIds.length) stats.push({ label: '可试读', value: previewIds.length })
    if (inStockPage) stats.push({ label: '有货', value: inStockPage.totalElements })
    heroStats.value = stats
    heroHotKeywords.value = Array.isArray(hot) ? hot.filter(k => k?.keyword?.trim()) : []
    const previewId = previewIds[0]
    if (previewId) {
      heroPreviewBook.value = editorBooks.value.find(b => b.id === previewId)
        || await api.book(previewId).catch(() => null)
    }
  } catch {
    heroStats.value = []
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

// 列表请求序号（首页第八轮）：快速切换筛选/翻页时旧响应可能后到并覆盖新结果，
// 只让最新一次 load 落地（结果/零结果兜底/loadError/loading 收尾同理）。
let loadSeq = 0

async function load() {
  const seq = ++loadSeq
  loading.value = true
  // 分类与书目解耦（首页第十轮）：此前 Promise.all 分类失败连带丢弃已成功的书目、
  // 整区伪装空；现分类失败保留旧分类，书目成功即落地。
  const [catsRes, dataRes] = await Promise.allSettled([
    api.categories(),
    api.books({
      page: page.value,
      size: 24,
      categoryId: activeCategory.value || undefined,
      q: query.value || undefined,
      ...filters.value,
    }),
  ])
  if (seq !== loadSeq) return
  try {
    if (catsRes.status === 'fulfilled') categories.value = catsRes.value
    if (dataRes.status === 'rejected') throw dataRes.reason
    const data = dataRes.value
    // URL 页码越界钳制：超过末页 replace 到末页、结果为 0 却带 page>1 去掉 page，
    // 不把「页码不存在」误报成没有符合条件的商品；watch 会以新页码重新 load。
    if (page.value > 1 && page.value > data.totalPages) {
      const target = data.totalPages >= 1 ? data.totalPages : 1
      await router.replace({ path: '/', query: { ...route.query, page: target > 1 ? String(target) : undefined } }).catch(() => undefined)
      return
    }
    result.value = data
    loadError.value = ''
    // 仅当 URL q 非空且本次真实结果为 0 时才拉兜底推荐；其它情况清空并作废在途推荐请求。
    const urlQ = typeof route.query.q === 'string' ? route.query.q.trim() : ''
    if (urlQ && data.items.length === 0) {
      loadZeroResultFallback()
    } else {
      zeroResultFallbackSeq++
      zeroResultBooks.value = []
    }
  } catch (e) {
    if (seq !== loadSeq) return
    zeroResultFallbackSeq++
    zeroResultBooks.value = []
    // 失败保留旧 result 不白屏；常驻 loadError 明示（首载走错误态，刷新失败上方提示+重试）。
    loadError.value = e instanceof Error ? e.message : '书目加载失败，请稍后重试'
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

onMounted(() => {
  load()
  loadDiscovery()
})

watch(() => route.query, () => {
  query.value = typeof route.query.q === 'string' ? route.query.q : ''
  activeCategory.value = typeof route.query.categoryId === 'string' ? route.query.categoryId : null
  // 页码以 URL 为准；搜索/分类/筛选变更的导航都不带 page，自然回到第 1 页。
  page.value = parsePage(route.query.page)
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


/** 首页发现区跳分类：清空旧搜索词，直接以干净 categoryId 进入书目区并滚动到列表。 */
function scrollToCatalog() {
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  document.getElementById('catalog')?.scrollIntoView({ behavior: reduce ? 'auto' : 'smooth', block: 'start' })
}

async function goCategory(id: string | null) {
  await router.push({ path: '/', query: id ? { categoryId: id } : {} }).catch(() => undefined)
  await nextTick()
  scrollToCatalog()
}

function changeFilters(patch: Partial<CatalogFilters>) {
  router.push({ path: '/', query: navQuery({ ...filters.value, ...patch }) })
}

function clearFilters() {
  query.value = ''
  activeCategory.value = null
  router.push({ path: '/', query: {} })
}

async function changePage(p: number) {
  if (p === page.value || loading.value) return
  // 页码写进 URL（push，后退可回上一页）；load 由 route.query watch 触发。
  await router.push({ path: '/', query: { ...route.query, page: p > 1 ? String(p) : undefined } }).catch(() => undefined)
  await nextTick()
  scrollToCatalog()
}
</script>

<template>
  <div>
    <!-- 非筛选首页上半部：类目胶囊行 → 玻璃轮播 → 常驻搜索条，随后紧接商品流 -->
    <template v-if="!isFiltering">
      <HeroCarousel
        :slides="heroSlides"
        :stats="heroStats"
        :categories="categories"
        :shelf-books="editorBooks"
        :hot-keywords="heroHotKeywords"
        :preview-book="heroPreviewBook"
        @select-category="goCategory"
        @search-keyword="(kw) => router.push({ path: '/', query: { q: kw } })"
      >
        <template #fallback>
          <section class="relative min-h-[240px] flex items-center overflow-hidden rounded-lg bg-surface px-6 py-8 sm:px-10">
            <div class="relative max-w-2xl">
              <h1 class="text-2xl font-semibold tracking-tight text-ink leading-tight">
                纸间书店 · 精选在架好书
              </h1>
              <p class="mt-3 text-sm sm:text-base text-muted leading-relaxed max-w-lg">
                搜索书名、作者快速找书，支持试读的图书可先读再决定。右下角 AI 助手只按店内真实书目、FAQ 与公开试读作答。
              </p>
              <form class="mt-6 flex flex-col sm:flex-row gap-2.5 max-w-lg" role="search" aria-label="搜索图书" @submit.prevent="submitSearch">
                <label for="home-search-input" class="sr-only">搜索书名、作者或关键词</label>
                <input id="home-search-input" name="q" v-model="query" type="search" maxlength="100" autocomplete="off" enterkeyhint="search" placeholder="搜索书名、作者，如「算法」「三体」…" class="input-field flex-1 min-w-0" />
                <button type="submit" class="btn-primary !px-6 shrink-0">搜索</button>
              </form>
              <HotSearchKeywords />
            </div>
          </section>
        </template>
      </HeroCarousel>

    </template>

    <!-- 筛选视图顶部紧凑搜索条：保留搜索入口又不让首屏板块淹没筛选结果 -->
    <section v-else class="section-surface py-2">
      <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3 mb-3">
        <h1 class="text-lg sm:text-xl font-bold text-ink">搜索与分类筛选</h1>
        <button type="button" class="btn-ghost !py-1.5 !px-3.5 text-xs self-start sm:self-auto" @click="clearFilters">返回完整首页</button>
      </div>
      <form class="flex flex-col sm:flex-row gap-2.5" role="search" aria-label="搜索图书" @submit.prevent="submitSearch">
        <label for="filter-search-input" class="sr-only">搜索书名、作者或关键词</label>
        <input id="filter-search-input" name="q" v-model="query" type="search" maxlength="100" autocomplete="off" enterkeyhint="search" placeholder="搜索书名、作者或关键词…" class="input-field flex-1 min-w-0" />
        <button type="submit" class="btn-primary shrink-0">搜索</button>
      </form>
      <HotSearchKeywords />
    </section>

    <!-- 核心商品流：桌面 5~6 列白卡，移动双列，紧跟轮播/搜索区 -->
    <section id="catalog" class="mt-5 scroll-mt-20" :aria-busy="loading" aria-labelledby="catalog-heading">
      <div class="flex flex-wrap items-center justify-between gap-3 mb-3 sm:mb-4">
        <div class="flex items-center gap-2.5">
          <h2 id="catalog-heading" class="text-lg sm:text-xl font-bold text-ink">{{ activeCategory ? categories.find(c => c.id === activeCategory)?.name || '分类书目' : (isFiltering ? '搜索结果' : '精选商品') }}</h2>
          <span v-if="result" class="text-xs text-muted tabular-nums" aria-live="polite">共 {{ result.totalElements }} 件商品</span>
        </div>
        <button
          v-if="!isFiltering"
          type="button"
          class="text-xs text-muted hover:text-brand-text transition rounded-sm focus-visible:ring-2 ring-accent-muted/50 outline-none"
          :aria-pressed="filters.sort === 'ratingDesc'"
          @click="changeFilters({ sort: filters.sort === 'ratingDesc' ? 'name' : 'ratingDesc' })"
        >{{ filters.sort === 'ratingDesc' ? '返回综合排序' : '按评分排序 →' }}</button>
      </div>

      <div class="section-surface mb-3">
        <CatalogToolbar :filters="filters" @change="changeFilters" />
      </div>

      <!-- 骨架只留尚无数据的首载（首页第十轮）：已有网格刷新时保留旧内容，不整表替换跳版 -->
      <div v-if="loading && !result" class="grid grid-cols-2 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-3 sm:gap-4">
        <p class="sr-only" role="status">正在加载书目…</p>
        <SkeletonCard v-for="n in 12" :key="n" aria-hidden="true" />
      </div>
      <!-- 首载失败显加载失败+重试，不伪装「没有找到符合条件的商品」 -->
      <EmptyState
        v-else-if="loadError && !result"
        title="书目加载失败"
        :description="`没能加载书目（${loadError}），请检查网络后重试。`"
        class="mt-4"
      >
        <button type="button" class="btn-primary" @click="load">重新加载</button>
      </EmptyState>
      <template v-else>
      <p v-if="loadError && result" role="status" class="mt-1 mb-3 text-xs text-muted leading-relaxed">
        书目刷新失败（{{ loadError }}），以下为上次加载的内容。
        <button type="button" class="ml-1 font-medium text-brand-text underline underline-offset-4 rounded-sm focus-visible:ring-2 ring-accent-muted/50 outline-none" @click="load">重新加载</button>
      </p>
      <template v-if="!result || result.items.length === 0">
        <!-- 区分「搜索零结果（URL q 非空）」与「分类/筛选为空」；q 用 Vue 插值天然转义，不用 v-html -->
        <EmptyState
          :title="emptySearchQuery ? `没找到「${emptySearchQuery}」相关的书` : '没有找到符合条件的商品'"
          :description="emptySearchQuery
            ? '换个关键词或清除筛选再试试，也可以看看下面评分靠前的书。'
            : '换个分类、关键词、排序或价格区间试试，也可以清除筛选浏览全部商品。'"
          class="mt-4"
        >
          <button type="button" class="btn-primary" @click="clearFilters">清除筛选</button>
        </EmptyState>

        <!-- 搜索零结果兜底推荐：全部来自现有 GET /api/books?sort=ratingDesc 真实图书，失败或无书整区隐藏 -->
        <section v-if="emptySearchQuery && zeroResultBooks.length" class="mt-8" aria-labelledby="zero-result-heading">
          <h3 id="zero-result-heading" class="text-base font-semibold text-ink mb-3">评分靠前的书</h3>
          <div class="grid grid-cols-2 md:grid-cols-4 gap-3 sm:gap-4">
            <BookCard v-for="book in zeroResultBooks" :key="book.id" :book="book" />
          </div>
        </section>
      </template>
      <template v-else>
        <div class="grid grid-cols-2 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-3 sm:gap-4">
          <BookCard v-for="book in result.items" :key="book.id" :book="book" />
        </div>
        <PaginationBar
          :page="result.page"
          :total-pages="result.totalPages"
          :total-elements="result.totalElements"
          @change="changePage"
        />
      </template>
      </template>
    </section>

    <!-- 首页补充楼层（墨黑点缀，不大面积铺色） -->
    <template v-if="!isFiltering">
      <!-- 高评分榜（全无真实评价时自动改为「编辑推荐」口径，不编造分数） -->
      <section v-if="rankBooks.length" class="mt-9 section-surface" aria-labelledby="rank-heading">
        <div class="flex flex-wrap items-center justify-between gap-3 mb-4">
          <div class="flex items-center gap-2.5">
              <h2 id="rank-heading" class="text-lg sm:text-xl font-bold text-ink">{{ rankMode === 'rating' ? '读者高评分榜' : '编辑推荐书单' }}</h2>
            <span class="hidden sm:inline text-xs text-muted">
              {{ rankMode === 'rating' ? '按真实读者平均分排序' : '按真实评价条数整理' }}
            </span>
          </div>
          <button
            type="button"
            class="text-xs font-medium text-brand-text hover:underline rounded-sm focus-visible:ring-2 ring-accent-muted/50 outline-none"
            @click="changeFilters({ sort: rankMode === 'rating' ? 'ratingDesc' : 'reviewCountDesc' })"
          >按此排序查看全部 →</button>
        </div>
        <ol class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-5 gap-x-6 gap-y-1">
          <li v-for="(book, i) in rankBooks" :key="book.id">
            <RouterLink :to="`/books/${book.id}`" :aria-label="`第 ${i + 1} 名：《${book.name}》，${book.author}，¥${formatPrice(book.price)}`" class="group flex items-center gap-3 border-t border-line/60 py-3 transition h-full rounded-sm focus-visible:ring-2 ring-accent-muted/50 outline-none">
              <span class="text-xl font-bold w-6 shrink-0 text-center tabular-nums" :class="i < 3 ? 'text-brand-text' : 'text-muted'">
                {{ i + 1 }}
              </span>
              <div class="w-14 shrink-0">
                <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
              </div>
              <div class="flex-1 min-w-0">
                <p class="text-sm font-medium text-ink truncate group-hover:text-brand-text transition">{{ book.name }}</p>
                <p class="text-xs text-muted mt-0.5 truncate">{{ book.author }}</p>
                <div class="flex items-baseline justify-between gap-2 mt-1">
                  <span class="text-base font-bold text-brand-text tabular-nums">¥{{ formatPrice(book.price) }}</span>
                  <span v-if="rankMode === 'rating' && book.averageRating !== null" class="text-xs text-muted shrink-0 tabular-nums">{{ book.averageRating.toFixed(1) }} 分</span>
                </div>
              </div>
            </RouterLink>
          </li>
        </ol>
      </section>

      <!-- 编辑推荐 / 热门书单：横向滚动书卡行，复用 BookCard -->
      <section v-if="editorBooks.length" class="mt-9" aria-labelledby="hot-heading">
        <div class="flex items-center justify-between gap-4 mb-3">
          <div class="flex items-center gap-2.5">
              <h2 id="hot-heading" class="text-lg sm:text-xl font-bold text-ink">热门书单</h2>
          </div>
          <span class="text-xs text-muted shrink-0">左右滑动浏览 →</span>
        </div>
        <div class="home-hscroll flex gap-3 sm:gap-4 overflow-x-auto pb-3 -mx-1 px-1 snap-x snap-mandatory rounded-lg focus-visible:ring-2 ring-accent-muted/50 outline-none" role="region" aria-label="热门书单横向列表，可左右滚动" tabindex="0">
          <div v-for="book in editorBooks" :key="book.id" class="w-[190px] sm:w-[228px] shrink-0 snap-start">
            <BookCard :book="book" />
          </div>
        </div>
      </section>

      <!-- 专题书单：按真实分类取书 -->
      <section v-if="topics.length" class="mt-9" aria-labelledby="topics-heading">
        <div class="flex items-center gap-2.5 mb-3">
          <h2 id="topics-heading" class="text-lg sm:text-xl font-bold text-ink">分类精选</h2>
        </div>
        <div class="grid grid-cols-1 lg:grid-cols-3 gap-4">
          <article v-for="topic in topics" :key="topic.category.id" class="flex flex-col">
            <div class="flex items-baseline justify-between gap-2">
              <h3 class="text-base font-semibold text-ink">{{ topic.category.name }}</h3>
              <span class="text-xs text-muted shrink-0 tabular-nums">共 {{ topic.total }} 本</span>
            </div>
            <p class="mt-1 text-xs text-muted leading-relaxed line-clamp-1">
              {{ topic.category.description || '本店在架分类图书。' }}
            </p>

            <div class="mt-3 grid gap-3" :class="topic.books.length >= 3 ? 'grid-cols-3' : 'grid-cols-2'">
              <RouterLink
                v-for="book in topic.books.slice(0, 3)"
                :key="book.id"
                :to="`/books/${book.id}`"
                class="block rounded focus-visible:ring-2 ring-accent-muted/50 outline-none"
                :title="book.name"
                :aria-label="`查看《${book.name}》详情`"
              >
                <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
              </RouterLink>
            </div>

            <div class="mt-auto pt-4">
              <button
                type="button"
                class="text-left text-xs font-medium text-ink underline decoration-line underline-offset-4 hover:decoration-ink rounded-sm focus-visible:ring-2 ring-accent-muted/50 outline-none"
                @click="goCategory(topic.category.id)"
              >
                查看「{{ topic.category.name }}」全部商品 →
              </button>
            </div>
          </article>
        </div>
      </section>

      <!-- 服务说明条：只陈述当前已上线的真实功能，不写运费/包邮/退换承诺 -->
      <section class="mt-10 grid grid-cols-2 lg:grid-cols-5 gap-x-8 gap-y-5 border-t border-line/60 pt-6" aria-label="服务说明">
        <div v-for="item in serviceItems" :key="item.tag">
          <h3 class="text-sm font-semibold text-ink">{{ item.title }}</h3>
          <p class="mt-1.5 text-xs leading-relaxed text-muted">{{ item.desc }}</p>
        </div>
      </section>
    </template>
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
