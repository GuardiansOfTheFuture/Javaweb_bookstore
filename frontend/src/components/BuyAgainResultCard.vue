<script setup lang="ts">
import { computed } from 'vue'
import type { BuyAgainResult } from '@/api/types'

const props = defineProps<{
  result: BuyAgainResult
  caption?: string
}>()

defineEmits<{
  close: []
}>()

const summaryText = computed(() => {
  if (props.result.addedTotalQuantity > 0) {
    return `已加入购物车 ${props.result.addedTotalQuantity} 件`
  }
  return '没有可加入的商品，本次未加入任何商品'
})
</script>

<template>
  <div class="card-surface p-5 sm:p-6 border-accent-muted/30" role="region" aria-label="再次购买结果明细">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div>
        <p v-if="caption" class="text-xs text-muted tabular-nums">{{ caption }}</p>
        <h2 class="font-display text-base font-semibold mt-0.5" :class="result.addedTotalQuantity > 0 ? 'text-ink' : 'text-brand-text'">
          {{ summaryText }}
        </h2>
        <p v-if="result.skippedCount > 0" class="text-xs text-muted mt-1">
          另有 {{ result.skippedCount }} 项商品未全量加入（缺货 / 库存或单书 99 本上限封顶 / 已下架），具体原因如下：
        </p>
        <p v-if="result.addedTotalQuantity === 0" class="text-xs text-muted mt-1">
          当前购物车原有商品保持不变；可前往购物车调整数量或继续挑选其它图书。
        </p>
      </div>
      <button
        type="button"
        class="text-xs text-muted hover:text-ink transition rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
        aria-label="关闭再次购买结果"
        @click="$emit('close')"
      >关闭 ✕</button>
    </div>

    <ul v-if="result.added.length" class="mt-4 space-y-2 divide-y divide-line/60">
      <li
        v-for="(item, idx) in result.added"
        :key="`${item.bookId}-${idx}`"
        class="pt-2 first:pt-0 first:border-0 flex flex-wrap items-center justify-between gap-2 text-xs"
      >
        <span class="text-ink font-medium">《{{ item.bookName }}》</span>
        <span class="text-muted tabular-nums">
          请求 {{ item.requestedQuantity }} 本，加入 {{ item.addedQuantity }} 本
          <span v-if="item.reason && item.reason !== '已加入'" class="block sm:inline sm:ml-2 text-brand-text">{{ item.reason }}</span>
        </span>
      </li>
    </ul>

    <ul v-if="result.skipped.length" class="mt-3 space-y-2">
      <li
        v-for="(item, idx) in result.skipped"
        :key="`skip-${item.bookId}-${idx}`"
        class="rounded-md bg-mist px-3 py-2 text-xs flex flex-wrap items-center justify-between gap-2"
      >
        <span class="text-ink break-words">{{ item.reason }}</span>
        <span class="text-muted shrink-0 tabular-nums">请求 {{ item.requestedQuantity }} · 实加 0</span>
      </li>
    </ul>

    <div v-if="result.cart.warnings?.length" class="mt-4 rounded-md bg-accent-muted/10 px-4 py-3 text-xs text-accent-muted space-y-1">
      <p v-for="(w, idx) in result.cart.warnings" :key="idx">{{ w }}</p>
    </div>

    <div class="mt-5 flex flex-wrap items-center gap-3">
      <RouterLink to="/cart" class="btn-primary !px-4 !py-2 text-xs">
        {{ result.addedTotalQuantity > 0 ? '去购物车' : '查看购物车' }}
      </RouterLink>
      <span class="text-xs text-muted leading-relaxed">
        价格按当前售价计算；再次点击「再次购买」会按库存与上限规则继续累加。
      </span>
    </div>
  </div>
</template>
