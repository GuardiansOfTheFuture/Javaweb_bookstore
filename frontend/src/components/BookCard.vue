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
// 加购 pending 以 cart store 互斥标记为准：同书多卡同步，本书显示「加入中…」。
const addingThis = computed(() => cart.addingBookId === props.book.id)
const addDisabled = computed(() => props.book.stock === 0 || cart.addingBookId !== null || cart.checkoutInProgress)
const hasRating = computed(() =>
  props.book.averageRating !== null
  && props.book.averageRating !== undefined
  && (props.book.reviewCount ?? 0) > 0)
</script>

<template>
  <!-- 电商商品卡：封面、两行截断标题、冷白大号价格（深色默认）、真实评分/评价数、真实库存与分类纯文字、可试读只标一次 -->
  <article class="group bg-surface border border-line/60 hover:border-accent-muted/50 transition-colors rounded-xl p-3.5 flex flex-col">
    <div class="relative">
      <RouterLink :to="`/books/${book.id}`" :aria-label="`查看《${book.name}》详情`" class="block relative overflow-hidden rounded bg-canvas shadow-[0_6px_18px_rgba(15,23,42,0.14)] focus-visible:ring-2 ring-accent-muted/50 outline-none">
        <BookCover :image="book.image" :title="book.name" :author="book.author" :seed="book.id" />
      </RouterLink>
      <FavoriteButton :book-id="book.id" :book-name="book.name" class="absolute top-2 right-2" />
    </div>

    <div class="flex-1 flex flex-col pt-3">
      <RouterLink
        :to="`/books/${book.id}`"
        :title="book.name"
        class="text-[13px] sm:text-[15px] font-medium leading-snug text-ink group-hover:text-brand-text transition-colors line-clamp-2 min-h-[2.4em] rounded-sm focus-visible:ring-2 ring-accent-muted/50 outline-none"
      >
        {{ book.name }}
      </RouterLink>

      <!-- 真实评分/评价数（无评价如实「暂无评分」，不编 0 分） -->
      <div v-if="hasRating" class="mt-1.5 flex items-center gap-1 text-xs" role="img" :aria-label="`评分 ${book.averageRating?.toFixed(1)} 分，共 ${book.reviewCount} 条评价`">
        <template>
          <svg class="w-3 h-3 text-brand-text shrink-0" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
            <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
          </svg>
          <span class="font-semibold text-ink tabular-nums">{{ book.averageRating?.toFixed(1) }}</span>
          <span class="text-muted truncate tabular-nums">（{{ book.reviewCount }} 条评价）</span>
        </template>
      </div>

      <!-- 分类纯文字；可试读只在封面徽标出现一次，不重复标注 -->
      <p class="mt-1 text-xs text-muted"><span v-if="book.categoryName">{{ book.categoryName }}</span><span v-if="hasPreview" class="text-preview-teal-text font-medium">{{ book.categoryName ? ' · ' : '' }}可试读</span></p>

      <div class="mt-auto pt-2.5 space-y-2">
        <div class="flex items-baseline justify-between gap-1 flex-wrap">
          <div class="text-brand-text font-bold tabular-nums leading-none">
            <span class="text-xs sm:text-sm mr-0.5">¥</span><span class="text-2xl">{{ formatPrice(book.price) }}</span>
          </div>
          <StockBadge :stock="book.stock" />
        </div>
        <button
          type="button"
          @click="cart.add(book.id)"
          :disabled="addDisabled"
          :aria-busy="addingThis"
          :aria-label="book.stock === 0 ? `《${book.name}》暂时缺货` : addingThis ? `正在将《${book.name}》加入购物车` : `将《${book.name}》加入购物车`"
          class="btn-primary w-full !px-2 !py-2 !text-[13px] !rounded-md"
        >
          {{ book.stock === 0 ? '暂时缺货' : addingThis ? '加入中…' : '加入购物车' }}
        </button>
      </div>
    </div>
  </article>
</template>
