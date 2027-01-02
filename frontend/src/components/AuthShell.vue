<script setup lang="ts">
/**
 * 认证面 v2（2026-12-30 浩哥「还是不行」后重做）：
 * 调研结论（Dribbble 分屏 / Stripe 白卡于色带 / Linear 克制）：高级感来自
 * 「戏剧全在艺术面板、表单列保持安静」——左流动艺术面（深邃冷蓝青+真实书封编辑式排布），
 * 右近白实底表单列（窄栈、标题在表单内、hairline 输入、黑胶囊），不再蓝玻璃卡套流动底。
 * 流动例外仍只轮播+认证面；书封真实接口、无数据隐藏。
 */
import { onMounted, ref } from 'vue'
import { api, coverUrl } from '@/api/client'
import type { Book } from '@/api/types'
import BrandLogo from '@/components/BrandLogo.vue'
import FlowGradient from '@/components/FlowGradient.vue'

withDefaults(defineProps<{ heading: string; subheading: string; variant?: number }>(), { variant: 1 })
const covers = ref<Book[]>([])
const coversLoading = ref(true)
onMounted(async () => {
  try {
    const page = await api.books({ page: 0, size: 12 })
    covers.value = (page.items ?? []).filter((b) => coverUrl(b.image)).slice(0, 4)
  } catch { covers.value = [] } finally { coversLoading.value = false }
})
</script>

<template>
  <div class="auth-split mx-auto grid w-full max-w-[1180px] overflow-hidden md:grid-cols-[1.12fr_1fr]">
    <!-- 左：艺术面板，流动+书封，戏剧在此 -->
    <section class="auth-art relative hidden min-h-[500px] md:block" aria-hidden="true">
      <FlowGradient :variant="variant" />
      <div class="auth-art-shade" />
      <div class="relative z-10 flex h-full flex-col p-10 text-white lg:p-11">
        <div class="flex items-center gap-3">
          <BrandLogo variant="glass" :size="44" />
          <span class="text-[15px] font-semibold tracking-wide">纸间书店</span>
        </div>
        <!-- 说明与书封同一流内排布（mt-auto 贴底），封面再高也不压说明文字 -->
        <div class="mt-auto pt-10">
          <p class="auth-statement">先翻开，<br />再决定带不带走。</p>
          <p class="mt-4 max-w-xs text-sm leading-relaxed text-white/75">每本书可试读前 10%。AI 荐书只查店内书目与 FAQ，查不到的，不瞎编。</p>
          <!-- 书封条预留 148px：接口回来前骨架占位，说明文字不跳版；无封面/封面坏图整条收起且不留误导说明（@error 逐张剔除，不露破图） -->
          <div v-if="coversLoading || covers.length" class="mt-7 flex h-[148px] items-end">
            <template v-if="coversLoading">
              <div v-for="i in 4" :key="i" class="auth-cover animate-pulse bg-white/10"
                :style="{ height: `${124 + ((i - 1) % 2) * 24}px`, transform: `rotate(${(i - 2.5) * 2.2}deg)`, marginLeft: i > 1 ? '-14px' : '0' }" />
            </template>
            <template v-else>
              <img v-for="(b, i) in covers" :key="b.id" :src="coverUrl(b.image)" alt="" loading="lazy" decoding="async" draggable="false"
              @error="covers = covers.filter((c) => c.id !== b.id)"
              class="auth-cover" :style="{ height: `${124 + (i % 2) * 24}px`, transform: `rotate(${(i - 1.5) * 2.2}deg)`, marginLeft: i ? '-14px' : '0', zIndex: i }" />
            </template>
          </div>
          <p v-if="covers.length" class="mt-5 text-xs text-white/75">店内在售书目 · 登录后可试读、下单与收藏</p>
        </div>
      </div>
    </section>

    <!-- 右：安静表单列 -->
    <section class="auth-glass auth-panel" aria-labelledby="auth-heading" aria-describedby="auth-subheading">
      <div class="mx-auto w-full max-w-[440px]" :class="{ '!max-w-[560px]': variant === 2 }">
        <!-- 移动单列无艺术面，品牌即回首页入口；桌面艺术面 aria-hidden 不设链 -->
        <RouterLink to="/" aria-label="纸间书店，回到首页"
          class="mb-6 flex w-fit items-center gap-3 rounded-xl outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50 md:hidden">
          <BrandLogo :size="40" /><span class="font-semibold">纸间书店</span>
        </RouterLink>
        <h1 id="auth-heading" class="text-[26px] font-semibold leading-tight tracking-tight text-ink">{{ heading }}</h1>
        <p id="auth-subheading" class="mt-2 text-sm leading-relaxed text-muted">{{ subheading }}</p>
        <div class="mt-7"><slot /></div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.auth-split { border-radius: 32px; box-shadow: 0 40px 80px -40px rgba(8,47,73,.5), 0 0 0 1px rgba(21,22,24,.06); background:#fff; }
.auth-art { overflow:hidden; }
.auth-art-shade { position:absolute; inset:0; background:linear-gradient(200deg, rgba(2,12,24,.08), rgba(2,12,24,.42) 78%); }
.auth-statement { font-family: Georgia, "Songti SC", "STSong", serif; font-size: clamp(34px, 3.4vw, 46px); line-height:1.18; font-weight:600; letter-spacing:.01em; text-shadow:0 2px 24px rgba(2,12,24,.35); }
.auth-cover { width:auto; aspect-ratio:3/4; object-fit:cover; border-radius:5px; box-shadow:0 24px 40px -16px rgba(2,6,23,.75), 0 0 0 1px rgba(255,255,255,.18); }
.auth-panel { display:flex; align-items:center; padding: 28px 20px; background: linear-gradient(180deg,#ffffff, #f7f9fa); }
/* 表单列与艺术面交界 hairline（md 分屏时），深浅同走 --line 令牌 */
@media (min-width:768px){ .auth-panel{ border-left: 1px solid rgb(var(--line) / .5); } }
/* 移动单列圆角收至 24，与卡片口径一致不显臃肿 */
@media (max-width:639px){ .auth-split{ border-radius: 24px; } }
/* 深色默认：表单列与蓝黑沉浸衔接，深蓝黑玻璃面替代白卡，流动艺术面不变 */
:global(.dark .auth-split) { background:#101722; box-shadow: 0 40px 80px -40px rgba(0,0,0,.8), 0 0 0 1px rgba(143,180,204,.22); }
:global(.dark .auth-panel) { background: linear-gradient(180deg, rgba(20,30,44,.92), rgba(16,23,34,.96)); }
@media (min-width:640px){ .auth-panel{ padding:40px 48px; } }
</style>
