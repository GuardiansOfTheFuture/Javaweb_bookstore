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

const route = useRoute()
const router = useRouter()
const categories = ref<Category[]>([])
const result = ref<PageResponse<Book> | null>(null)
const loading = ref(true)
const page = ref(1)

const current = () => categories.value.find(c => c.id === route.params.id)

async function load() {
  const id = String(route.params.id || '')
  loading.value = true
  try {
    if (!categories.value.length) categories.value = await api.categories()
    result.value = await api.books({ page: page.value, size: 9, categoryId: id })
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(() => route.params.id, () => { page.value = 1; load() })
</script>

<template>
  <div>
    <div class="mb-8">
      <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Browse by Category</p>
      <h1 class="font-display text-3xl sm:text-4xl font-semibold mt-2">{{ current()?.name || '分类书目' }}</h1>
      <p class="text-sm text-muted mt-2">{{ current()?.description || '按主题挑选一本适合此刻的书。' }}</p>
    </div>
    <CategoryPills :categories="categories" :active-id="String(route.params.id || '')" @select="id => router.push(id ? `/category/${id}` : '/')" />

    <div v-if="loading" class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-6">
      <SkeletonCard v-for="n in 6" :key="n" />
    </div>
    <EmptyState v-else-if="!result?.items.length" title="这个分类还没有书" description="去其他分类逛逛，或返回首页看看全部书目。" class="mt-6">
      <RouterLink to="/" class="btn-primary">返回首页</RouterLink>
    </EmptyState>
    <template v-else>
      <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-6">
        <BookCard v-for="book in result.items" :key="book.id" :book="book" />
      </div>
      <PaginationBar :page="result.page" :total-pages="result.totalPages" :total-elements="result.totalElements"
        @change="p => { page = p; load() }" />
    </template>
  </div>
</template>
