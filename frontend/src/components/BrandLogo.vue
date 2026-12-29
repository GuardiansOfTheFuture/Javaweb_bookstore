<script setup lang="ts">
import { computed, useId } from 'vue'

type BrandLogoVariant = 'glass' | 'plain' | 'onDark' | 'auto'

const props = withDefaults(defineProps<{
  /** 图标尺寸（px），默认 32 */
  size?: number
  /** glass=玻璃底托（默认随 .dark 切深色玻璃与深底描边）/ plain=无底托（随主题）/ onDark=固定深底配色无底托 */
  variant?: BrandLogoVariant
  /** 是否显示中文衬线字标「纸间书店」 */
  showText?: boolean
  /** 追加到字标上的自定义类名 */
  textClass?: string
}>(), {
  size: 32,
  variant: 'glass',
  showText: false,
  textClass: '',
})

// 多实例并存时保证 linearGradient id 唯一，避免 url(#...) 串用首个实例的渐变。
const gradId = `zhijian-glass-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`
const isGlass = computed(() => props.variant === 'glass')
const boxStyle = computed(() => ({ width: `${props.size}px`, height: `${props.size}px` }))
</script>

<template>
  <span
    class="brand-logo inline-flex items-center shrink-0 gap-2.5"
    :class="`brand-logo--${variant}`"
    :role="showText ? 'img' : undefined"
    :aria-label="showText ? '纸间书店' : undefined"
    :aria-hidden="showText ? undefined : 'true'"
  >
    <span class="brand-logo__mark relative inline-flex items-center justify-center shrink-0" :style="boxStyle">
      <svg
        class="w-full h-full block"
        viewBox="0 0 64 64"
        fill="none"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <defs v-if="isGlass">
          <linearGradient :id="gradId" x1="5" y1="5" x2="59" y2="59" gradientUnits="userSpaceOnUse">
            <stop class="brand-logo__glass-stop-from" offset="0" />
            <stop class="brand-logo__glass-stop-to" offset="1" />
          </linearGradient>
        </defs>
        <rect
          v-if="isGlass"
          class="brand-logo__glass-rect"
          x="5"
          y="5"
          width="54"
          height="54"
          rx="15"
          :fill="`url(#${gradId})`"
          stroke-width="1"
        />
        <!-- 中央 x=30..34 四单位空档不画中脊，负空间即「间」 -->
        <path
          class="brand-logo__outer"
          d="M30 17 C24.5 12.8 17.5 11.8 11 14.5 V45.5 C17.5 42.8 24.5 43.8 30 48"
          stroke-width="4.6"
        />
        <path
          class="brand-logo__outer"
          d="M34 17 C39.5 12.8 46.5 11.8 53 14.5 V45.5 C46.5 42.8 39.5 43.8 34 48"
          stroke-width="4.6"
        />
        <path
          class="brand-logo__inner"
          d="M17 23.5 C21 22.2 25.5 22.8 28.5 25"
          stroke-width="3"
        />
        <path
          class="brand-logo__inner"
          d="M47 23.5 C43 22.2 38.5 22.8 35.5 25"
          stroke-width="3"
        />
      </svg>
    </span>
    <span
      v-if="showText"
      class="font-display font-semibold tracking-[0.18em] leading-none whitespace-nowrap text-ink text-[17px]"
      :class="textClass"
      aria-hidden="true"
    >纸间书店</span>
  </span>
</template>

<style scoped>
.brand-logo__outer {
  stroke: var(--logo-stroke, #232A31);
}
.brand-logo__inner {
  stroke: var(--logo-inner, #7FA3B5);
}
.brand-logo__glass-stop-from {
  stop-color: var(--logo-glass-from, #F4F8FA);
  stop-opacity: var(--logo-glass-from-opacity, 0.88);
}
.brand-logo__glass-stop-to {
  stop-color: var(--logo-glass-to, #CBD8E0);
  stop-opacity: var(--logo-glass-to-opacity, 0.38);
}

/* 固定深底配色（如墨黑页脚）：无论全站是否 .dark 均使用深底双页色 */
.brand-logo--onDark {
  --logo-stroke: #EEF3F6;
  --logo-inner: #A9BCC7;
}

/* SVG rect 上启用 CSS backdrop blur（约 14px）；伪元素叠左上斜高光 */
.brand-logo__glass-rect {
  stroke: var(--logo-glass-border, rgba(255, 255, 255, 0.65));
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.brand-logo--glass .brand-logo__mark::after {
  content: '';
  position: absolute;
  inset: 7.8125%; /* 5 / 64，与玻璃 rect 外沿对齐 */
  border-radius: 27.78%; /* 15 / 54 */
  background: linear-gradient(135deg, var(--logo-glass-highlight, rgba(255, 255, 255, 0.55)) 0%, rgba(255, 255, 255, 0) 52%);
  pointer-events: none;
}
</style>
