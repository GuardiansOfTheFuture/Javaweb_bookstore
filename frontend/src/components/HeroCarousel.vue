<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { coverUrl, formatPrice, stockLabel } from '@/api/client'
import type { Book, Category, HotKeyword } from '@/api/types'
import BookCover from './BookCover.vue'
import FlowGradient from './FlowGradient.vue'

type HeroSlide =
  | { key: string; kind: 'book'; book: Book }
  | { key: string; kind: 'category'; category: Category; books: Book[] }

export interface HeroStat { label: string; value: number }

const props = withDefaults(defineProps<{
  slides: HeroSlide[]
  /** 底部真实统计（接口真数，HomeView 传入；无数据整行隐藏，不编造） */
  stats?: HeroStat[]
  categories?: Category[]
  /** 右侧书架条：真实在架图书封面叠排 */
  shelfBooks?: Book[]
  hotKeywords?: HotKeyword[]
  /** 试读入口目标书（真实可试读图书） */
  previewBook?: Book | null
}>(), { stats: () => [], categories: () => [], shelfBooks: () => [], hotKeywords: () => [], previewBook: null })
const emit = defineEmits<{ selectCategory: [id: string]; searchKeyword: [keyword: string] }>()
const router = useRouter()

const activeIndex = ref(0)
const isHovered = ref(false)
const isFocused = ref(false)
const isTouching = ref(false)
const reducedMotion = ref(false)
const isDocumentHidden = ref(false)

const isPaused = computed(() =>
  isHovered.value || isFocused.value || isTouching.value || reducedMotion.value || isDocumentHidden.value)

function hasRating(book: Book) {
  return book.averageRating !== null && book.averageRating !== undefined
}

function slideTitle(slide: HeroSlide) {
  return slide.kind === 'book' ? slide.book.name : `${slide.category.name}分类`
}

// 全幅氛围背景：图书 slide 取本书封面，分类 slide 取该分类第一本书封面；无封面或加载失败回退 slate 冷灰蓝渐变
const failedBackgrounds = ref<Record<string, boolean>>({})

function backgroundUrl(slide: HeroSlide): string {
  const image = slide.kind === 'book' ? slide.book.image : slide.books[0]?.image
  return coverUrl(image)
}

function hasBackground(slide: HeroSlide): boolean {
  const url = backgroundUrl(slide)
  return Boolean(url) && !failedBackgrounds.value[url]
}

function onBackgroundError(slide: HeroSlide) {
  const url = backgroundUrl(slide)
  if (url) failedBackgrounds.value[url] = true
}

function shelfFor(slide: HeroSlide): Book[] {
  const currentId = slide.kind === 'book' ? slide.book.id : ''
  return props.shelfBooks.filter(b => b.id !== currentId).slice(0, 4)
}

function cleanDesc(text: string | null): string {
  return (text || '').replace(/。?\s*[^。]*来源见\s*docs\/cover-sources\.md。?/g, '。').trim()
}

function openAiChat() {
  window.dispatchEvent(new CustomEvent('open-ai-chat'))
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
  // 暂停态不排定时器（首页第九轮）：恢复时 isPaused watch 重新计满 5 秒，
  // 不再出现切后台回来立刻翻页、当前张没看满的情况。
  if (props.slides.length <= 1 || isPaused.value) return
  timer = setTimeout(() => {
    if (!isPaused.value) {
      activeIndex.value = (activeIndex.value + 1) % props.slides.length
    }
    schedule()
  }, 5000)
}

function onVisibilityChange() {
  isDocumentHidden.value = document.hidden
  // 隐藏时 isPaused watch 只负责恢复重排，正在跑的定时器在这里清掉。
  if (document.hidden) clearTimer()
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

// 系统取消触摸（来电/手势接管）只收尾不翻页，不能复用 onTouchEnd 的滑动判定。
function onTouchCancel() {
  isTouching.value = false
  touchDeltaX = 0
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
  isDocumentHidden.value = document.hidden
  document.addEventListener('visibilitychange', onVisibilityChange)
  schedule()
})

onBeforeUnmount(() => {
  clearTimer()
  mediaQuery?.removeEventListener('change', onMotionChange)
  document.removeEventListener('visibilitychange', onVisibilityChange)
})
</script>

