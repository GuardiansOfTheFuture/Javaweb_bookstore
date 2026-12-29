<script setup lang="ts">
import BrandLogo from '@/components/BrandLogo.vue'
</script>

<template>
  <footer class="mt-auto bg-primary text-on-primary">
    <div class="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-10 grid gap-8 sm:grid-cols-[1fr_auto] items-start">
      <div>
        <div class="flex items-center gap-3">
          <BrandLogo variant="onDark" :size="34" />
          <span class="font-display text-base font-semibold text-on-primary">纸间书店</span>
        </div>
        <p class="mt-3 text-xs leading-relaxed text-on-primary/70 max-w-md">
          先试读前 10% 再决定买不买；AI 荐书只查店内书目、FAQ 与公开试读，查不到的不瞎编。
        </p>
      </div>
      <nav class="flex gap-10 text-sm" aria-label="页脚导航">
        <div class="flex flex-col gap-2.5">
          <span class="text-xs text-on-primary/60">逛书店</span>
          <RouterLink to="/" class="text-on-primary/85 hover:text-on-primary">全部书目</RouterLink>
          <RouterLink to="/cart" class="text-on-primary/85 hover:text-on-primary">购物车</RouterLink>
          <RouterLink to="/orders" class="text-on-primary/85 hover:text-on-primary">我的订单</RouterLink>
        </div>
        <div class="flex flex-col gap-2.5">
          <span class="text-xs text-on-primary/60">我的</span>
          <RouterLink to="/favorites" class="text-on-primary/85 hover:text-on-primary">我的收藏</RouterLink>
          <RouterLink to="/notifications" class="text-on-primary/85 hover:text-on-primary">消息通知</RouterLink>
          <RouterLink to="/account" class="text-on-primary/85 hover:text-on-primary">个人中心</RouterLink>
        </div>
      </nav>
    </div>
    <div class="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pb-8 text-xs text-on-primary/55">
      演示数据均为 demo 假数据；库存缺失如实标为未知，价格与运费以订单页显示为准。
    </div>
  </footer>
</template>
