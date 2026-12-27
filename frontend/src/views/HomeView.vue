<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '@/api/client'
import type { Book, Category, PageResponse } from '@/api/types'
import BookCard from '@/components/BookCard.vue'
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
  page.value = 1
  load()
})

function submitSearch() {
  router.push({ path: '/', query: { q: query.value.trim() || undefined } })
}

function selectCategory(id: string | null) {
  router.push({ path: '/', query: { categoryId: id || undefined, q: query.value || undefined } })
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

      <div v-if="loading" class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-6">
        <SkeletonCard v-for="n in 6" :key="n" />
      </div>
      <EmptyState
        v-else-if="!result || result.items.length === 0"
        title="这个书架还是空的"
        description="换个分类或关键词试试，也可以点右下角让 AI 荐书助手帮你找。"
        class="mt-6"
      >
        <button class="btn-primary" @click="query = ''; selectCategory(null)">查看全部书目</button>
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