<template>
  <div v-if="slides.length" class="relative">
    <section
      class="hero-section relative overflow-hidden outline-none"
      :class="{ 'hero-reduced-motion': reducedMotion }"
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
      @touchcancel="onTouchCancel"
    >
      <p class="sr-only" aria-live="polite" aria-atomic="true">{{ liveText }}</p>

      <div class="h-full overflow-hidden">
        <div
          class="hero-track flex h-full will-change-transform"
          :style="{
            transform: `translate3d(-${activeIndex * 100}%, 0, 0)`,
            transitionDuration: reducedMotion ? '0ms' : undefined,
          }"
        >
          <article
            v-for="(slide, index) in slides"
            :key="slide.key"
            class="hero-slide basis-full shrink-0 w-full h-full relative overflow-hidden cursor-pointer select-none"
            role="group"
            aria-roledescription="slide"
            :aria-label="`${index + 1} / ${slides.length}：${slideTitle(slide)}`"
            :aria-hidden="index !== activeIndex"
            @click="onSlideClick(slide, $event)"
          >
            <!-- 流动渐变大面（浩哥参考图定版）：冷蓝青墨黑缓慢流动+颗粒，封面同图模糊以低透明度融进去保书的身份 -->
            <div class="hero-bg pointer-events-none absolute inset-0 overflow-hidden" aria-hidden="true">
              <FlowGradient :variant="index" />
              <img
                v-if="hasBackground(slide)"
                :src="backgroundUrl(slide)"
                alt=""
                decoding="async"
                class="hero-bg-img"
                :class="{ 'is-active': index === activeIndex }"
                @error="onBackgroundError(slide)"
              />
            </div>
            <div class="hero-overlay pointer-events-none absolute inset-0" aria-hidden="true"></div>

            <!-- 图书主视觉 slide -->
            <div
              v-if="slide.kind === 'book'"
              class="hero-slide-body"
            >
              <div class="hero-copy-card">
                <span class="hero-eyebrow">
                  {{ slide.book.categoryName || '馆藏精选' }}
                </span>
                <h2 class="hero-title font-display font-semibold line-clamp-2 break-words">
                  {{ slide.book.name }}
                </h2>
                <p class="hero-author truncate">{{ slide.book.author }}</p>
                <p v-if="cleanDesc(slide.book.description)" class="hero-desc">{{ cleanDesc(slide.book.description) }}</p>
                <div class="hero-meta">
                  <!-- 评分槽：averageRating 为 null 时完全不渲染评分内容，绝不编造 -->
                  <div class="hero-rating-row">
                    <span
                      v-if="hasRating(slide.book)"
                      class="inline-flex items-center gap-1"
                    >
                      <svg width="13" height="13" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                        <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
                      </svg>
                      <span class="font-semibold tabular-nums">{{ slide.book.averageRating?.toFixed(1) }}</span>
                      <span v-if="slide.book.reviewCount > 0" class="hero-review-count tabular-nums">（{{ slide.book.reviewCount }} 条评价）</span>
                    </span>
                  </div>
                  <span class="hero-stock">{{ stockLabel(slide.book.stock) }}</span>
                  <p class="hero-price font-display font-semibold tabular-nums">
                    <span class="hero-currency">¥</span>{{ formatPrice(slide.book.price) }}
                  </p>
                </div>
                <div class="hero-cta-row">
                  <RouterLink
                    :to="`/books/${slide.book.id}`"
                    class="hero-btn hero-btn-primary"
                    :tabindex="index === activeIndex ? 0 : -1"
                  >
                    查看这本书
                    <span aria-hidden="true">→</span>
                  </RouterLink>
                  <button
                    v-if="slide.book.categoryId"
                    type="button"
                    class="hero-btn hero-btn-secondary"
                    :tabindex="index === activeIndex ? 0 : -1"
                    @click.stop="emit('selectCategory', slide.book.categoryId!)"
                  >
                    <span class="hero-btn-label">逛逛{{ slide.book.categoryName || '该分类' }}</span>
                  </button>
                </div>
                <div v-if="hotKeywords.length" class="hero-hot hero-hot-in-card">
                  <span class="hero-hot-label">大家在搜</span>
                  <button
                    v-for="kw in hotKeywords.slice(0, 4)"
                    :key="kw.keyword"
                    type="button"
                    class="hero-hot-word"
                    :tabindex="index === activeIndex ? 0 : -1"
                    @click.stop="emit('searchKeyword', kw.keyword)"
                  >{{ kw.keyword }}</button>
                </div>
              </div>

              <div class="hero-visual">
                <div v-if="shelfFor(slide).length" class="hero-shelf" aria-label="书架上的其他书">
                  <RouterLink
                    v-for="(shelfBook, si) in shelfFor(slide)"
                    :key="shelfBook.id"
                    :to="`/books/${shelfBook.id}`"
                    class="hero-shelf-book"
                    :style="{ '--si': si }"
                    :tabindex="index === activeIndex ? 0 : -1"
                    :aria-label="`查看《${shelfBook.name}》详情`"
                    :title="shelfBook.name"
                  >
                    <BookCover :image="shelfBook.image" :title="shelfBook.name" :author="shelfBook.author" :seed="shelfBook.id" />
                  </RouterLink>
                </div>
                <RouterLink
                  :to="`/books/${slide.book.id}`"
                  class="cover-glass-card book-cover-card glass-surface"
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

            <!-- 专题分类 slide -->
            <div
              v-else
              class="hero-slide-body"
            >
              <div class="hero-copy-card">
                <span class="hero-eyebrow">
                  分类专题 · 共 <span class="tabular-nums">{{ slide.category.bookCount }}</span> 本
                </span>
                <h2 class="hero-title font-display font-semibold line-clamp-2 break-words">
                  {{ slide.category.name }}
                </h2>
                <p class="hero-topic-desc">
                  {{ slide.category.description || '从这一分类慢慢逛起，挑一本合心意的书。' }}
                </p>
                <div class="hero-cta-row">
                  <button
                    type="button"
                    class="hero-btn hero-btn-primary"
                    :tabindex="index === activeIndex ? 0 : -1"
                    @click.stop="emit('selectCategory', slide.category.id)"
                  >
                    进入该分类
                    <span aria-hidden="true">→</span>
                  </button>
                  <span class="hero-topic-hint">点击封面也可直达单本书</span>
                </div>
              </div>

              <div class="hero-visual">
                <div class="topic-trio">
                  <RouterLink
                    v-for="(topicBook, i) in slide.books.slice(0, 3)"
                    :key="topicBook.id"
                    :to="`/books/${topicBook.id}`"
                    class="topic-cover-card glass-surface"
                    :tabindex="index === activeIndex ? 0 : -1"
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

      <!-- 底部信息带（真实内容填充流动面，不套卡）：统计 / 分类入口 / 热门词 / 试读与 AI 入口 -->
      <div class="hero-strip">
        <dl v-if="stats.length" class="hero-stats">
          <div v-for="stat in stats" :key="stat.label" class="hero-stat">
            <dd>{{ stat.value }}</dd>
            <dt>{{ stat.label }}</dt>
          </div>
        </dl>
        <nav v-if="categories.length" class="hero-cats" aria-label="分类快捷入口">
          <button
            v-for="cat in categories"
            :key="cat.id"
            type="button"
            class="hero-cat"
            @click.stop="emit('selectCategory', cat.id)"
          >{{ cat.name }}<span>{{ cat.bookCount }}</span></button>
        </nav>
        <div class="hero-entries">
          <RouterLink v-if="previewBook" :to="`/books/${previewBook.id}`" class="hero-entry">
            先试读《{{ previewBook.name }}》前 10% →
          </RouterLink>
          <button type="button" class="hero-entry" @click.stop="openAiChat">问 AI 荐书 →</button>
        </div>
      </div>

      <!-- 左右玻璃胶囊箭头：最左 / 最右贴边、垂直居中 -->
      <button
        type="button"
        aria-label="上一张"
        class="hero-arrow hero-arrow-prev"
        @click.stop="prev"
      >
        <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <polyline points="15 18 9 12 15 6" />
        </svg>
      </button>
      <button
        type="button"
        aria-label="下一张"
        class="hero-arrow hero-arrow-next"
        @click.stop="next"
      >
        <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <polyline points="9 18 15 12 9 6" />
        </svg>
      </button>

      <!-- 底部居中玻璃胶囊指示点条 -->
      <div class="hero-dots" role="group" aria-label="选择轮播图">
        <button
          v-for="(dotSlide, i) in slides"
          :key="dotSlide.key"
          type="button"
          :aria-current="i === activeIndex ? 'true' : undefined"
          :aria-label="`第 ${i + 1} 张：${slideTitle(dotSlide)}`"
          class="hero-dot-btn"
          :class="{ 'is-current': i === activeIndex }"
          @click.stop="goTo(i)"
        >
          <span class="hero-dot" aria-hidden="true"></span>
        </button>
      </div>
    </section>
  </div>
  <slot v-else name="fallback" />
