<script setup lang="ts">
import { computed } from 'vue'
import { stockLabel, stockTone } from '@/api/client'

const props = defineProps<{ stock: number | null | undefined }>()
const tone = computed(() => stockTone(props.stock))
</script>

<template>
  <span class="stock-badge" :class="tone">{{ stockLabel(stock) }}</span>
</template>
