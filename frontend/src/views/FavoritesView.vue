<script setup lang="ts">
import { onMounted } from 'vue'
import type { Book } from '@/api/types'
import BookCard from '@/components/BookCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'
import { useFavoritesStore } from '@/stores/favorites'

const favorites = useFavoritesStore()

onMounted(() => favorites.refresh())

function cancel(book: Book) {
  void favorites.remove(book.id)
}

/** 收藏时间是后端 LocalDateTime 的 ISO 字符串；解析失败时静默不显示，不白屏。 */
function favoritedAtText(value: string): string {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return date.toLocaleString('zh-CN', { hour12: false })
}
</script>

<template>
  <div>
    <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Wishlist</p>
    <div class="flex items-end justify-between gap-4 mt-2">
      <h1 class="font-display text-3xl sm:text-4xl font-semibold">我的收藏</h1>
      <span v-if="!favorites.loading" class="text-xs text-muted shrink-0">共 {{ favorites.count }} 本</span>
    </div>
    <p class="text-sm text-muted mt-3 leading-relaxed">
      想买又暂时不下单的书先放这里；收藏会保存在账号里，换设备或刷新页面后依然在。
    </p>

    <div v-if="favorites.loading" class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-8">
      <SkeletonCard v-for="n in 3" :key="n" />
    </div>

    <EmptyState
      v-else-if="favorites.count === 0"
      title="还没有收藏任何书"
      description="看到喜欢的书，点一下封面右上角的心形就能存到这里；去逛逛书目吧。"
      class="mt-8"
    >
      <RouterLink to="/" class="btn-primary">去逛逛书目</RouterLink>
    </EmptyState>

    <div v-else class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-5 sm:gap-6 mt-8 animate-in">
      <div v-for="f in favorites.items" :key="f.book.id" class="space-y-2">
        <BookCard :book="f.book" />
        <div class="flex items-center justify-between gap-2 px-1">
          <span class="text-[11px] text-muted">{{ favoritedAtText(f.favoritedAt) ? `收藏于 ${favoritedAtText(f.favoritedAt)}` : '已收藏' }}</span>
          <button
            type="button"
            class="text-xs text-muted hover:text-rose-500 transition"
            :aria-label="`取消收藏《${f.book.name}》`"
            @click="cancel(f.book)"
          >
            取消收藏
          </button>
        </div>
        <p v-if="f.book.stock === 0" class="text-[11px] text-amber-700 dark:text-amber-400 px-1 leading-relaxed">
          《{{ f.book.name }}》暂时缺货，暂时无法加入购物车，等补货后再来。
        </p>
      </div>
    </div>
  </div>
</template>
