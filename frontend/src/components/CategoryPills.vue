<script setup lang="ts">
import type { Category } from '@/api/types'

defineProps<{
  categories: Category[]
  activeId?: string | null
}>()
const emit = defineEmits<{ select: [id: string | null] }>()
</script>

<template>
  <div class="flex gap-2 overflow-x-auto pb-2 -mx-1 px-1 no-scrollbar" role="group" aria-label="分类筛选">
    <button type="button" class="pill shrink-0" :class="!activeId ? 'pill-active' : ''" :aria-pressed="!activeId" @click="emit('select', null)">
      全部书目
    </button>
    <button
      type="button"
      v-for="cat in categories"
      :key="cat.id"
      class="pill shrink-0"
      :class="activeId === cat.id ? 'pill-active' : ''"
      :aria-pressed="activeId === cat.id"
      @click="emit('select', cat.id)"
    >
      {{ cat.name }}
    </button>
  </div>
</template>

<style>
.no-scrollbar::-webkit-scrollbar { display: none; }
.no-scrollbar { -ms-overflow-style: none; scrollbar-width: none; }
</style>
