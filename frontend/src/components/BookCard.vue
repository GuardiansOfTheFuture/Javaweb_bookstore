<script setup lang="ts">
import BookCover from './BookCover.vue'
import FavoriteButton from './FavoriteButton.vue'
import RatingBadge from './RatingBadge.vue'
import StockBadge from './StockBadge.vue'
import { formatPrice } from '@/api/client'
import type { Book } from '@/api/types'
import { useCartStore } from '@/stores/cart'

defineProps<{ book: Book }>()
const cart = useCartStore()
</script>

<template>
  <article class="group card-surface p-3.5 sm:p-4 flex flex-col transition-all duration-300 hover:-translate-y-1.5 hover:shadow-lift">
    <div class="relative">
      <RouterLink :to="`/books/${book.id}`" class="block relative overflow-hidden rounded-xl">
        <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
        <span class="absolute top-2.5 left-2.5 rounded-full bg-canvas/85 backdrop-blur px-2.5 py-1 text-[10px] text-ink/80 tracking-wide">
          {{ book.categoryName || '图书' }}
        </span>
      </RouterLink>
      <FavoriteButton :book-id="book.id" class="absolute top-2.5 right-2.5" />
    </div>

    <div class="flex-1 flex flex-col pt-4 px-0.5">
      <RouterLink :to="`/books/${book.id}`" class="font-display text-base font-semibold leading-snug group-hover:text-accent transition-colors line-clamp-2">
        {{ book.name }}
      </RouterLink>
      <p class="text-xs text-muted mt-1.5 truncate">{{ book.author }}</p>
      <!-- 固定高度徽标行：有评分显示星级，无评分显示弱化「暂无评分」，卡片高度不跳动 -->
      <div class="h-6 flex items-center mt-2">
        <RatingBadge :average-rating="book.averageRating" :review-count="book.reviewCount" />
      </div>
      <p class="text-xs text-muted/90 line-clamp-2 mt-2.5 leading-relaxed">
        {{ book.description || '暂无简介' }}
      </p>
      <div class="mt-auto pt-4 space-y-3">
        <div class="flex items-center justify-between gap-2">
          <div>
            <span class="text-[11px] text-muted">¥</span>
            <span class="font-display text-xl font-semibold text-accent">{{ formatPrice(book.price) }}</span>
          </div>
          <StockBadge :stock="book.stock" />
        </div>
        <button
          @click="cart.add(book.id)"
          :disabled="book.stock === 0"
          class="w-full rounded-full bg-accent-soft text-accent px-3.5 py-2 text-xs font-medium transition-all duration-200 hover:bg-accent hover:text-white active:scale-95 disabled:opacity-45 disabled:cursor-not-allowed disabled:hover:bg-accent-soft disabled:hover:text-accent"
        >
          {{ book.stock === 0 ? '暂时缺货' : '加入购物车' }}
        </button>
      </div>
    </div>
  </article>
</template>
