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
// 与首页共用一套排序/筛选 URL 语义，刷新或分享链接可恢复。
const filters = computed(() => parseFilters(route.query as Record<string, unknown>))

const current = () => categories.value.find(c => c.id === route.params.id)
const categoryPath = () => `/category/${String(route.params.id || '')}`

async function load() {
  const id = String(route.params.id || '')
  loading.value = true
  try {
    if (!categories.value.length) categories.value = await api.categories()
    result.value = await api.books({ page: page.value, size: 9, categoryId: id, ...filters.value })
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '书目加载失败', 'error')
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(() => [route.params.id, route.query], () => { page.value = 1; load() })

function changeFilters(patch: Partial<CatalogFilters>) {
  router.push({ path: categoryPath(), query: filtersToQuery({ ...filters.value, ...patch }) })
}

function clearFilters() {
  router.push({ path: categoryPath(), query: {} })
}

function changePage(p: number) {
  page.value = p
  load()
  window.scrollTo({ top: 220, behavior: 'smooth' })
}
</script>

<template>
  <div>
    <div class="mb-8">
      <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Browse by Category</p>
      <h1 class="font-display text-3xl sm:text-4xl font-semibold mt-2">{{ current()?.name || '分类书目' }}</h1>
      <p class="text-sm text-muted mt-2">{{ current()?.description || '按主题挑选一本适合此刻的书。' }}</p>
    </div>
    <CategoryPills :categories="categories" :active-id="String(route.params.id || '')" @select="id => router.push(id ? `/category/${id}` : '/')" />
    <CatalogToolbar :filters="filters" @change="changeFilters" />

    <div v-if="loading" class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-6">
      <SkeletonCard v-for="n in 6" :key="n" />
    </div>
    <EmptyState v-else-if="!result?.items.length" title="这个分类还没有书" description="换个排序或价格区间试试，也可以清除筛选后去其他分类逛逛。" class="mt-6">
      <button class="btn-primary" @click="clearFilters">清除筛选</button>
      <RouterLink to="/" class="btn-ghost">返回首页</RouterLink>
    </EmptyState>
    <template v-else>
      <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-6">
        <BookCard v-for="book in result.items" :key="book.id" :book="book" />
      </div>
      <PaginationBar :page="result.page" :total-pages="result.totalPages" :total-elements="result.totalElements"
        @change="changePage" />
    </template>
  </div>
</template>