</template>

<style scoped>
/* 容器：高度收紧让首屏露商品流（2026-12-31 首页轮转：移动 512/桌面 ≤440），圆角与商品网格对齐 */
.hero-section {
  height: 512px;
  border-radius: 28px;
  background: #0B1220;
}
.hero-section:focus-visible {
  outline: 2px solid rgba(148, 163, 184, 0.85);
  outline-offset: 3px;
}
.hero-track {
  transition-property: transform;
  transition-duration: 700ms;
  transition-timing-function: ease-out;
}
.hero-slide {
  background: #0B1220;
}

/* 全幅模糊氛围底：额外 overscan 防止 blur 边缘透明露底；激活 slide 缓慢推近 1.12 → 1.18 */
.hero-bg {
  background: #0B1220;
}
.hero-bg-img {
  position: absolute;
  inset: -48px;
  width: calc(100% + 96px);
  height: calc(100% + 96px);
  max-width: none;
  object-fit: cover;
  opacity: 0.2;
  mix-blend-mode: luminosity;
  filter: blur(24px) saturate(0.7) brightness(0.75);
  transform: scale(1.12);
  transform-origin: 72% 50%;
}
.hero-bg-img.is-active {
  animation: hero-bg-zoom 6s ease-out both;
}
@keyframes hero-bg-zoom {
  from { transform: scale(1.12); }
  to { transform: scale(1.18); }
}

