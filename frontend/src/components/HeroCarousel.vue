<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { formatPrice } from '@/api/client'
import type { Book, Category } from '@/api/types'
import BookCover from './BookCover.vue'

type HeroSlide =
  | { key: string; kind: 'book'; book: Book }
  | { key: string; kind: 'category'; category: Category; books: Book[] }

const props = defineProps<{ slides: HeroSlide[] }>()
const emit = defineEmits<{ selectCategory: [id: string] }>()
const router = useRouter()

const activeIndex = ref(0)
const isHovered = ref(false)
const isFocused = ref(false)
const isTouching = ref(false)
const reducedMotion = ref(false)

const isPaused = computed(() =>
  isHovered.value || isFocused.value || isTouching.value || reducedMotion.value)

// 墨石冷灰：轮播深色段统一 #151618 墨黑 + 冷白字 + 冷银细线眉题
const palettes = ['#151618', '#151618']
function paletteAt(index: number) {
  return palettes[index % palettes.length]
}

function hasRating(book: Book) {
  return book.averageRating !== null && book.averageRating !== undefined
}

function slideTitle(slide: HeroSlide) {
  return slide.kind === 'book' ? slide.book.name : `${slide.category.name}分类`
}

const liveText = computed(() => {
  const current = props.slides[activeIndex.value]
  return current ? `当前第 ${activeIndex.value + 1} 张，共 ${props.slides.length} 张：${slideTitle(current)}` : ''
})

let timer: ReturnType<typeof setTimeout> | null = null
let mediaQuery: MediaQueryList | null = null

function clearTimer() {
  if (timer !== null) {
    clearTimeout(timer)
    timer = null
  }
}

function schedule() {
  clearTimer()
  if (props.slides.length <= 1 || reducedMotion.value) return
  timer = setTimeout(() => {
    if (!isPaused.value && !document.hidden) {
      activeIndex.value = (activeIndex.value + 1) % props.slides.length
    }
    schedule()
  }, 5000)
}

function goTo(index: number) {
  if (!props.slides.length) return
  const count = props.slides.length
  activeIndex.value = ((index % count) + count) % count
  schedule()
}

function prev() {
  goTo(activeIndex.value - 1)
}

function next() {
  goTo(activeIndex.value + 1)
}

function onFocusOut(event: FocusEvent) {
  const current = event.currentTarget as HTMLElement
  const nextTarget = event.relatedTarget as Node | null
  if (!nextTarget || !current.contains(nextTarget)) isFocused.value = false
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'ArrowLeft') {
    event.preventDefault()
    prev()
  } else if (event.key === 'ArrowRight') {
    event.preventDefault()
    next()
  }
}

let touchStartX = 0
let touchStartY = 0
let touchDeltaX = 0

function onTouchStart(event: TouchEvent) {
  const touch = event.touches[0]
  if (!touch) return
  touchStartX = touch.clientX
  touchStartY = touch.clientY
  touchDeltaX = 0
  isTouching.value = true
}

function onTouchMove(event: TouchEvent) {
  const touch = event.touches[0]
  if (touch) touchDeltaX = touch.clientX - touchStartX
}

function onTouchEnd(event: TouchEvent) {
  const touch = event.changedTouches[0]
  const deltaX = touch ? touch.clientX - touchStartX : touchDeltaX
  const deltaY = touch ? touch.clientY - touchStartY : 0
  isTouching.value = false
  touchDeltaX = 0
  if (Math.abs(deltaX) >= 45 && Math.abs(deltaX) > Math.abs(deltaY)) {
    if (deltaX < 0) next()
    else prev()
  } else {
    schedule()
  }
}

function onSlideClick(slide: HeroSlide, event: MouseEvent) {
  if ((event.target as HTMLElement | null)?.closest('a, button')) return
  if (slide.kind === 'book') router.push(`/books/${slide.book.id}`)
  else emit('selectCategory', slide.category.id)
}

function onMotionChange(event: MediaQueryListEvent) {
  reducedMotion.value = event.matches
  schedule()
}

watch(() => props.slides.length, (length) => {
  if (activeIndex.value >= length) activeIndex.value = 0
  schedule()
})
watch(isPaused, (paused) => {
  if (!paused) schedule()
})

onMounted(() => {
  if (typeof window.matchMedia === 'function') {
    mediaQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
    reducedMotion.value = mediaQuery.matches
    mediaQuery.addEventListener('change', onMotionChange)
  }
  schedule()
})

onBeforeUnmount(() => {
  clearTimer()
  mediaQuery?.removeEventListener('change', onMotionChange)
})
</script>

