<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { formatPrice, stockLabel } from '@/api/client'
import type { Book, BookPreview, BookPreviewChapter } from '@/api/types'
import StockBadge from './StockBadge.vue'
import { useCartStore } from '@/stores/cart'

const props = withDefaults(defineProps<{
  open: boolean
  book: Book | null
  preview: BookPreview | null
  loading?: boolean
  // 试读接口失败原因：抽屉内显加载失败带重试，不误报「暂未开放试读」（详情第十轮）。
  error?: string
  initialChapterNo?: number | null
}>(), { loading: false, error: '', initialChapterNo: null })

const emit = defineEmits<{ close: []; retry: [] }>()
const router = useRouter()
const cart = useCartStore()

const activeChapterNo = ref<number>(1)
// 购买 pending 读 store addingBookId 与书卡/详情同口径（详情第八轮），不再本地双轨。
const buying = computed(() => cart.addingBookId !== null)
const buyingThis = computed(() => props.book !== null && cart.addingBookId === props.book.id)
const bodyScroller = ref<HTMLElement | null>(null)
const closeButton = ref<HTMLButtonElement | null>(null)
let previouslyFocused: HTMLElement | null = null

const chapters = computed(() => props.preview?.chapters ?? [])
const activeChapter = computed<BookPreviewChapter | null>(() =>
  chapters.value.find(c => c.chapterNo === activeChapterNo.value) ?? chapters.value[0] ?? null)

const isDemoContent = computed(() =>
  chapters.value.some(c => c.title.includes('演示试读') || c.content.includes('【演示试读】')))

const isOutOfStock = computed(() => props.book?.stock === 0)
const isLockedActive = computed(() => Boolean(activeChapter.value && !activeChapter.value.readable))

const lastReadableChapterNo = computed(() => {
  const readable = chapters.value.filter(c => c.readable)
  return readable.length ? readable[readable.length - 1].chapterNo : -1
})

/** 已读字数：截至当前章（含当前章）的公开可读正文累计字数，封顶试读上限。 */
const readChars = computed(() => {
  if (!props.preview || !activeChapter.value) return 0
  let sum = 0
  for (const ch of chapters.value) {
    if (!ch.readable) continue
    if (ch.chapterNo <= activeChapter.value.chapterNo) {
      sum += ch.content.length
    }
  }
  return Math.min(sum, props.preview.previewLimitChars)
})

const progressPercent = computed(() => {
  const limit = props.preview?.previewLimitChars ?? 0
  if (limit <= 0) return 0
  return Math.min(100, Math.round((readChars.value * 100) / limit))
})

/** 到达试读上限（跨界截断章、最后一章可读章，或点开锁定章）：展示购买卡引导买后解锁。 */
const showLimitPurchaseCard = computed(() => {
  const ch = activeChapter.value
  if (!ch) return false
  return !ch.readable || ch.truncated || ch.chapterNo === lastReadableChapterNo.value
})

function selectChapter(ch: BookPreviewChapter) {
  activeChapterNo.value = ch.chapterNo
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  bodyScroller.value?.scrollTo({ top: 0, behavior: reduceMotion ? 'auto' : 'smooth' })
}

const nextChapter = computed<BookPreviewChapter | null>(() =>
  activeChapter.value ? chapters.value.find(c => c.chapterNo > activeChapter.value!.chapterNo) ?? null : null)

async function addToCart(goToCart: boolean) {
  if (!props.book || isOutOfStock.value || buying.value) return
  const added = await cart.add(props.book.id, 1)
  if (goToCart && added) {
    emit('close')
    await router.push('/cart')
  }
}

function goNextChapter() {
  const current = activeChapter.value
  if (!current) return
  const next = chapters.value.find(c => c.chapterNo > current.chapterNo)
  if (next) selectChapter(next)
}

const dialogRoot = ref<HTMLElement | null>(null)

function onKeydown(e: KeyboardEvent) {
  if (!props.open) return
  if (e.key === 'Escape') {
    emit('close')
    return
  }
  // aria-modal 抽屉焦点圈闭：Tab/Shift+Tab 只在抽屉内循环，
  // 不穿出落到被遮罩盖住的详情页控件上；焦点已在外时拉回首/末控件。
  if (e.key !== 'Tab' || !dialogRoot.value) return
  const focusables = Array.from(dialogRoot.value.querySelectorAll<HTMLElement>(
    'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
  )).filter(el => el.offsetParent !== null || el === document.activeElement)
  if (!focusables.length) return
  const first = focusables[0]
  const last = focusables[focusables.length - 1]
  const active = document.activeElement
  if (e.shiftKey && (active === first || !dialogRoot.value.contains(active))) {
    e.preventDefault()
    last.focus()
  } else if (!e.shiftKey && (active === last || !dialogRoot.value.contains(active))) {
    e.preventDefault()
    first.focus()
  }
}

