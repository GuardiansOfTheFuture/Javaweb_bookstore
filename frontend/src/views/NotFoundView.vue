<template>
  <EmptyState title="这一页不在书架上" description="你访问的页面不存在，回到首页继续逛逛吧。">
    <RouterLink to="/" class="btn-primary">返回首页</RouterLink>
  </EmptyState>
</template>

<script setup lang="ts">
import EmptyState from '@/components/EmptyState.vue'
</script>
