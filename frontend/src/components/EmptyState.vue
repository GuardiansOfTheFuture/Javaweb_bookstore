<script setup lang="ts">
defineProps<{ title: string; description?: string }>()
</script>

<template>
  <div class="card-surface px-6 py-16 text-center animate-in">
    <div class="text-4xl mb-4">📚</div>
    <h3 class="font-display text-lg font-semibold">{{ title }}</h3>
    <p v-if="description" class="text-sm text-muted mt-2 max-w-md mx-auto leading-relaxed">{{ description }}</p>
    <div class="mt-6 flex justify-center gap-3">
      <slot />
    </div>
  </div>
</template>
