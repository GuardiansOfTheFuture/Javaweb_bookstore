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
    <span class="flow-ribbon flow-ribbon-main"></span>
    <span class="flow-ribbon flow-ribbon-echo"></span>
    <span class="flow-sheen"></span>
    <span class="flow-vignette"></span>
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
    radial-gradient(130% 150% at 88% -14%, #155e6b 0%, transparent 58%),
    radial-gradient(110% 130% at -10% 110%, #0e3a4a 0%, transparent 55%),
    linear-gradient(138deg, #040912 0%, #0a1c30 38%, #07242e 72%, #03070f 100%);
}
/* 变体只在冷蓝青区间内挪色相/位置，绝不进紫、绝不进红 */
.flow-variant-1 { filter: hue-rotate(14deg); }
.flow-variant-2 { filter: hue-rotate(-8deg); } /* -16 时注册面/轮播第三帧偏绿，收回冷蓝青（2026-12-31 登录注册第二轮） */

.flow-blob {
  position: absolute;
  border-radius: 999px;
  filter: blur(84px) saturate(1.18);
  mix-blend-mode: screen;
  will-change: transform;
  pointer-events: none;
}
/* 青蓝主流动面：参考图里那道弯折的亮带 */
.flow-blob-a {
  width: 96%;
  height: 165%;
  left: -18%;
  top: -42%;
  background: radial-gradient(closest-side, rgba(45, 212, 191, 0.5), rgba(14, 124, 134, 0.3) 55%, transparent 72%);
  animation: flow-drift-a 27s ease-in-out infinite alternate;
}
.flow-blob-b {
  width: 88%;
  height: 155%;
  right: -16%;
  top: -30%;
  background: radial-gradient(closest-side, rgba(56, 150, 248, 0.48), rgba(30, 84, 160, 0.3) 55%, transparent 72%);
  animation: flow-drift-b 32s ease-in-out infinite alternate;
}
.flow-blob-c {
  width: 76%;
  height: 140%;
  left: 26%;
  bottom: -58%;
  background: radial-gradient(closest-side, rgba(165, 220, 235, 0.42), rgba(127, 163, 181, 0.24) 55%, transparent 72%);
  animation: flow-drift-c 24s ease-in-out infinite alternate;
}
.flow-blob-d {
  width: 70%;
  height: 130%;
  right: 14%;
  bottom: -52%;
  background: radial-gradient(closest-side, rgba(16, 42, 74, 0.95), rgba(11, 18, 32, 0.55) 60%, transparent 75%);
  animation: flow-drift-d 29s ease-in-out infinite alternate;
}

@keyframes flow-drift-a {
  from { transform: translate3d(0, 0, 0) rotate(-8deg) scale(1); }
  to   { transform: translate3d(27%, 19%, 0) rotate(15deg) scale(1.28, 1.08); }
}
@keyframes flow-drift-b {
  from { transform: translate3d(0, 0, 0) rotate(6deg) scale(1.08); }
  to   { transform: translate3d(-25%, 21%, 0) rotate(-17deg) scale(0.92, 1.14); }
}
@keyframes flow-drift-c {
  from { transform: translate3d(0, 0, 0) scale(1); }
  to   { transform: translate3d(-20%, -24%, 0) rotate(9deg) scale(1.32, 1.1); }
}
@keyframes flow-drift-d {
  from { transform: translate3d(0, 0, 0) rotate(0deg); }
  to   { transform: translate3d(21%, -18%, 0) rotate(-19deg) scale(1.18); }
}


/* 丝绸亮带：参考图那道连续弯折的高光脊，色团只是底，亮带才是「流动」本身 */
.flow-ribbon {
  position: absolute;
  left: -35%;
  width: 170%;
  border-radius: 50%;
  pointer-events: none;
  mix-blend-mode: screen;
  will-change: transform;
}
.flow-ribbon-main {
  top: -18%;
  height: 78%;
  background: linear-gradient(102deg, transparent 18%, rgba(13,148,136,0.22) 38%, rgba(94,234,212,0.42) 50%, rgba(224,242,254,0.5) 54%, rgba(56,150,248,0.32) 63%, transparent 82%);
  filter: blur(38px) saturate(1.1);
  transform: rotate(-13deg);
  animation: flow-ribbon-bend 26s ease-in-out infinite alternate;
}
.flow-ribbon-echo {
  bottom: -34%;
  height: 62%;
  background: linear-gradient(96deg, transparent 24%, rgba(14,116,144,0.2) 44%, rgba(125,211,252,0.34) 55%, rgba(45,212,191,0.2) 66%, transparent 84%);
  filter: blur(34px) saturate(1.15);
  transform: rotate(9deg);
  animation: flow-ribbon-bend-echo 31s ease-in-out infinite alternate;
}
@keyframes flow-ribbon-bend {
  from { transform: translate3d(-4%, -3%, 0) rotate(-16deg) scaleY(0.92); }
  to   { transform: translate3d(5%, 9%, 0) rotate(-6deg) scaleY(1.16); }
}
@keyframes flow-ribbon-bend-echo {
  from { transform: translate3d(4%, 4%, 0) rotate(12deg) scaleY(1.1); }
  to   { transform: translate3d(-5%, -7%, 0) rotate(3deg) scaleY(0.9); }
}
/* 深邃边缘：四周压暗、中心透亮，流动面有纵深而不是一块平涂 */
.flow-vignette {
  position: absolute;
  inset: 0;
  background: radial-gradient(115% 105% at 50% 42%, transparent 42%, rgba(2,6,16,0.52) 80%, rgba(1,4,10,0.8) 100%);
  pointer-events: none;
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
  opacity: 0.11;
  mix-blend-mode: overlay;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='120' height='120'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='1.35' numOctaves='2' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='120' height='120' filter='url(%23n)'/%3E%3C/svg%3E");
  pointer-events: none;
}

@media (prefers-reduced-motion: reduce) {
  .flow-blob,
  .flow-ribbon,
  .flow-sheen {
    animation: none !important;
  }
}
</style>