/* 冷灰蓝渐变罩：左深右浅保可读，底部轻压暗承托指示点，叠一点 slate 冷调不暖 */
.hero-overlay {
  background:
    linear-gradient(180deg, rgba(15, 23, 42, 0) 70%, rgba(15, 23, 42, 0.3) 100%),
    linear-gradient(90deg, rgba(15, 23, 42, 0.42) 0%, rgba(15, 23, 42, 0.14) 45%, rgba(15, 23, 42, 0) 100%);
}

/* 主体布局（移动端：文案卡在上、缩小书封玻璃卡在下，箭头居中落在两者之间留白带，互不遮字） */
.hero-slide-body {
  position: relative;
  z-index: 10;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: space-between;
  height: 100%;
  padding: 12px 0 132px;
}
.hero-copy-card {
  align-self: center;
  height: fit-content;
  width: calc(100% - 32px);
  max-width: 480px;
  margin: 0 16px;
  padding: 13px 15px;
  color: #F8FAFC;
  /* 玻璃文案卡浮于流动面之上（参考图）：磨砂透光+亮边，书封卡是另一层但不嵌套 */
  border-radius: 28px;
  background: linear-gradient(155deg, rgba(255, 255, 255, 0.22), rgba(255, 255, 255, 0.06) 46%, rgba(186, 230, 253, 0.1));
  border: 1px solid rgba(255, 255, 255, 0.38);
  backdrop-filter: blur(22px) saturate(132%);
  -webkit-backdrop-filter: blur(22px) saturate(132%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.55), inset 1px 0 0 rgba(255, 255, 255, 0.22), inset 0 -18px 32px -24px rgba(125, 211, 252, 0.55), 0 24px 48px -20px rgba(2, 6, 23, 0.62);
}
.hero-visual {
  display: flex;
  align-items: center;
  justify-content: center;
  margin: 0 16px;
  max-width: calc(100% - 32px);
}

