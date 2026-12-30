<script setup lang="ts">
defineProps<{ title: string; description?: string }>()
</script>

<template>
  <!-- 空状态不套全宽白卡、不重复品牌 Logo：留白 + 一句人话 + 一个动作 -->
  <div class="px-2 py-10">
    <h3 class="text-base font-semibold text-ink">{{ title }}</h3>
    <p v-if="description" class="text-sm text-muted mt-2 max-w-md leading-relaxed">{{ description }}</p>
    <div class="mt-5 flex gap-3">
      <slot />
    </div>
  </div>
</template>
