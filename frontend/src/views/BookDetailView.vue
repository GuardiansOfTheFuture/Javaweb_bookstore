<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, formatPrice } from '@/api/client'
import type { Book, RelatedBook, RelatedBookReason } from '@/api/types'
import BookCover from '@/components/BookCover.vue'
import EmptyState from '@/components/EmptyState.vue'
import FavoriteButton from '@/components/FavoriteButton.vue'
import RatingBadge from '@/components/RatingBadge.vue'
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
const related = ref<RelatedBook[]>([])
const relatedLoading = ref(true)
const relatedError = ref('')
let detailSeq = 0
let relatedSeq = 0
const outOfStock = computed(() => book.value?.stock === 0)
const maxQuantity = computed(() => {
  const stock = book.value?.stock
  return stock === null || stock === undefined ? 99 : Math.min(99, stock)
})

async function load() {
  const seq = ++detailSeq
  loading.value = true
  error.value = ''
  try {
    const loaded = await api.book(String(route.params.id))
    if (seq !== detailSeq) return
    book.value = loaded
    quantity.value = 1
  } catch (e) {
    if (seq !== detailSeq) return
    error.value = e instanceof Error ? e.message : '图书加载失败'
    book.value = null
  } finally {
    if (seq === detailSeq) loading.value = false
  }
}

async function loadRelated() {
  const seq = ++relatedSeq
  relatedLoading.value = true
  relatedError.value = ''
  related.value = []
  try {
    const rows = await api.relatedBooks(String(route.params.id), 6)
    if (seq !== relatedSeq) return
    related.value = rows
  } catch (e) {
    if (seq !== relatedSeq) return
    relatedError.value = e instanceof Error && e.message ? e.message : '相关推荐暂时加载不出来，请稍后重试'
  } finally {
    if (seq === relatedSeq) relatedLoading.value = false
  }
}

function loadPage() {
  void load()
  void loadRelated()
}

// 从推荐卡片跳另一本书时 route.params.id 变化，重新拉取详情、评价（ReviewSection 监听 bookId）与相关推荐。
onMounted(loadPage)
watch(() => route.params.id, loadPage)

function reasonText(reason: RelatedBookReason) {
  if (reason === 'SAME_AUTHOR') return '同作者'
  if (reason === 'SAME_CATEGORY') return '同分类'
  return '热门推荐'
}

function reasonClass(reason: RelatedBookReason) {
  if (reason === 'SAME_AUTHOR') return 'bg-primary text-on-primary'
  if (reason === 'SAME_CATEGORY') return 'bg-mist text-secondary border border-mist'
  return 'bg-mist/80 text-secondary border border-mist'
}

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
    <RouterLink to="/" class="text-xs text-muted hover:text-accent-muted transition">← 返回书目</RouterLink>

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
          <span class="text-lg text-ink">¥</span>
          <span class="font-display text-4xl font-semibold text-ink">{{ formatPrice(book.price) }}</span>
          <StockBadge :stock="book.stock" class="ml-1" />
        </div>
        <p class="text-xs text-muted mt-2">价格以书目页面和提交订单时显示为准；库存以页面显示为准（未维护时显示「库存未知」），下单前如有需要可联系店主确认。</p>

        <div class="mt-8">
          <h2 class="text-xs uppercase tracking-[0.2em] text-muted font-medium">内容简介</h2>
          <p class="mt-3 text-sm leading-7 text-ink/85">{{ book.description || '暂无简介。' }}</p>
        </div>

        <div class="mt-10 flex flex-wrap items-center gap-4">
          <div class="flex items-center rounded-md border border-line bg-surface">
            <button @click="quantity = Math.max(1, quantity - 1)" :disabled="outOfStock" class="w-10 h-11 text-muted hover:text-accent-muted disabled:opacity-40" aria-label="减少数量">−</button>
            <span class="w-8 text-center text-sm font-medium">{{ quantity }}</span>
            <button @click="quantity = Math.min(maxQuantity, quantity + 1)" :disabled="outOfStock || quantity >= maxQuantity" class="w-10 h-11 text-muted hover:text-accent-muted disabled:opacity-40" aria-label="增加数量">+</button>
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

    <ReviewSection v-if="book" :key="book.id" :book-id="book.id" />

    <section v-if="book" class="mt-16 animate-in" aria-label="相关推荐">
      <div class="flex flex-wrap items-end justify-between gap-2">
        <div>
          <h2 class="font-display text-2xl font-semibold">相关推荐</h2>
          <p class="text-xs text-muted mt-1.5">同作者优先 · 同分类相邻 · 按真实读者评分口碑排序</p>
        </div>
        <RouterLink to="/" class="text-xs text-muted hover:text-accent-muted transition">逛逛全部书目 →</RouterLink>
      </div>

      <div v-if="relatedLoading" class="mt-6 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4">
        <div v-for="n in 6" :key="n" class="card-surface p-3.5 space-y-3">
          <div class="skeleton aspect-[3/4] rounded-xl"></div>
          <div class="skeleton h-4 w-4/5 rounded"></div>
          <div class="skeleton h-3 w-2/3 rounded"></div>
          <div class="skeleton h-5 w-1/2 rounded"></div>
        </div>
      </div>

      <div v-else-if="relatedError" class="mt-6 card-surface p-5 flex flex-wrap items-center justify-between gap-3 text-sm text-muted">
        <span>相关推荐暂时没加载出来（{{ relatedError }}），不影响继续查看本书。</span>
        <button type="button" class="btn-ghost text-xs" @click="loadRelated">重新加载推荐</button>
      </div>

      <EmptyState
        v-else-if="related.length === 0"
        title="暂时没有更多相关推荐"
        description="店里目前可推荐的其他书不多，欢迎回书目看看新上架。"
        class="mt-6"
      >
        <RouterLink to="/" class="btn-primary">浏览全部图书</RouterLink>
      </EmptyState>

      <div v-else class="mt-6 grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4">
        <article
          v-for="item in related"
          :key="item.id"
          class="group card-surface p-3.5 flex flex-col transition-all duration-300 hover:border-accent-muted/40"
        >
          <RouterLink :to="`/books/${item.id}`" class="relative block overflow-hidden rounded-md">
            <BookCover :image="item.image" :title="item.name" :author="item.author" :seed="item.id" />
            <span class="absolute top-2.5 left-2.5 rounded-sm px-2.5 py-1 text-[10px] font-medium tracking-wider backdrop-blur" :class="reasonClass(item.reason)">
              {{ reasonText(item.reason) }}
            </span>
          </RouterLink>
          <div class="flex-1 flex flex-col pt-3">
            <RouterLink :to="`/books/${item.id}`" class="font-display text-sm font-semibold leading-snug group-hover:text-accent-muted transition-colors line-clamp-2">
              {{ item.name }}
            </RouterLink>
            <p class="text-xs text-muted mt-1.5 truncate">{{ item.author }}</p>
            <div class="h-6 flex items-center mt-2">
              <RatingBadge :average-rating="item.averageRating" :review-count="item.reviewCount" />
            </div>
            <div class="mt-auto pt-3 flex flex-wrap items-center justify-between gap-2">
              <div>
                <span class="text-[11px] text-muted mr-0.5">¥</span>
                <span class="font-display text-lg font-semibold text-ink">{{ formatPrice(item.price) }}</span>
              </div>
              <StockBadge :stock="item.stock" />
            </div>
          </div>
        </article>
      </div>
    </section>
  </div>
</template>