/* 文案排版 */
.hero-eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  font-size: 12px;
  line-height: 16px;
  color: #DCE3EC;
}
.hero-eyebrow-line {
  display: inline-block;
  width: 16px;
  height: 1px;
  background: #CBD5E1;
  flex-shrink: 0;
}
.hero-title {
  margin-top: 5px;
  font-size: 19px;
  line-height: 1.32;
  color: #F8FAFC;
  letter-spacing: 0.01em;
  text-shadow: 0 1px 2px rgba(2, 6, 23, 0.28);
}
.hero-author {
  margin-top: 3px;
  font-size: 12px;
  line-height: 16px;
  color: rgba(226, 232, 240, 0.92);
}
.hero-meta {
  margin-top: 4px;
  display: flex;
  flex-direction: row;
  align-items: center;
  gap: 12px;
  min-height: 22px;
}
/* 移动端 display:contents：无评分时连空盒都不占 flex gap */
.hero-rating-row {
  display: contents;
}
.hero-rating-row > span {
  color: #E2E8F0;
  font-size: 12px;
  line-height: 18px;
}
.hero-review-count {
  color: rgba(203, 213, 225, 0.88);
}
.hero-price {
  margin: 0;
  font-size: 20px;
  line-height: 22px;
  color: #F8FAFC;
}
.hero-currency {
  font-size: 12px;
  font-weight: 400;
  opacity: 0.85;
  margin-right: 2px;
}
.hero-topic-desc {
  margin-top: 4px;
  font-size: 12px;
  line-height: 16px;
  color: rgba(226, 232, 240, 0.92);
  display: -webkit-box;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

/* CTA：主按钮冷白实底墨字，次按钮共用玻璃三件套 */
.hero-cta-row {
  margin-top: 9px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.hero-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 36px;
  padding: 0 18px;
  border-radius: 999px;
  font-size: 12px;
  line-height: 1.2;
  font-weight: 500;
  letter-spacing: 0.02em;
  white-space: nowrap;
  cursor: pointer;
  text-decoration: none;
  transition: transform 0.2s ease, background-color 0.2s ease, border-color 0.2s ease, color 0.2s ease;
}
.hero-btn-primary {
  background: #F1F5F9;
  border: 1px solid #F1F5F9;
  color: #0F172A;
}
.hero-btn-primary:hover {
  background: #FFFFFF;
  border-color: #FFFFFF;
  transform: translateY(-1px);
}
.hero-btn-primary:active {
  transform: translateY(0) scale(0.98);
}
.hero-btn-primary:focus-visible {
  outline: 2px solid #F8FAFC;
  outline-offset: 2px;
}
.hero-btn-secondary {
  color: #F8FAFC;
  max-width: 112px;
  padding: 0 10px;
  background: rgba(15, 23, 42, 0.28);
  border: 1px solid rgba(255, 255, 255, 0.42);
  backdrop-filter: blur(14px) saturate(150%);
  -webkit-backdrop-filter: blur(14px) saturate(150%);
  box-shadow: inset 0 1px 0 rgba(255,255,255,0.4);
}
.hero-btn-secondary:hover {
  --glass-bg: var(--glass-bg-strong);
  border-color: rgba(255, 255, 255, 0.7);
}
.hero-btn-secondary:focus-visible {
  outline: 2px solid #F8FAFC;
  outline-offset: 2px;
}
.hero-btn-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  min-width: 0;
}
.hero-topic-hint {
  display: none;
}

/* 前景书封玻璃卡 */
.cover-glass-card {
  display: block;
  border-radius: 12px;
  transition: border-color 0.3s ease;
}
.cover-glass-card:focus-visible {
  outline: 2px solid #F8FAFC;
  outline-offset: 3px;
}
.book-cover-card {
  width: 120px;
  padding: 8px;
  border-radius: 12px;
}
.book-cover-card:hover {
  border-color: rgba(255, 255, 255, 0.62);
}

