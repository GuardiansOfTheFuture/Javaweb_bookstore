<script setup lang="ts">
import { computed } from 'vue'
import BookCover from './BookCover.vue'
import FavoriteButton from './FavoriteButton.vue'
import StockBadge from './StockBadge.vue'
import { formatPrice } from '@/api/client'
import type { Book } from '@/api/types'
import { useCartStore } from '@/stores/cart'
import { usePreviewStore } from '@/stores/preview'

const props = defineProps<{ book: Book }>()
const cart = useCartStore()
const previewStore = usePreviewStore()

const hasPreview = computed(() => previewStore.hasPreview(props.book.id))
const hasRating = computed(() =>
  props.book.averageRating !== null
  && props.book.averageRating !== undefined
  && (props.book.reviewCount ?? 0) > 0)
</script>

<template>
  <!-- 京东/淘宝式白卡：封面、两行截断标题、大号红价格、真实评分/评价数、真实库存与分类标签、可试读标签 -->
  <article class="group bg-surface border border-line rounded-xl p-2.5 sm:p-3.5 flex flex-col transition-all duration-200 hover:shadow-lift hover:-translate-y-0.5 hover:border-jd-red/30">
    <div class="relative">
      <RouterLink :to="`/books/${book.id}`" class="block relative overflow-hidden rounded-lg bg-canvas">
        <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
      </RouterLink>
      <span
        v-if="hasPreview"
        class="absolute top-2 left-2 rounded-md bg-preview-teal px-1.5 py-0.5 text-[10px] font-medium text-white shadow-sm"
      >可试读</span>
      <FavoriteButton :book-id="book.id" class="absolute top-2 right-2" />
    </div>

    <div class="flex-1 flex flex-col pt-2.5">
      <RouterLink
        :to="`/books/${book.id}`"
        :title="book.name"
        class="text-xs sm:text-sm font-medium leading-snug text-ink group-hover:text-jd-red-text transition-colors line-clamp-2 min-h-[2.4em]"
      >
        {{ book.name }}
      </RouterLink>

      <!-- 真实评分/评价数（无评价如实「暂无评分」，不编 0 分） -->
      <div class="mt-1.5 flex items-center gap-1 text-[11px] min-h-[18px]">
        <template v-if="hasRating">
          <svg class="w-3 h-3 text-jd-red-text shrink-0" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
            <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
          </svg>
          <span class="font-semibold text-ink tabular-nums">{{ book.averageRating?.toFixed(1) }}</span>
          <span class="text-muted truncate">（{{ book.reviewCount }} 条评价）</span>
        </template>
        <span v-else class="text-muted">暂无评分</span>
      </div>

      <!-- 真实标签：分类 + 可试读；绝无编造促销标签 -->
      <div class="mt-1.5 flex flex-wrap items-center gap-1">
        <span v-if="book.categoryName" class="rounded bg-mist px-1.5 py-0.5 text-[10px] text-muted leading-tight">
          {{ book.categoryName }}
        </span>
        <span
          v-if="hasPreview"
          class="rounded bg-preview-teal-soft px-1.5 py-0.5 text-[10px] text-preview-teal-text leading-tight font-medium"
        >可试读</span>
      </div>

      <div class="mt-auto pt-2.5 space-y-2">
        <div class="flex items-baseline justify-between gap-1 flex-wrap">
          <div class="text-jd-red-text font-bold tabular-nums leading-none">
            <span class="text-xs sm:text-sm mr-0.5">¥</span><span class="text-lg sm:text-xl">{{ formatPrice(book.price) }}</span>
          </div>
          <StockBadge :stock="book.stock" />
        </div>
        <button
          type="button"
          @click="cart.add(book.id)"
          :disabled="book.stock === 0"
          class="btn-primary w-full !px-2 !py-1.5 !text-xs !rounded-md"
        >
          {{ book.stock === 0 ? '暂时缺货' : '加入购物车' }}
        </button>
      </div>
    </div>
  </article>
</template>
