<script setup lang="ts">
import { computed } from 'vue'

/** 图书卡片评分徽标：inline SVG 星形 + 真实平均分一位小数 + 真实评价条数。 */
const props = defineProps<{
  averageRating: number | null | undefined
  reviewCount: number | null | undefined
}>()

const count = computed(() => props.reviewCount ?? 0)
const hasRating = computed(() =>
  props.averageRating !== null && props.averageRating !== undefined && count.value > 0)
const averageText = computed(() => hasRating.value ? (props.averageRating as number).toFixed(1) : '')
const ariaLabel = computed(() => hasRating.value
  ? `平均 ${averageText.value} 星，共 ${count.value} 条评价`
  : '暂无评分')
</script>

<template>
  <!-- 无评价显示弱化「暂无评分」，占位高度一致，卡片不跳动；绝不编造 0 分 -->
  <span class="rating-badge" :class="{ 'rating-badge-empty': !hasRating }" :aria-label="ariaLabel">
    <svg v-if="hasRating" width="12" height="12" viewBox="0 0 24 24" stroke="currentColor"
      stroke-width="1.6" stroke-linejoin="round" fill="currentColor" aria-hidden="true">
      <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
    </svg>
    <template v-if="hasRating">
      <span class="font-semibold tabular-nums">{{ averageText }}</span>
      <span class="opacity-80">（{{ count }} 条评价）</span>
    </template>
    <template v-else>暂无评分</template>
  </span>
</template>