/* 分类前景 3 本玻璃小卡错落 */
.topic-trio {
  display: flex;
  align-items: center;
  justify-content: center;
}
.topic-cover-card {
  display: block;
  flex-shrink: 0;
  padding: 5px;
  border-radius: 14px;
  transform: translateY(var(--ty, 0)) rotate(var(--rot, 0deg)) scale(var(--sc, 1));
  transition: transform 0.35s ease, border-color 0.3s ease;
}
.topic-cover-card:nth-child(1) {
  width: 72px;
  z-index: 10;
  --rot: 0deg;
  --ty: 4px;
}
.topic-cover-card:nth-child(2) {
  width: 76px;
  z-index: 20;
  --rot: 0deg;
  --ty: -6px;
  --sc: 1.04;
  margin-left: -8px;
}
.topic-cover-card:nth-child(3) {
  width: 72px;
  z-index: 10;
  --rot: 0deg;
  --ty: 6px;
  margin-left: -8px;
}
.topic-cover-card:hover {
  --ty: -8px;
  --rot: 0deg;
  border-color: rgba(255, 255, 255, 0.62);
}
.topic-cover-card:focus-visible {
  outline: 2px solid #F8FAFC;
  outline-offset: 3px;
}

/* 箭头：玻璃胶囊 40x52，贴边 12px 垂直居中，z-index 高于文案卡与书封 */
.hero-arrow {
  position: absolute;
  top: 50%;
  transform: translateY(-50%);
  z-index: 40;
  width: 36px;
  height: 36px;
  padding: 0;
  border-radius: 999px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #F8FAFC;
  cursor: pointer;
  background: rgba(15, 23, 42, 0.4);
  border: 1px solid rgba(255, 255, 255, 0.38);
  transition: transform 0.25s ease, background-color 0.25s ease, border-color 0.25s ease, box-shadow 0.25s ease;
}
.hero-arrow-prev {
  left: 12px;
}
.hero-arrow-next {
  right: 12px;
}
.hero-arrow:hover {
  --glass-bg: var(--glass-bg-strong);
  background: linear-gradient(rgba(15, 23, 42, 0.32), rgba(15, 23, 42, 0.32)), var(--glass-bg);
  border-color: rgba(255, 255, 255, 0.72);
  transform: translateY(-50%) scale(1.06);
}
.hero-arrow:active {
  transform: translateY(-50%) scale(0.95);
}
.hero-arrow:focus-visible {
  outline: 2px solid #F8FAFC;
  outline-offset: 3px;
}
.hero-arrow svg {
  filter: drop-shadow(0 1px 2px rgba(2, 6, 23, 0.45));
}

/* 指示点：底部居中玻璃胶囊条，当前点拉长 26x6 冷白 */
.hero-dots {
  position: absolute;
  bottom: 138px;
  right: 16px;
  z-index: 30;
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 5px 4px;
  max-width: calc(100% - 120px);
}
.hero-dot-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 22px;
  padding: 0 3px;
  border: 0;
  background: transparent;
  border-radius: 999px;
  cursor: pointer;
}
.hero-dot-btn:focus-visible {
  outline: 2px solid #F8FAFC;
  outline-offset: 1px;
}
.hero-dot {
  display: block;
  width: 6px;
  height: 6px;
  border-radius: 999px;
  background: rgba(226, 232, 240, 0.45);
  transition: width 0.3s ease, background-color 0.3s ease;
}
.hero-dot-btn:hover .hero-dot {
  background: rgba(248, 250, 252, 0.82);
}
.hero-dot-btn.is-current .hero-dot {
  width: 26px;
  height: 6px;
  background: #F8FAFC;
}

