<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { coverUrl } from '@/api/client'

const props = withDefaults(defineProps<{
  image?: string | null
  title: string
  author?: string | null
  seed?: string
}>(), { author: '', seed: '' })

const failed = ref(false)
watch(() => props.image, () => { failed.value = false })

const src = computed(() => (!failed.value ? coverUrl(props.image) : ''))

// 无封面占位色板：蓝黑沉浸色阶（深蓝黑/钢蓝灰），让真实书封图片成为唯一彩色
const palettes = [
  ['#101722', '#223044'],
  ['#0B1220', '#101722'],
  ['#1B2A3D', '#0B1220'],
  ['#101722', '#16202E'],
  ['#223044', '#101722'],
  ['#16202E', '#1B2A3D'],
]

const palette = computed(() => {
  const key = props.seed || props.title
  let h = 0
  for (let i = 0; i < key.length; i++) h = (h * 31 + key.charCodeAt(i)) >>> 0
  return palettes[h % palettes.length]
})

const isDemo = computed(() => (props.seed || props.image || '').startsWith('demo-'))
</script>

<template>
  <div class="relative aspect-[3/4] w-full overflow-hidden rounded-md bg-surface ring-1 ring-line/60">
    <img
      v-if="src"
      :src="src"
      :alt="`${title} 封面`"
      loading="lazy"
      decoding="async"
      class="w-full h-full object-cover"
      @error="failed = true"
    />
    <div
      v-else
      class="w-full h-full relative flex flex-col justify-between p-5 text-on-primary"
      :style="{ background: `linear-gradient(145deg, ${palette[0]}, ${palette[1]})` }"
    >
      <div class="absolute inset-y-0 left-0 w-3 bg-black/15"></div>
      <div class="relative flex items-center justify-between text-xs tracking-[0.2em] uppercase opacity-80">
        <span>纸间书系</span>
        <span v-if="isDemo">DEMO</span>
      </div>
      <div class="relative">
        <p class="font-display text-lg sm:text-xl leading-snug font-semibold line-clamp-2">{{ title }}</p>
        <p class="text-xs opacity-80 mt-2 truncate">{{ author }}</p>
      </div>
    </div>
  </div>
</template>
