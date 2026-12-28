<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '@/api/client'
import { filtersToQuery, parseFilters } from '@/api/catalog'
import type { Book, CatalogFilters, Category, PageResponse } from '@/api/types'
import BookCard from '@/components/BookCard.vue'
import CatalogToolbar from '@/components/CatalogToolbar.vue'
import CategoryPills from '@/components/CategoryPills.vue'
import EmptyState from '@/components/EmptyState.vue'
import PaginationBar from '@/components/PaginationBar.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'
import { useToastStore } from '@/stores/toast'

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
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '书目加载失败', 'error')
  } finally {
    loading.value = false
  }
}

onMounted(load)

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
    <section class="relative overflow-hidden rounded-3xl border border-line/70 bg-surface px-6 py-12 sm:px-12 sm:py-16 shadow-soft">
      <div class="absolute -right-20 -top-24 w-80 h-80 rounded-full bg-accent-soft/70 blur-3xl"></div>
      <div class="absolute -left-24 bottom-0 w-64 h-64 rounded-full bg-accent-soft/40 blur-3xl"></div>
      <div class="relative max-w-2xl">
        <span class="inline-flex items-center gap-2 rounded-full bg-accent-soft px-3.5 py-1 text-xs font-medium text-accent">
          知识库 + AI 荐书
        </span>
        <h1 class="mt-6 font-display text-4xl sm:text-5xl lg:text-6xl font-semibold tracking-tight leading-tight">
          把好书，<span class="text-accent">带回家</span>
        </h1>
        <p class="mt-5 text-sm sm:text-base text-muted leading-relaxed max-w-lg">
          按分类慢慢逛，或直接搜索书名、作者。右下角的 AI 助手会先查书店知识库再作答，查不到的绝不瞎编。
        </p>
        <form class="mt-8 flex gap-2 max-w-lg" @submit.prevent="submitSearch">
          <input v-model="query" type="search" placeholder="试试「算法」「人工智能」「三体」…" class="input-field !rounded-full !py-3.5 shadow-soft" />
          <button type="submit" class="btn-primary !px-6 shrink-0">搜索</button>
        </form>
      </div>
    </section>

    <section class="mt-12">
      <div class="flex flex-col sm:flex-row sm:items-end justify-between gap-4 mb-6">
        <div>
          <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Curated Shelf</p>
          <h2 class="font-display text-2xl sm:text-3xl font-semibold mt-1">{{ activeCategory ? categories.find(c => c.id === activeCategory)?.name || '分类书目' : '全部书目' }}</h2>
        </div>
        <span v-if="result" class="text-xs text-muted">共 {{ result.totalElements }} 本</span>
      </div>

      <CategoryPills :categories="categories" :active-id="activeCategory" @select="selectCategory" />
      <CatalogToolbar :filters="filters" @change="changeFilters" />

      <div v-if="loading" class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-6">
        <SkeletonCard v-for="n in 6" :key="n" />
      </div>
      <EmptyState
        v-else-if="!result || result.items.length === 0"
        title="这个书架还是空的"
        description="换个分类、关键词、排序或价格区间试试，也可以清除筛选浏览全部书目。"
        class="mt-6"
      >
        <button class="btn-primary" @click="clearFilters">清除筛选</button>
      </EmptyState>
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