/* 桌面 / 平板横屏（≥768px）：左右双栏，文案卡左边缘 ≥96px 避开左箭头，书封区右留白避开右箭头 */
@media (min-width: 768px) {
  .hero-section {
    height: clamp(400px, 46vh, 440px);
  }
  .hero-slide-body {
    flex-direction: row;
    align-items: center;
    justify-content: space-between;
    gap: 32px;
    padding: 18px 0 80px;
  }
  .hero-copy-card {
    flex: 1 1 0;
    min-width: 0;
    width: auto;
    max-width: 500px;
    margin: 0 0 0 clamp(72px, 6vw, 96px);
    padding: clamp(18px, 1.8vw, 22px) clamp(20px, 2.4vw, 28px);
  }
  .hero-visual {
    flex: 0 0 auto;
    margin-right: clamp(72px, 6vw, 96px);
    margin-left: 0;
    max-width: none;
  }
  .hero-eyebrow {
    font-size: 12px;
    line-height: 16px;
  }
  .hero-title {
    margin-top: 10px;
    font-size: clamp(28px, 2.6vw, 38px);
    line-height: 1.2;
  }
  .hero-author {
    margin-top: 8px;
    font-size: 14px;
    line-height: 20px;
  }
  .hero-meta {
    margin-top: 10px;
    flex-direction: row;
    align-items: baseline;
    gap: 14px;
    min-height: 0;
  }
  .hero-rating-row {
    display: flex;
    height: 22px;
    align-items: center;
  }
  .hero-rating-row > span {
    font-size: 12px;
  }
  .hero-price {
    margin-top: 4px;
    font-size: clamp(22px, 2vw, 28px);
    line-height: 1.25;
  }
  .hero-currency {
    font-size: 14px;
  }
  .hero-cta-row {
    margin-top: 16px;
    gap: 12px;
  }
  .hero-btn {
    height: 40px;
    padding: 0 20px;
    font-size: 13px;
  }
  .hero-btn-secondary {
    max-width: 100%;
    padding: 0 16px;
    font-size: 12px;
  }
  .hero-topic-desc {
    margin-top: 10px;
    font-size: 13px;
    line-height: 20px;
    -webkit-line-clamp: 2;
  }
  .hero-topic-hint {
    display: inline;
    font-size: 12px;
    color: rgba(203, 213, 225, 0.88);
  }
  .book-cover-card {
    width: clamp(170px, 16vw, 216px);
    padding: 10px;
    border-radius: 12px;
  }
  .topic-cover-card {
    padding: 8px;
    border-radius: 12px;
  }
  .topic-cover-card:nth-child(1) {
    width: clamp(112px, 11.5vw, 150px);
    --ty: 10px;
  }
  .topic-cover-card:nth-child(2) {
    width: clamp(120px, 12.5vw, 162px);
    --ty: -10px;
    margin-left: -22px;
  }
  .topic-cover-card:nth-child(3) {
    width: clamp(112px, 11.5vw, 150px);
    --ty: 14px;
    margin-left: -22px;
  }
  .hero-arrow {
    width: 40px;
    height: 40px;
  }
  .hero-arrow-prev {
    left: 20px;
  }
  .hero-arrow-next {
    right: 20px;
  }
  .hero-dots {
    bottom: 76px;
    right: 28px;
  }
}


