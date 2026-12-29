<script setup lang="ts">
/**
 * 流动纹理渐变（浩哥 2026-12-30 参考图定版）：
 * 冷蓝青 + 墨黑 + 钢蓝的缓慢流动大面，玻璃卡浮于其上。
 * 冲突裁决：不用红、不用紫——流动只做一处大胆面（首页轮播 / 登录页），其余页面克制。
 * 技术：CSS 动画渐变网格（transform 驱动，GPU 合成）+ SVG turbulence 颗粒噪点，
 * 无 canvas、无第三方库；prefers-reduced-motion 时静止为静态渐变。
 */
withDefaults(defineProps<{ variant?: number }>(), { variant: 0 })
</script>

<template>
  <div class="flow-gradient" :class="`flow-variant-${variant % 3}`" aria-hidden="true">
    <span class="flow-blob flow-blob-a"></span>
    <span class="flow-blob flow-blob-b"></span>
    <span class="flow-blob flow-blob-c"></span>
    <span class="flow-blob flow-blob-d"></span>
    <span class="flow-sheen"></span>
    <span class="flow-grain"></span>
  </div>
</template>

<style scoped>
.flow-gradient {
  position: absolute;
  inset: 0;
  overflow: hidden;
  contain: paint;
  background:
    radial-gradient(120% 140% at 85% -10%, #164e63 0%, transparent 55%),
    radial-gradient(110% 130% at -10% 110%, #0e3a4a 0%, transparent 55%),
    linear-gradient(135deg, #0b1220 0%, #10233b 42%, #0c2b33 78%, #0a1626 100%);
}
/* 变体只在冷蓝青区间内挪色相/位置，绝不进紫、绝不进红 */
.flow-variant-1 { filter: hue-rotate(14deg); }
.flow-variant-2 { filter: hue-rotate(-16deg); }

.flow-blob {
  position: absolute;
  border-radius: 999px;
  filter: blur(42px) saturate(1.25);
  will-change: transform;
  pointer-events: none;
}
/* 青蓝主流动面：参考图里那道弯折的亮带 */
.flow-blob-a {
  width: 72%;
  height: 130%;
  left: -18%;
  top: -42%;
  background: radial-gradient(closest-side, rgba(45, 212, 191, 0.85), rgba(14, 124, 134, 0.45) 55%, transparent 72%);
  animation: flow-drift-a 19s ease-in-out infinite alternate;
}
.flow-blob-b {
  width: 64%;
  height: 120%;
  right: -16%;
  top: -30%;
  background: radial-gradient(closest-side, rgba(56, 150, 248, 0.8), rgba(30, 84, 160, 0.42) 55%, transparent 72%);
  animation: flow-drift-b 23s ease-in-out infinite alternate;
}
.flow-blob-c {
  width: 56%;
  height: 105%;
  left: 26%;
  bottom: -58%;
  background: radial-gradient(closest-side, rgba(165, 220, 235, 0.75), rgba(127, 163, 181, 0.38) 55%, transparent 72%);
  animation: flow-drift-c 17s ease-in-out infinite alternate;
}
.flow-blob-d {
  width: 48%;
  height: 95%;
  right: 14%;
  bottom: -52%;
  background: radial-gradient(closest-side, rgba(16, 42, 74, 0.95), rgba(11, 18, 32, 0.55) 60%, transparent 75%);
  animation: flow-drift-d 21s ease-in-out infinite alternate;
}

@keyframes flow-drift-a {
  from { transform: translate3d(0, 0, 0) rotate(-8deg) scale(1); }
  to   { transform: translate3d(16%, 12%, 0) rotate(7deg) scale(1.16); }
}
@keyframes flow-drift-b {
  from { transform: translate3d(0, 0, 0) rotate(6deg) scale(1.08); }
  to   { transform: translate3d(-15%, 14%, 0) rotate(-9deg) scale(0.96); }
}
@keyframes flow-drift-c {
  from { transform: translate3d(0, 0, 0) scale(1); }
  to   { transform: translate3d(-12%, -16%, 0) scale(1.2); }
}
@keyframes flow-drift-d {
  from { transform: translate3d(0, 0, 0) rotate(0deg); }
  to   { transform: translate3d(13%, -11%, 0) rotate(-12deg); }
}

/* 斜向柔光带缓慢扫过，模拟液态表面反光 */
.flow-sheen {
  position: absolute;
  inset: -40% -20%;
  background: linear-gradient(115deg, transparent 38%, rgba(219, 234, 254, 0.14) 50%, transparent 62%);
  animation: flow-sheen-move 14s ease-in-out infinite alternate;
  pointer-events: none;
}
@keyframes flow-sheen-move {
  from { transform: translate3d(-7%, 0, 0); }
  to   { transform: translate3d(7%, 0, 0); }
}

/* 颗粒噪点：SVG turbulence 静态纹理，压住渐变色带、给「纹理」感 */
.flow-grain {
  position: absolute;
  inset: 0;
  opacity: 0.16;
  mix-blend-mode: overlay;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='160' height='160'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.9' numOctaves='2' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='160' height='160' filter='url(%23n)'/%3E%3C/svg%3E");
  pointer-events: none;
}

@media (prefers-reduced-motion: reduce) {
  .flow-blob,
  .flow-sheen {
    animation: none !important;
  }
}
</style>