watch(() => [props.open, props.initialChapterNo, props.preview?.bookId], ([isOpen]) => {
  if (!isOpen) return
  const requested = props.initialChapterNo
  if (requested != null && chapters.value.some(c => c.chapterNo === requested)) {
    activeChapterNo.value = requested
  } else {
    const firstReadable = chapters.value.find(c => c.readable)
    activeChapterNo.value = firstReadable ? firstReadable.chapterNo : (chapters.value[0]?.chapterNo ?? 1)
  }
  bodyScroller.value?.scrollTo({ top: 0 })
}, { immediate: true })

watch(() => props.open, (open) => {
  if (typeof document === 'undefined') return
  document.body.style.overflow = open ? 'hidden' : ''
  if (open) {
    document.addEventListener('keydown', onKeydown)
    // 键盘用户打开抽屉时焦点移入关闭钮，关闭后还原到打开前的控件，不丢焦点位置。
    previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null
    void nextTick(() => closeButton.value?.focus())
  } else {
    document.removeEventListener('keydown', onKeydown)
    previouslyFocused?.focus()
    previouslyFocused = null
  }
}, { immediate: true })

onBeforeUnmount(() => {
  if (typeof document !== 'undefined') {
    document.body.style.overflow = ''
    document.removeEventListener('keydown', onKeydown)
  }
})
</script>