/* 充实层：简介/库存/书架条/底部信息带（真实内容，不套卡不堆料） */
.hero-desc {
  margin-top: 8px;
  font-size: 13px;
  line-height: 1.65;
  color: rgba(226, 232, 240, 0.9);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.hero-stock {
  font-size: 12px;
  color: rgba(203, 213, 225, 0.92);
}
.hero-visual { position: relative; }
.hero-shelf {
  position: absolute;
  right: 62%;
  bottom: -14px;
  display: flex;
  align-items: flex-end;
}
.hero-shelf-book {
  display: block;
  width: 54px;
  margin-left: -16px;
  border-radius: 6px;
  overflow: hidden;
  box-shadow: 0 14px 28px -12px rgba(2, 6, 23, 0.65);
  transform: rotate(calc((var(--si) - 1.5) * 3deg)) translateY(calc(var(--si) * 3px));
  transition: transform 0.25s ease;
}
.hero-shelf-book:first-child { margin-left: 0; }
.hero-shelf-book:hover { transform: rotate(0deg) translateY(-6px); }
.hero-shelf-book:focus-visible { outline: 2px solid #F8FAFC; outline-offset: 2px; }
.hero-strip {
  position: absolute;
  left: 0; right: 0; bottom: 0;
  z-index: 25;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 28px;
  padding: 14px 20px 16px;
  border-top: 1px solid rgba(255, 255, 255, 0.18);
  background: linear-gradient(180deg, rgba(10, 18, 28, 0), rgba(10, 18, 28, 0.42));
  color: #F1F5F9;
}
.hero-stats { display: flex; gap: 22px; margin: 0; }
.hero-stat dd {
  margin: 0;
  font-size: 20px;
  font-weight: 650;
  line-height: 1.1;
  font-variant-numeric: tabular-nums;
}
.hero-stat dt { font-size: 12px; color: rgba(203, 213, 225, 0.9); margin-top: 2px; }
.hero-cats { display: flex; flex-wrap: wrap; gap: 6px 18px; }
.hero-cat {
  background: none; border: 0; padding: 4px 0; cursor: pointer;
  font-size: 13px; color: #F1F5F9;
  border-bottom: 1px solid rgba(255,255,255,0.35);
}
.hero-cat span { margin-left: 5px; font-size: 12px; color: rgba(203,213,225,0.85); font-variant-numeric: tabular-nums; }
.hero-cat:hover { border-bottom-color: #fff; }
.hero-cat:focus-visible, .hero-hot-word:focus-visible, .hero-entry:focus-visible { outline: 2px solid #F8FAFC; outline-offset: 3px; border-radius: 2px; }
.hero-hot { display: flex; align-items: center; gap: 14px; font-size: 12px; }
.hero-hot-in-card { margin-top: 14px; padding-top: 12px; border-top: 1px solid rgba(255,255,255,0.22); }
.hero-hot-label { color: rgba(203,213,225,0.85); }
.hero-hot-word {
  background: none; border: 0; padding: 2px 0; cursor: pointer;
  font-size: 12px; color: #F1F5F9;
  text-decoration: underline; text-decoration-color: rgba(255,255,255,0.4); text-underline-offset: 4px;
}
.hero-entries { display: flex; gap: 20px; margin-left: auto; }
.hero-entry {
  background: none; border: 0; padding: 4px 0; cursor: pointer;
  font-size: 13px; font-weight: 550; color: #fff; text-decoration: none; white-space: nowrap;
  max-width: 240px; overflow: hidden; text-overflow: ellipsis;
}
.hero-entry:hover { text-decoration: underline; text-underline-offset: 4px; }
@media (min-width: 768px) {
  .hero-strip { padding: 12px 32px 13px; flex-wrap: nowrap; }
  .hero-shelf { right: 82%; bottom: -12px; }
  .hero-shelf-book { width: 76px; margin-left: -18px; }
  .hero-desc { font-size: 14px; }
}
@media (max-width: 767px) {
  /* 热词行在移动端会把文案卡顶高、书封压进底部信息带与统计数字重叠（首页第九轮截图抓到）：
     移动端隐藏卡内热词（筛选视图热门搜索仍在），分类入口单行横滑不换行撑高信息带。 */
  .hero-hot-in-card { display: none; }
  .hero-cats { flex-wrap: nowrap; overflow-x: auto; max-width: 100%; scrollbar-width: none; }
  .hero-cats::-webkit-scrollbar { display: none; }
  .hero-cat { white-space: nowrap; }
  .hero-slide-body { padding-bottom: 148px; }
  .hero-strip { gap: 8px 18px; padding: 12px 16px 14px; }
  .hero-stats { gap: 16px; }
  .hero-stat dd { font-size: 18px; }
  .hero-entries { margin-left: 0; gap: 16px; }
  .hero-entry { font-size: 12px; max-width: 180px; }
  .hero-shelf { right: 58%; bottom: 18px; }
  .hero-shelf-book { width: 46px; margin-left: -14px; }
}

/* reduced-motion：关闭背景推近、轨道滑动与悬浮过渡 */
.hero-reduced-motion .hero-bg-img {
  animation: none !important;
  transform: scale(1.15);
}
.hero-reduced-motion .hero-track {
  transition-duration: 0ms !important;
}
@media (prefers-reduced-motion: reduce) {
  .hero-bg-img {
    animation: none !important;
    transform: scale(1.15) !important;
  }
  .hero-track {
    transition-duration: 0ms !important;
  }
  .cover-glass-card,
  .topic-cover-card,
  .hero-btn,
  .hero-arrow,
  .hero-dot {
    transition: none !important;
  }
}
</style>
