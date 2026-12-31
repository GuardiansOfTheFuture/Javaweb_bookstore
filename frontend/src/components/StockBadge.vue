<script setup lang="ts">
import { computed } from 'vue'
import { stockLabel, stockTone } from '@/api/client'

const props = defineProps<{ stock: number | null | undefined }>()
const tone = computed(() => stockTone(props.stock))
// 库存文字+小圆点（无红绿）：有货冷青蓝、缺货/未知冷灰
const dotClass = computed(() => (tone.value === 'in' ? 'bg-preview-teal' : 'bg-accent'))
</script>

<template>
  <span class="stock-badge" :class="tone"><span class="w-1.5 h-1.5 rounded-full shrink-0" :class="dotClass" aria-hidden="true"></span>{{ stockLabel(stock) }}</span>
</template>
