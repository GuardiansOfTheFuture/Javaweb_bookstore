<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, formatPrice } from '@/api/client'
import type { Book } from '@/api/types'
import BookCover from '@/components/BookCover.vue'
import EmptyState from '@/components/EmptyState.vue'
import FavoriteButton from '@/components/FavoriteButton.vue'
import ReviewSection from '@/components/ReviewSection.vue'
import StockBadge from '@/components/StockBadge.vue'
import { useToastStore } from '@/stores/toast'
import { useCartStore } from '@/stores/cart'

const route = useRoute()
const router = useRouter()
const cart = useCartStore()
const toast = useToastStore()
const book = ref<Book | null>(null)
const loading = ref(true)
const quantity = ref(1)
const error = ref('')
const outOfStock = computed(() => book.value?.stock === 0)
const maxQuantity = computed(() => {
  const stock = book.value?.stock
  return stock === null || stock === undefined ? 99 : Math.min(99, stock)
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    book.value = await api.book(String(route.params.id))
    quantity.value = 1
  } catch (e) {
    error.value = e instanceof Error ? e.message : '图书加载失败'
    book.value = null
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(() => route.params.id, load)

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
</script>

<template>
  <div>
    <RouterLink to="/" class="text-xs text-muted hover:text-accent transition">← 返回书目</RouterLink>

    <div v-if="loading" class="mt-8 grid grid-cols-1 md:grid-cols-2 gap-10 max-w-4xl">
      <div class="skeleton aspect-[3/4] rounded-2xl max-w-sm w-full mx-auto"></div>
      <div class="space-y-4 pt-6">
        <div class="skeleton h-8 w-2/3 rounded"></div>
        <div class="skeleton h-4 w-1/3 rounded"></div>
        <div class="skeleton h-24 w-full rounded"></div>
        <div class="skeleton h-12 w-1/2 rounded"></div>
      </div>
    </div>

    <EmptyState v-else-if="!book" title="没有找到这本书" :description="error" class="mt-8">
      <RouterLink to="/" class="btn-primary">去看看其他书</RouterLink>
    </EmptyState>

    <div v-else class="mt-8 grid grid-cols-1 md:grid-cols-12 gap-8 lg:gap-14 items-start">
      <div class="md:col-span-5 lg:col-span-5">
        <div class="max-w-sm mx-auto md:mx-0 md:sticky md:top-32">
          <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
        </div>
      </div>

      <div class="md:col-span-7 lg:col-span-7 animate-in">
        <RouterLink v-if="book.categoryId" :to="`/category/${book.categoryId}`" class="pill text-xs">
          {{ book.categoryName || '图书分类' }}
        </RouterLink>
        <h1 class="font-display text-3xl sm:text-4xl font-semibold mt-4 leading-tight">{{ book.name }}</h1>
        <p class="text-sm text-muted mt-3">{{ book.author }}</p>

        <div class="mt-8 flex flex-wrap items-center gap-3">
          <span class="text-sm text-muted">定价</span>
          <span class="text-lg text-accent">¥</span>
          <span class="font-display text-4xl font-semibold text-accent">{{ formatPrice(book.price) }}</span>
          <StockBadge :stock="book.stock" class="ml-1" />
        </div>
        <p class="text-xs text-muted mt-2">价格以书目页面和提交订单时显示为准；库存以页面显示为准（未维护时显示「库存未知」），下单前如有需要可联系店主确认。</p>

        <div class="mt-8">
          <h2 class="text-xs uppercase tracking-[0.2em] text-muted font-medium">内容简介</h2>
          <p class="mt-3 text-sm leading-7 text-ink/85">{{ book.description || '暂无简介。' }}</p>
        </div>

        <div class="mt-10 flex flex-wrap items-center gap-4">
          <div class="flex items-center rounded-full border border-line bg-surface">
            <button @click="quantity = Math.max(1, quantity - 1)" :disabled="outOfStock" class="w-10 h-11 text-muted hover:text-accent disabled:opacity-40" aria-label="减少数量">−</button>
            <span class="w-8 text-center text-sm font-medium">{{ quantity }}</span>
            <button @click="quantity = Math.min(maxQuantity, quantity + 1)" :disabled="outOfStock || quantity >= maxQuantity" class="w-10 h-11 text-muted hover:text-accent disabled:opacity-40" aria-label="增加数量">+</button>
          </div>
          <button @click="addToCart(false)" :disabled="outOfStock" class="btn-ghost">{{ outOfStock ? '暂时缺货' : '加入购物车' }}</button>
          <button @click="addToCart(true)" :disabled="outOfStock" class="btn-primary">{{ outOfStock ? '暂时缺货' : '立即购买' }}</button>
          <FavoriteButton :book-id="book.id" variant="label" />
        </div>
        <p v-if="book.stock !== null && quantity >= book.stock && book.stock > 0" class="text-[11px] text-muted mt-3">
          已达当前库存上限（{{ book.stock }} 本）
        </p>
      </div>
    </div>

    <ReviewSection v-if="book" :book-id="book.id" />
  </div>
</template>
