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
    result.value = await api.books({ page: page.value, size: 20, categoryId: id, ...filters.value })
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
    <div class="card-surface p-4 sm:p-6 mb-4">
      <div class="flex flex-wrap items-baseline justify-between gap-2">
        <h1 class="text-xl sm:text-2xl font-bold text-ink">{{ current()?.name || '分类书目' }}</h1>
        <span v-if="result" class="text-xs text-muted">共 {{ result.totalElements }} 本</span>
      </div>
      <p class="text-xs sm:text-sm text-muted mt-1.5">{{ current()?.description || '按分类挑选本店在架图书。' }}</p>
    </div>
    <CategoryPills :categories="categories" :active-id="String(route.params.id || '')" @select="id => router.push(id ? `/category/${id}` : '/')" />
    <CatalogToolbar :filters="filters" @change="changeFilters" />

    <div v-if="loading" class="grid grid-cols-2 md:grid-cols-4 lg:grid-cols-5 gap-3 sm:gap-4 mt-4">
      <SkeletonCard v-for="n in 10" :key="n" />
    </div>
    <EmptyState v-else-if="!result?.items.length" title="这个分类还没有书" description="换个排序或价格区间试试，也可以清除筛选后去其他分类逛逛。" class="mt-4">
      <button class="btn-primary" @click="clearFilters">清除筛选</button>
      <RouterLink to="/" class="btn-ghost">返回首页</RouterLink>
    </EmptyState>
    <template v-else>
      <div class="grid grid-cols-2 md:grid-cols-4 lg:grid-cols-5 gap-3 sm:gap-4 mt-4">
        <BookCard v-for="book in result.items" :key="book.id" :book="book" />
      </div>
      <PaginationBar :page="result.page" :total-pages="result.totalPages" :total-elements="result.totalElements"
        @change="changePage" />
    </template>
  </div>
</template>
