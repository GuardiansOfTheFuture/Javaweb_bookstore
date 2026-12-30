<script setup lang="ts">
import { computed } from 'vue'
import { formatPrice } from '@/api/client'
import type { KbBookHit, KbFaqHit, KbPreviewHit } from '@/api/types'
import StockBadge from './StockBadge.vue'

const props = withDefaults(defineProps<{
  books?: KbBookHit[]
  recommendations?: KbBookHit[]
  faqs?: KbFaqHit[]
  previews?: KbPreviewHit[]
  variant?: 'widget' | 'page'
}>(), { variant: 'widget' })
const emit = defineEmits<{ (e: 'navigate'): void }>()

const hasSources = computed(() => Boolean(
  props.books?.length || props.recommendations?.length || props.faqs?.length || props.previews?.length,
))
const gridClass = computed(() => props.variant === 'page' ? 'grid-cols-1 sm:grid-cols-2' : 'grid-cols-1')
</script>

<template>
  <div v-if="hasSources" class="space-y-4" :class="variant === 'page' ? 'mt-5' : 'mt-2.5'">
    <div v-if="books?.length || recommendations?.length">
      <p class="text-[11px] text-muted mb-2">{{ books?.length ? '来源书目 · 点击查看详情' : '店里正在卖的书' }}</p>
      <div class="grid gap-2" :class="gridClass">
        <RouterLink
          v-for="b in [...(books || []), ...(recommendations || [])]"
          :key="`book-${b.id}`"
          :to="`/books/${b.id}`"
          class="group flex items-center gap-3 rounded-lg border border-line bg-surface p-2.5 hover:border-accent-muted/60 transition"
          @click="emit('navigate')"
        >
          <div class="w-9 h-12 rounded-[4px] bg-canvas text-accent-muted flex items-center justify-center font-display text-xs shrink-0">书</div>
          <div class="min-w-0 flex-1">
            <div class="flex items-center justify-between gap-2">
              <p class="text-xs font-medium truncate text-ink">《{{ b.name }}》</p>
              <StockBadge :stock="b.stock" />
            </div>
            <p class="text-[11px] text-muted truncate mt-0.5">
              {{ b.author }} · <span class="text-brand-text font-semibold tabular-nums">¥{{ formatPrice(b.price) }}</span>
            </p>
          </div>
          <span class="text-[11px] text-accent-muted opacity-0 group-hover:opacity-100 transition">查看 →</span>
        </RouterLink>
      </div>
    </div>

    <div v-if="previews?.length">
      <p class="text-[11px] text-muted mb-2">相关试读章节 · 可免费试读前 10%</p>
      <div class="grid gap-2" :class="gridClass">
        <RouterLink
          v-for="(p, idx) in previews"
          :key="`preview-${p.bookId}-${p.chapterNo}-${idx}`"
          :to="`/books/${p.bookId}`"
          class="block rounded-lg border border-preview-teal/25 bg-surface p-3 hover:border-preview-teal transition"
          @click="emit('navigate')"
        >
          <div class="flex items-center justify-between gap-2">
            <p class="text-xs font-medium text-ink truncate">《{{ p.bookName }}》</p>
            <span class="shrink-0 text-[11px] font-medium text-preview-teal-text">免费试读</span>
          </div>
          <p class="text-[11px] text-muted mt-1 truncate">第 {{ p.chapterNo }} 章 · {{ p.chapterTitle }}</p>
          <p v-if="p.snippet" class="text-[11px] text-muted mt-1 line-clamp-2 leading-relaxed">{{ p.snippet }}</p>
        </RouterLink>
      </div>
    </div>

    <div v-if="faqs?.length">
      <p class="text-[11px] text-muted mb-2">常见问题</p>
      <details
        v-for="(f, idx) in faqs"
        :key="`faq-${idx}`"
        class="rounded-lg border border-line bg-surface px-3 py-2.5 text-xs mb-2 last:mb-0"
      >
        <summary class="cursor-pointer text-ink font-medium">{{ f.question }}</summary>
        <p class="text-muted mt-2 leading-relaxed">{{ f.answer }}</p>
      </details>
    </div>
  </div>
</template>
