<script setup lang="ts">
import { ref, watch } from 'vue'
import type { CatalogFilters } from '@/api/types'
import { SORT_OPTIONS } from '@/api/catalog'
import { useToastStore } from '@/stores/toast'

const props = defineProps<{ filters: CatalogFilters }>()
const emit = defineEmits<{ change: [patch: Partial<CatalogFilters>] }>()
const toast = useToastStore()

const minDraft = ref(props.filters.minPrice === undefined ? '' : String(props.filters.minPrice))
const maxDraft = ref(props.filters.maxPrice === undefined ? '' : String(props.filters.maxPrice))

// URL 被分享链接/清除筛选改变时，输入框跟着回填，避免出现「显示没筛但 URL 有值」的错觉。
watch(() => [props.filters.minPrice, props.filters.maxPrice], () => {
  minDraft.value = props.filters.minPrice === undefined ? '' : String(props.filters.minPrice)
  maxDraft.value = props.filters.maxPrice === undefined ? '' : String(props.filters.maxPrice)
})

type Draft = number | 'invalid' | undefined

function parse(v: unknown): Draft {
  const s = String(v ?? '').trim()
  if (!s) return undefined
  const n = Number(s)
  if (!Number.isFinite(n) || n < 0) return 'invalid'
  return n
}

function applyPrice() {
  const lo = parse(minDraft.value)
  const hi = parse(maxDraft.value)
  if (lo === 'invalid' || hi === 'invalid') {
    toast.show('价格请填写不小于 0 的有效数字', 'error')
    return
  }
  if (lo !== undefined && hi !== undefined && lo > hi) {
    toast.show('最低价不能高于最高价，请重新输入', 'error')
    return
  }
  emit('change', { minPrice: lo, maxPrice: hi })
}

function clearPrice() {
  minDraft.value = ''
  maxDraft.value = ''
  emit('change', { minPrice: undefined, maxPrice: undefined })
}

const hasPrice = () => props.filters.minPrice !== undefined || props.filters.maxPrice !== undefined
    || minDraft.value !== '' || maxDraft.value !== ''
</script>

<template>
  <div class="mt-3 flex flex-col gap-2.5 xl:flex-row xl:items-center xl:justify-between">
    <!-- 排序胶囊 + 仅看有货开关：与分类胶囊同一套 pill 风格，移动端横向滚动不溢出 -->
    <div class="flex gap-1.5 overflow-x-auto pb-1 -mx-1 px-1 no-scrollbar" role="group" aria-label="排序与库存筛选">
      <button
        type="button"
        v-for="o in SORT_OPTIONS"
        :key="o.value"
        class="pill shrink-0 text-xs !px-3.5 !py-1.5"
        :class="filters.sort === o.value ? 'pill-active' : ''"
        :aria-pressed="filters.sort === o.value"
        @click="emit('change', { sort: o.value })"
      >{{ o.label }}</button>
      <span class="shrink-0 w-px bg-line/60 mx-1" aria-hidden="true"></span>
      <button
        type="button"
        class="pill shrink-0 text-xs !px-3.5 !py-1.5"
        :class="filters.inStockOnly ? 'pill-active' : ''"
        :aria-pressed="filters.inStockOnly"
        @click="emit('change', { inStockOnly: !filters.inStockOnly })"
      >仅看有货</button>
    </div>

    <!-- 价格区间：两个数字输入 + 应用 / 清除，移动端自动换行 -->
    <div class="flex flex-wrap items-center gap-2 text-xs text-muted" role="group" aria-labelledby="price-range-label">
      <span id="price-range-label" class="mr-1 shrink-0">价格区间</span>
      <label for="price-min-input" class="sr-only">最低价</label>
      <input id="price-min-input" name="minPrice" v-model="minDraft" type="number" min="0" step="0.01" inputmode="decimal" placeholder="最低价"
        enterkeyhint="done" @keydown.enter="applyPrice" class="input-field !w-24 !rounded-lg !px-3 !py-1.5 text-xs tabular-nums" />
      <span aria-hidden="true">—</span>
      <label for="price-max-input" class="sr-only">最高价</label>
      <input id="price-max-input" name="maxPrice" v-model="maxDraft" type="number" min="0" step="0.01" inputmode="decimal" placeholder="最高价"
        enterkeyhint="done" @keydown.enter="applyPrice" class="input-field !w-24 !rounded-lg !px-3 !py-1.5 text-xs tabular-nums" />
      <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" aria-label="应用价格区间筛选" @click="applyPrice">应用</button>
      <button v-if="hasPrice()" type="button" class="pill text-xs !px-3 !py-1.5" aria-label="清除价格区间筛选" @click="clearPrice">清除</button>
      <span v-if="filters.minPrice !== undefined || filters.maxPrice !== undefined" class="text-xs tabular-nums" aria-live="polite">
        已筛选 ¥{{ filters.minPrice ?? 0 }} — {{ filters.maxPrice === undefined ? '不限' : '¥' + filters.maxPrice }}
      </span>
    </div>
  </div>
</template>

<style>
.no-scrollbar::-webkit-scrollbar { display: none; }
.no-scrollbar { -ms-overflow-style: none; scrollbar-width: none; }
</style>
