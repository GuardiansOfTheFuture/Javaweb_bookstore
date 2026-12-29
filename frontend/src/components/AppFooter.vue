<script setup lang="ts">
import BrandLogo from '@/components/BrandLogo.vue'
</script>

<template>
  <footer class="mt-auto bg-primary text-on-primary border-t border-accent/30">
    <div class="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-12 flex flex-col sm:flex-row items-start sm:items-center justify-between gap-5 text-xs text-on-primary/80">
      <div class="flex flex-wrap items-center gap-4">
        <div class="flex items-center gap-3">
          <BrandLogo variant="onDark" :size="36" />
          <div class="flex flex-col gap-1.5">
            <span class="font-display text-base font-semibold tracking-[0.18em] text-on-primary leading-none">纸间书店</span>
            <span class="text-[10px] tracking-[0.32em] text-on-primary/75 leading-none">ZHIJIAN BOOKS</span>
          </div>
        </div>
        <span class="w-1 h-1 rounded-full bg-accent" />
        <span class="tracking-wider">Vue 3 + Spring Boot 3</span>
      </div>
      <p class="leading-relaxed">演示数据均为 demo 假数据；库存数据缺失恒为未知，价格与运费以订单页显示为准。</p>
    </div>
  </footer>
</template>