<template>
  <Teleport to="body">
    <Transition name="drawer-fade">
      <div v-if="open" ref="dialogRoot" class="fixed inset-0 z-[80] flex justify-end" role="dialog" aria-modal="true" aria-labelledby="preview-drawer-title">
        <!-- 遮罩 -->
        <div class="absolute inset-0 bg-black/45 backdrop-blur-[1px]" @click="emit('close')"></div>

        <!-- 抽屉主体 -->
        <section class="liquid-glass relative w-full sm:w-[min(92vw,680px)] h-full text-ink flex flex-col !rounded-none sm:!rounded-l-[32px] sm:!rounded-r-none">
          <!-- 顶栏 -->
          <header class="px-4 sm:px-6 py-4 shrink-0">
            <div class="flex items-start justify-between gap-3">
              <div class="min-w-0">
                <div class="flex items-center gap-2 flex-wrap">
                  <span class="rounded bg-preview-teal px-2 py-0.5 text-xs font-medium text-white">
                    免费试读前{{ preview?.previewPercent ?? 10 }}%
                  </span>
                  <span v-if="isDemoContent" class="rounded bg-preview-teal-soft px-2 py-0.5 text-xs font-medium text-preview-teal-text">
                    演示试读内容
                  </span>
                </div>
                <h2 id="preview-drawer-title" class="mt-2 text-base sm:text-lg font-bold text-ink truncate">{{ book?.name || '图书试读' }}</h2>
                <p v-if="book" class="text-xs text-muted mt-0.5">{{ book.author }}</p>
              </div>
              <button
                ref="closeButton"
                type="button"
                @click="emit('close')"
                class="w-8 h-8 shrink-0 rounded-lg border border-line/60 flex items-center justify-center text-muted hover:text-ink hover:bg-canvas/60 transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
                :aria-label="book ? `关闭《${book.name}》试读` : '关闭试读'"
              >✕</button>
            </div>

            <!-- 进度条：已读/上限 -->
            <div v-if="preview?.hasPreview" class="mt-3">
              <div class="flex items-center justify-between text-xs text-muted mb-1.5">
                <span class="tabular-nums">试读进度：<strong class="text-ink font-medium">{{ readChars }}</strong> / {{ preview.previewLimitChars }} 字（上限）</span>
                <span class="tabular-nums">{{ progressPercent }}%</span>
              </div>
              <div class="h-1.5 w-full rounded-full bg-mist overflow-hidden" role="progressbar" aria-label="试读进度" :aria-valuenow="progressPercent" aria-valuemin="0" aria-valuemax="100">
                <div class="h-full bg-preview-teal rounded-full transition-all duration-300" :style="{ width: progressPercent + '%' }"></div>
              </div>
            </div>
          </header>

          <!-- 内容区 -->
          <div class="flex-1 min-h-0 flex flex-col">
            <div v-if="loading" class="flex-1 flex items-center justify-center text-sm text-muted" role="status">
              正在加载试读目录与正文…
            </div>

            <!-- 试读加载失败：与目录区同口径常驻明示带重试，不伪装未开放 -->
            <div v-else-if="error" class="flex-1 flex items-center justify-center p-6">
              <div class="text-center max-w-sm">
                <h3 class="text-base font-semibold text-ink">试读内容加载失败</h3>
                <p class="mt-2 text-sm text-muted leading-relaxed">{{ error }}</p>
                <button type="button" class="btn-ghost mt-4" aria-label="重新加载试读内容" @click="emit('retry')">重新加载</button>
              </div>
            </div>

            <!-- 无试读人话空状态 -->
            <div v-else-if="!preview || !preview.hasPreview || !chapters.length" class="flex-1 flex items-center justify-center p-6">
              <div class="text-center max-w-sm">
                <div class="mx-auto w-14 h-14 rounded-2xl bg-preview-teal-soft text-preview-teal-text flex items-center justify-center text-2xl font-bold">读</div>
                <h3 class="mt-4 text-base font-semibold text-ink">这本书暂未开放试读内容</h3>
                <p class="mt-2 text-sm text-muted leading-relaxed">书店还没有为本书上传可公开试读的章节，你可以先阅读内容简介与其他读者评价，看好再决定是否购买。</p>
              </div>
            </div>

            <template v-else>
              <!-- 演示内容标注 -->
              <div v-if="isDemoContent" class="px-4 sm:px-6 py-2.5 bg-preview-teal-soft text-preview-teal-text text-xs leading-relaxed border-b border-line/60">
                演示说明：以下章节标题与导读正文均标注「演示试读」，为基于本书简介撰写的原创导读示例，不是原著正文，不摘自原著段落。
              </div>

              <div class="flex-1 min-h-0 flex flex-col md:flex-row">
                <!-- 目录（桌面左栏 / 移动顶部横向列表） -->
                <aside class="md:w-52 shrink-0 bg-surface border-b md:border-b-0 md:border-r border-line/60 md:overflow-y-auto max-h-44 md:max-h-none overflow-y-auto focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50" aria-label="试读目录" tabindex="0">
                  <div class="px-3 py-2 text-xs font-medium text-muted bg-canvas/70 sticky top-0 tabular-nums">
                    目录（共 {{ preview.totalChapters }} 章）
                  </div>
                  <ul>
                    <li v-for="ch in chapters" :key="ch.chapterNo">
                      <button
                        type="button"
                        :aria-label="`第 ${ch.chapterNo} 章 ${ch.title.replace(/^演示试读 · /, '')}，${ch.readable ? '可试读' : '购买后解锁'}`"
                        :aria-current="ch.chapterNo === activeChapter?.chapterNo ? 'true' : undefined"
                        @click="selectChapter(ch)"
                        class="w-full text-left px-3 py-2.5 text-xs flex items-start justify-between gap-2 border-l-2 transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50"
                        :class="ch.chapterNo === activeChapter?.chapterNo
                          ? 'border-preview-teal bg-preview-teal-soft/60 text-ink font-medium'
                          : 'border-transparent text-muted hover:bg-canvas/60 hover:text-ink'"
                      >
                        <span class="min-w-0 line-clamp-2 leading-snug">第 {{ ch.chapterNo }} 章 · {{ ch.title.replace(/^演示试读 · /, '') }}</span>
                        <span
                          class="shrink-0 rounded px-1.5 py-0.5 text-xs leading-none"
                          :class="ch.readable ? 'bg-preview-teal-soft text-preview-teal-text' : 'bg-mist text-muted'"
                        >{{ ch.readable ? '试读' : '购买后解锁' }}</span>
                      </button>
                    </li>
                  </ul>
                </aside>

                <!-- 正文阅读区 -->
                <div ref="bodyScroller" class="flex-1 min-h-0 overflow-y-auto px-4 sm:px-6 py-5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent-muted/50" role="region" aria-label="试读正文" tabindex="0">
                  <template v-if="activeChapter">
                    <div class="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-line/60">
                      <h3 class="text-base font-bold text-ink leading-snug">{{ activeChapter.title }}</h3>
                      <span class="text-xs text-muted tabular-nums">全章 {{ activeChapter.charCount }} 字</span>
                    </div>

                    <!-- 锁定章：不显示任何正文，只显示购买引导 -->
                    <div v-if="isLockedActive" class="py-10 text-center">
                      <div class="mx-auto w-12 h-12 rounded-full bg-mist flex items-center justify-center text-muted">
                        <svg class="w-5 h-5" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/></svg>
                      </div>
                      <h4 class="mt-3 text-base font-semibold text-ink">本章节购买后解锁</h4>
                      <p class="mt-2 text-xs sm:text-sm text-muted leading-relaxed max-w-sm mx-auto">
                        本章不在公开前 {{ preview.previewPercent }}% 字数上限内，公开试读不会展示其正文。喜欢本书导读方向的话，购买后即可阅读完整内容。
                      </p>
                    </div>

                    <!-- 可读章：严格上限内正文 -->
                    <article v-else class="mt-4 text-[15px] leading-8 text-ink/90 whitespace-pre-wrap">{{ activeChapter.content }}</article>

                    <!-- 到达试读边界提示 + 购买卡 -->
                    <div v-if="showLimitPurchaseCard" class="mt-6 rounded-xl border border-preview-teal/30 bg-surface p-4 sm:p-5">
                      <p class="text-sm font-semibold text-ink">
                        {{ isLockedActive ? '想继续读这一章？购买即可解锁全文' : '免费试读已读到前 10% 上限' }}
                      </p>
                      <p class="mt-1 text-xs text-muted leading-relaxed">
                        {{ activeChapter.truncated
                          ? '本章正文已按全书试读总字数的 10% 上限精确截断，其余试读目录与完整内容购买后开放。'
                          : '试读目录全部开放浏览，未解锁章节与完整原书购买后可读。' }}
                      </p>
                      <div class="mt-4 flex flex-wrap items-center justify-between gap-3">
                        <div>
                          <div class="text-brand-text font-bold text-2xl tabular-nums">
                            <span class="text-sm">¥</span>{{ book ? formatPrice(book.price) : '—' }}
                          </div>
                          <p class="text-xs text-muted mt-0.5">{{ book ? stockLabel(book.stock) : '' }}<span v-if="isOutOfStock" class="ml-1">（暂时缺货）</span></p>
                        </div>
                        <div class="flex gap-2">
                          <button type="button" class="btn-preview !px-3.5 !py-2 !text-xs" :disabled="isOutOfStock || buying" :aria-busy="buyingThis" :aria-label="book ? `将《${book.name}》加入购物车` : undefined" @click="addToCart(false)">
                            {{ buyingThis ? '加入中…' : '加入购物车' }}
                          </button>
                          <button type="button" class="btn-primary !px-4 !py-2 !text-xs" :disabled="isOutOfStock || buying" :aria-busy="buyingThis" :aria-label="book ? (isOutOfStock ? `《${book.name}》暂时缺货` : `立即购买《${book.name}》`) : undefined" @click="addToCart(true)">
                            {{ isOutOfStock ? '暂时缺货' : '立即购买' }}
                          </button>
                        </div>
                      </div>
                    </div>

                    <!-- 非边界的可读章底部也提供温和「下一章」操作 -->
                    <div v-else class="mt-8 pt-4 border-t border-line/60 flex justify-end">
                      <button
                        v-if="nextChapter"
                        type="button"
                        class="btn-preview !py-1.5 !px-3 !text-xs"
                        :aria-label="`继续读第 ${nextChapter.chapterNo} 章 ${nextChapter.title}`"
                        @click="goNextChapter"
                      >
                        继续读下一章 →
                      </button>
                    </div>
                  </template>
                </div>
              </div>
            </template>
          </div>

          <!-- 底部购买条（价格真实，缺货禁用，复用现有购物车 store） -->
          <footer v-if="book" class="bg-surface border-t border-line/60 px-4 sm:px-6 py-3 flex items-center justify-between gap-3 shrink-0">
            <div class="flex items-center gap-2.5 min-w-0">
              <span class="text-brand-text text-xl font-bold tabular-nums">¥{{ formatPrice(book.price) }}</span>
              <StockBadge :stock="book.stock" />
            </div>
            <div class="flex items-center gap-2">
              <button type="button" class="btn-ghost !px-3.5 !py-2 !text-xs" :disabled="isOutOfStock || buying" :aria-busy="buyingThis" :aria-label="`将《${book.name}》加入购物车`" @click="addToCart(false)">{{ buyingThis ? '加入中…' : '加入购物车' }}</button>
              <button type="button" class="btn-primary !px-4 !py-2 !text-xs" :disabled="isOutOfStock || buying" :aria-busy="buyingThis" :aria-label="isOutOfStock ? `《${book.name}》暂时缺货` : `立即购买《${book.name}》`" @click="addToCart(true)">{{ isOutOfStock ? '暂时缺货' : '立即购买' }}</button>
            </div>
          </footer>
        </section>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.drawer-fade-enter-active,
.drawer-fade-leave-active {
  transition: opacity 0.2s ease;
}
.drawer-fade-enter-from,
.drawer-fade-leave-to {
  opacity: 0;
}
</style>
