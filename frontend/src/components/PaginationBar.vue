<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{ page: number; totalPages: number; totalElements: number; unit?: string; disabled?: boolean }>(),
  { unit: '本', disabled: false },
)
const emit = defineEmits<{ change: [page: number] }>()

/**
 * 页码窗口：总页数不多时全量渲染；多时只渲染首尾页 + 当前页 ±2，中间以省略号截断
 * （间隔恰好一页时直接补上该页，不用省略号占位）。所有现有调用方 props/emit 不变。
 */
const pageItems = computed<Array<number | 'ellipsis'>>(() => {
  const total = props.totalPages
  const current = Math.min(Math.max(1, props.page), Math.max(1, total))
  if (total <= 7) {
    return Array.from({ length: total }, (_, i) => i + 1)
  }
  const windowPages = new Set<number>([1, total])
  for (let p = current - 2; p <= current + 2; p++) {
    if (p >= 1 && p <= total) windowPages.add(p)
  }
  const sorted = [...windowPages].sort((a, b) => a - b)
  const items: Array<number | 'ellipsis'> = []
  sorted.forEach((p, i) => {
    if (i > 0) {
      const gap = p - sorted[i - 1]
      if (gap === 2) items.push(sorted[i - 1] + 1)
      else if (gap > 2) items.push('ellipsis')
    }
    items.push(p)
  })
  return items
})
</script>

<template>
  <div v-if="totalPages > 1" class="flex flex-wrap items-center justify-between gap-4 pt-8">
    <span class="text-xs text-muted tabular-nums" aria-live="polite">第 {{ page }} / {{ totalPages }} 页 · 共 {{ totalElements }} {{ unit }}</span>
    <nav class="flex items-center gap-2" aria-label="分页">
      <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="disabled || page <= 1" :aria-label="`上一页，第 ${page - 1} 页`" @click="emit('change', page - 1)">上一页</button>
      <template v-for="(item, index) in pageItems" :key="`${item}-${index}`">
        <span v-if="item === 'ellipsis'" aria-hidden="true" class="w-8 h-8 inline-flex items-center justify-center text-xs text-muted select-none">…</span>
        <button
          v-else
          type="button"
          :disabled="disabled || item === page"
          :aria-label="`第 ${item} 页`"
          :aria-current="item === page ? 'page' : undefined"
          @click="emit('change', item)"
          class="w-8 h-8 rounded-md text-xs tabular-nums transition focus-visible:ring-2 ring-accent-muted/50 outline-none"
          :class="item === page ? 'bg-brand text-on-brand font-semibold' : 'bg-mist/40 text-muted hover:bg-mist/70 hover:text-ink'"
        >{{ item }}</button>
      </template>
      <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="disabled || page >= totalPages" :aria-label="`下一页，第 ${page + 1} 页`" @click="emit('change', page + 1)">下一页</button>
    </nav>
  </div>
</template>
