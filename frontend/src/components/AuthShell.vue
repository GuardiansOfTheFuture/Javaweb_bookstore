<script setup lang="ts">
/**
 * 认证面外壳（登录/注册共用，2026-12-30 高级质感改造）：
 * 冷蓝青流动底 + 左品牌故事（真实功能点 + 真实书封小条填充）+ 右液态玻璃表单。
 * 流动渐变例外边界：首页轮播 + 认证面（登录/注册同属一面），不扩散交易/后台页。
 * 书封取店内真实书目接口，无数据整条隐藏，不编造填充。
 */
import { onMounted, ref } from 'vue'
import { api, coverUrl } from '@/api/client'
import type { Book } from '@/api/types'
import BrandLogo from '@/components/BrandLogo.vue'
import FlowGradient from '@/components/FlowGradient.vue'

withDefaults(defineProps<{
  heading: string
  subheading: string
  variant?: number
}>(), { variant: 1 })

const covers = ref<Book[]>([])

onMounted(async () => {
  try {
    const page = await api.books({ page: 0, size: 12 })
    covers.value = (page.items ?? []).filter((b) => coverUrl(b.image)).slice(0, 5)
  } catch {
    covers.value = [] // 接口不可用时整条隐藏，品牌区靠功能点撑住，不留假封面
  }
})

const features = [
  '先试读前 10%，看好再买',
  'AI 荐书只查店内书目与 FAQ，不瞎编',
  '缺货订阅到货提醒，补货站内通知',
]
</script>

<template>
  <div class="auth-flow mx-auto w-full max-w-5xl">
    <FlowGradient :variant="variant" />
    <div class="relative z-10 grid items-center gap-8 px-5 py-8 sm:px-10 sm:py-12 md:grid-cols-[1fr_1.05fr] md:gap-12">
      <!-- 左：品牌故事（移动端收紧为标题+一句，功能点与书封条桌面才展开，避免表单被推太远） -->
      <div class="text-white">
        <BrandLogo variant="glass" :size="56" />
        <h1 class="mt-5 text-[28px] font-semibold leading-tight tracking-tight">{{ heading }}</h1>
        <p class="mt-2.5 max-w-sm text-sm leading-relaxed text-white/80">{{ subheading }}</p>
        <ul class="mt-8 hidden space-y-3.5 text-sm text-white/85 md:block">
          <li v-for="f in features" :key="f" class="flex gap-2.5">
            <span aria-hidden="true" class="text-white/50">—</span>{{ f }}
          </li>
        </ul>
        <div v-if="covers.length" class="mt-10 hidden md:block" aria-hidden="true">
          <div class="flex items-end gap-2.5">
            <img
              v-for="(b, i) in covers"
              :key="b.id"
              :src="coverUrl(b.image)"
              alt=""
              loading="lazy"
              class="auth-cover"
              :style="{ height: `${88 + (i % 3) * 14}px` }"
            />
          </div>
          <p class="mt-3 text-xs text-white/60">店内在售书目，登录后可试读、下单与收藏</p>
        </div>
      </div>

      <!-- 右：玻璃表单（插槽） -->
      <div class="auth-glass p-6 sm:p-8">
        <slot />
      </div>
    </div>
  </div>
</template>

<style scoped>
.auth-flow {
  position: relative;
  overflow: hidden;
  border-radius: 28px;
  box-shadow: 0 30px 60px -30px rgba(8, 47, 73, 0.55);
}
.auth-glass {
  border-radius: 28px;
  background: linear-gradient(160deg, rgba(255, 255, 255, 0.82), rgba(224, 242, 254, 0.6) 58%, rgba(255, 255, 255, 0.68));
  border: 1px solid rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(24px) saturate(165%);
  -webkit-backdrop-filter: blur(24px) saturate(165%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.9), inset 1px 0 0 rgba(255, 255, 255, 0.45),
    inset 0 -22px 36px -28px rgba(56, 150, 248, 0.5), 0 28px 56px -24px rgba(2, 6, 23, 0.55);
}
.auth-cover {
  width: auto;
  aspect-ratio: 3 / 4;
  object-fit: cover;
  border-radius: 6px;
  box-shadow: 0 14px 28px -12px rgba(2, 6, 23, 0.65);
}
@supports not ((backdrop-filter: blur(1px)) or (-webkit-backdrop-filter: blur(1px))) {
  .auth-glass { background: rgba(248, 250, 252, 0.96); }
}
</style>
