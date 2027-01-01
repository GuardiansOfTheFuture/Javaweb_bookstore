<script setup lang="ts">
import { computed, ref } from 'vue'

const props = withDefaults(defineProps<{
  /** 0~5，允许小数（平均分按一位小数展示填充比例） */
  value: number
  interactive?: boolean
  size?: 'sm' | 'md' | 'lg'
  disabled?: boolean
}>(), { interactive: false, size: 'md', disabled: false })

const emit = defineEmits<{ (e: 'select', value: number): void }>()

const px = computed(() => (props.size === 'sm' ? 14 : props.size === 'lg' ? 30 : 18))
const percent = computed(() => Math.max(0, Math.min(100, (props.value / 5) * 100)))
const hovered = ref(0)
const activeValue = computed(() => hovered.value || props.value)

function choose(n: number) {
  if (props.disabled) return
  emit('select', n)
}

function setHover(n: number) {
  hovered.value = n
}
</script>

<template>
  <!-- 可点选的 5 星评分：inline SVG 星形，不用 emoji 当图标 -->
  <div v-if="interactive" class="inline-flex items-center gap-1" role="group" aria-label="选择 1 到 5 星评分">
    <button
      v-for="n in 5"
      :key="n"
      type="button"
      class="rounded p-0.5 transition-transform duration-150 hover:scale-110 active:scale-95 disabled:opacity-50 disabled:cursor-not-allowed focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
      :class="n <= activeValue ? 'text-accent' : 'text-muted/40'"
      :disabled="disabled"
      :aria-label="`${n} 星`"
      :aria-pressed="n === value"
      @click="choose(n)"
      @mouseenter="setHover(n)"
      @mouseleave="setHover(0)"
      @focus="setHover(n)"
      @blur="setHover(0)"
    >
      <svg :width="px" :height="px" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.6"
        stroke-linejoin="round" :fill="n <= activeValue ? 'currentColor' : 'none'" aria-hidden="true">
        <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
      </svg>
    </button>
  </div>

  <!-- 只读星级：底层描边星 + 上层按 averageRating 比例裁切的实心星，支持 4.3 这类小数 -->
  <div v-else class="relative inline-flex shrink-0" role="img" :style="{ height: `${px}px` }" :aria-label="`${Number.isInteger(value) ? value : value.toFixed(1)} 星`">
    <div class="inline-flex items-center gap-0.5 text-muted/35">
      <svg v-for="n in 5" :key="`o${n}`" :width="px" :height="px" viewBox="0 0 24 24" stroke="currentColor"
        stroke-width="1.6" stroke-linejoin="round" fill="none" aria-hidden="true">
        <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
      </svg>
    </div>
    <div class="absolute inset-0 inline-flex items-center gap-0.5 text-accent"
      :style="{ clipPath: `inset(0 ${100 - percent}% 0 0)` }" aria-hidden="true">
      <svg v-for="n in 5" :key="`f${n}`" :width="px" :height="px" viewBox="0 0 24 24" stroke="currentColor"
        stroke-width="1.6" stroke-linejoin="round" fill="currentColor">
        <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
      </svg>
    </div>
  </div>
</template>
