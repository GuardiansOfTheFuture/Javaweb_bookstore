<script setup lang="ts">
withDefaults(
  defineProps<{ page: number; totalPages: number; totalElements: number; unit?: string; disabled?: boolean }>(),
  { unit: '本', disabled: false },
)
const emit = defineEmits<{ change: [page: number] }>()
</script>

<template>
  <div v-if="totalPages > 1" class="flex flex-wrap items-center justify-between gap-4 pt-8">
    <span class="text-xs text-muted">第 {{ page }} / {{ totalPages }} 页 · 共 {{ totalElements }} {{ unit }}</span>
    <div class="flex items-center gap-2">
      <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="disabled || page <= 1" @click="emit('change', page - 1)">上一页</button>
      <button
        v-for="p in totalPages"
        :key="p"
        type="button"
        :disabled="disabled"
        @click="emit('change', p)"
        class="w-8 h-8 rounded-md text-xs transition"
        :class="p === page ? 'bg-primary text-on-primary border border-primary' : 'border border-line text-muted hover:border-accent-muted hover:text-accent-muted'"
      >{{ p }}</button>
      <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="disabled || page >= totalPages" @click="emit('change', page + 1)">下一页</button>
    </div>
  </div>
</template>