<template>
  <div v-if="slides.length" class="relative">
    <section
      class="relative rounded-lg overflow-hidden border border-primary-deep/20 outline-none focus-visible:ring-2 focus-visible:ring-accent/50"
      role="region"
      aria-roledescription="carousel"
      aria-label="精选图书与分类轮播"
      tabindex="0"
      @mouseenter="isHovered = true"
      @mouseleave="isHovered = false"
      @focusin="isFocused = true"
      @focusout="onFocusOut"
      @keydown="onKeydown"
      @touchstart.passive="onTouchStart"
      @touchmove.passive="onTouchMove"
      @touchend="onTouchEnd"
      @touchcancel="onTouchEnd"
    >
      <p class="sr-only" aria-live="polite" aria-atomic="true">{{ liveText }}</p>

      <div class="overflow-hidden h-[560px] sm:h-[430px]">
        <div
          class="flex h-full transition-transform duration-700 ease-out will-change-transform"
          :style="{
            transform: `translate3d(-${activeIndex * 100}%, 0, 0)`,
            transitionDuration: reducedMotion ? '0ms' : undefined,
          }"
        >
          <article
            v-for="(slide, index) in slides"
            :key="slide.key"
            class="basis-full shrink-0 w-full h-full relative overflow-hidden cursor-pointer select-none"
            :style="{ backgroundColor: paletteAt(index) }"
            role="group"
            aria-roledescription="slide"
            :aria-label="`${index + 1} / ${slides.length}：${slideTitle(slide)}`"
            :aria-hidden="index !== activeIndex"
            @click="onSlideClick(slide, $event)"
          >
            <!-- 背景装饰圆与细线：冷白极浅弧线 + 冷银细线 -->
            <div class="pointer-events-none absolute -right-20 -top-24 w-80 h-80 rounded-full border border-on-primary/10"></div>
            <div class="pointer-events-none absolute -right-8 -top-12 w-56 h-56 rounded-full bg-on-primary/[0.03]"></div>
            <div class="pointer-events-none absolute left-0 top-0 h-px w-28 bg-accent-silver"></div>

            <!-- 图书主视觉 slide -->
            <div
              v-if="slide.kind === 'book'"
              class="relative h-full grid grid-cols-1 sm:grid-cols-2 items-center gap-3 sm:gap-8 px-6 sm:px-12 pt-7 pb-16"
            >
              <div class="min-w-0 text-on-primary">
                <span class="inline-flex items-center gap-2 text-[11px] uppercase tracking-[0.24em] text-accent-silver">
                  <span class="inline-block w-5 h-px bg-accent-silver"></span>
                  {{ slide.book.categoryName || '馆藏精选' }}
                </span>
                <h2 class="mt-3 font-display text-2xl sm:text-4xl lg:text-[2.55rem] font-semibold leading-tight line-clamp-2 break-words">
                  {{ slide.book.name }}
                </h2>
                <p class="mt-2.5 text-sm text-on-primary/80 truncate">{{ slide.book.author }}</p>
                <!-- 固定高度评分行：averageRating 为 null 时完全不显示评分，绝不编造 -->
                <div class="h-6 mt-2 flex items-center">
                  <span
                    v-if="hasRating(slide.book)"
                    class="inline-flex items-center gap-1.5 text-xs text-accent-silver"
                  >
                    <svg width="13" height="13" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                      <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
                    </svg>
                    <span class="font-semibold tabular-nums">{{ slide.book.averageRating?.toFixed(1) }}</span>
                    <span v-if="slide.book.reviewCount > 0" class="text-on-primary/75">（{{ slide.book.reviewCount }} 条评价）</span>
                  </span>
                </div>
                <p class="mt-2 font-display text-2xl font-semibold text-on-primary">
                  <span class="text-sm font-normal opacity-80 mr-0.5">¥</span>{{ formatPrice(slide.book.price) }}
                </p>
                <div class="mt-4 flex flex-wrap items-center gap-3">
                  <RouterLink
                    :to="`/books/${slide.book.id}`"
                    class="inline-flex items-center gap-2 rounded-md bg-on-primary px-5 py-2.5 text-xs sm:text-sm font-medium tracking-wide text-primary transition hover:bg-white"
                    :tabindex="index === activeIndex ? 0 : -1"
                  >
                    查看这本书
                    <span aria-hidden="true">→</span>
                  </RouterLink>
                  <button
                    v-if="slide.book.categoryId"
                    type="button"
                    class="rounded-md border border-accent/40 px-4 py-2 text-xs text-on-primary transition hover:border-accent hover:bg-on-primary/5"
                    :tabindex="index === activeIndex ? 0 : -1"
                    @click.stop="emit('selectCategory', slide.book.categoryId!)"
                  >
                    逛逛{{ slide.book.categoryName || '该分类' }}
                  </button>
                </div>
              </div>

              <div class="relative flex items-center justify-center sm:justify-end h-full min-h-0">
                <div class="relative w-32 sm:w-44 lg:w-48 max-w-full">
                  <div class="absolute -inset-3 rounded-md border border-accent/30 rotate-3 pointer-events-none"></div>
                  <RouterLink
                    :to="`/books/${slide.book.id}`"
                    class="block -rotate-3 drop-shadow-2xl transition-transform duration-500 hover:rotate-0"
                    :tabindex="index === activeIndex ? 0 : -1"
                    :aria-label="`查看《${slide.book.name}》详情`"
                  >
                    <BookCover
                      :image="slide.book.image"
                      :title="slide.book.name"
                      :author="slide.book.author"
                      :seed="slide.book.id"
                    />
                  </RouterLink>
                </div>
              </div>
            </div>

            <!-- 专题分类 slide -->
            <div
              v-else
              class="relative h-full grid grid-cols-1 sm:grid-cols-2 items-center gap-3 sm:gap-8 px-6 sm:px-12 pt-7 pb-16"
            >
              <div class="min-w-0 text-on-primary">
                <span class="inline-flex items-center gap-2 text-[11px] uppercase tracking-[0.24em] text-accent-silver">
                  <span class="inline-block w-5 h-px bg-accent-silver"></span>
                  分类专题 · 慢慢挑一本
                </span>
                <h2 class="mt-3 font-display text-3xl sm:text-4xl lg:text-5xl font-semibold leading-tight line-clamp-2 break-words">
                  {{ slide.category.name }}
                </h2>
                <p class="mt-3 text-xs sm:text-sm text-on-primary/80 leading-relaxed line-clamp-2">
                  {{ slide.category.description || '从这一分类慢慢逛起，挑一本合心意的书。' }}
                </p>
                <div class="mt-6 flex flex-wrap items-center gap-3">
                  <button
                    type="button"
                    class="inline-flex items-center gap-2 rounded-md bg-on-primary px-5 py-2.5 text-xs sm:text-sm font-medium tracking-wide text-primary transition hover:bg-white"
                    :tabindex="index === activeIndex ? 0 : -1"
                    @click.stop="emit('selectCategory', slide.category.id)"
                  >
                    进入该分类
                    <span aria-hidden="true">→</span>
                  </button>
                  <span class="text-xs text-on-primary/70">点击封面也可直达单本书</span>
                </div>
              </div>

              <div class="relative flex items-center justify-center min-h-0">
                <div class="flex items-center justify-center py-2">
                  <RouterLink
                    v-for="(topicBook, i) in slide.books.slice(0, 3)"
                    :key="topicBook.id"
                    :to="`/books/${topicBook.id}`"
                    class="w-24 sm:w-28 lg:w-32 shrink-0 drop-shadow-2xl transition-transform duration-300 hover:-translate-y-2"
                    :tabindex="index === activeIndex ? 0 : -1"
                    :class="[
                      i === 0 ? '-rotate-6 z-10' : '',
                      i === 1 ? 'rotate-2 -ml-5 sm:-ml-6 z-20 scale-105' : '',
                      i === 2 ? 'rotate-6 -ml-5 sm:-ml-6 z-10' : '',
                    ]"
                    :aria-label="`查看《${topicBook.name}》详情`"
                  >
                    <BookCover
                      :image="topicBook.image"
                      :title="topicBook.name"
                      :author="topicBook.author"
                      :seed="topicBook.id"
                    />
                  </RouterLink>
                </div>
              </div>
            </div>
          </article>
        </div>
      </div>

      <!-- 左右箭头与指示点 -->
      <div class="absolute bottom-4 left-5 right-5 sm:left-10 sm:right-10 z-30 flex items-center justify-between gap-3">
        <div class="flex items-center gap-2">
          <button
            type="button"
            aria-label="上一张"
            class="w-9 h-9 rounded-md border border-accent/35 bg-primary-deep/50 backdrop-blur text-on-primary flex items-center justify-center transition hover:border-accent"
            @click.stop="prev"
          >
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <polyline points="15 18 9 12 15 6" />
            </svg>
          </button>
          <button
            type="button"
            aria-label="下一张"
            class="w-9 h-9 rounded-md border border-accent/35 bg-primary-deep/50 backdrop-blur text-on-primary flex items-center justify-center transition hover:border-accent"
            @click.stop="next"
          >
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <polyline points="9 18 15 12 9 6" />
            </svg>
          </button>
        </div>

        <div class="flex items-center gap-2 rounded-md bg-primary-deep/60 backdrop-blur px-3 py-2" role="group" aria-label="选择轮播图">
          <button
            v-for="(dotSlide, i) in slides"
            :key="dotSlide.key"
            type="button"
            :aria-current="i === activeIndex ? 'true' : undefined"
            :aria-label="`第 ${i + 1} 张：${slideTitle(dotSlide)}`"
            class="rounded-full transition-all duration-300"
            :class="i === activeIndex ? 'w-6 h-1.5 bg-accent-silver' : 'w-2 h-2 bg-camel/60 hover:bg-camel'"
            @click.stop="goTo(i)"
          />
        </div>
      </div>
    </section>
  </div>
  <slot v-else name="fallback" />
</template>
