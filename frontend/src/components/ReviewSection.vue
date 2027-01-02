<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, formatDate, parseBookstoreDate } from '@/api/client'
import type { BookReview, BookReviewSummary } from '@/api/types'
import PaginationBar from '@/components/PaginationBar.vue'
import StarRating from '@/components/StarRating.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

const props = defineProps<{ bookId: string; bookName?: string }>()

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()

const PAGE_SIZE = 10

const summary = ref<BookReviewSummary | null>(null)
const loading = ref(true)
const refreshing = ref(false)
const busy = ref(false)
const error = ref('')
const rating = ref(0)
const content = ref('')
const page = ref(1)
const ratingFilter = ref<number | null>(null)

/** 本人评价只认服务端 mine（按登录会话定位，不含 userId），不再在当前页按 username 猜。 */
const myReview = computed<BookReview | null>(() => summary.value?.mine ?? null)

const averageText = computed(() => {
  const value = summary.value?.averageRating
  return value === null || value === undefined ? '—' : value.toFixed(1)
})
const reviews = computed<BookReview[]>(() => summary.value?.reviews ?? [])

/** 星级筛选胶囊：全部 + 5→1 星，条数取后端全量 ratingDistribution 真实值（全部取 reviewCount）。 */
const ratingOptions = computed<Array<{ value: number | null; label: string; count: number }>>(() => {
  const distribution = summary.value?.ratingDistribution ?? {}
  return [
    { value: null, label: '全部', count: summary.value?.reviewCount ?? 0 },
    ...[5, 4, 3, 2, 1].map((star) => ({
      value: star,
      label: `${star} 星`,
      count: distribution[String(star)] ?? 0,
    })),
  ]
})

function message(e: unknown, fallback: string): string {
  return e instanceof Error && e.message ? e.message : fallback
}

/** 后端 LocalDateTime 按上海墙钟解析取日期；解析失败时静默不显示，不白屏。 */
function dateText(value: string): string {
  return parseBookstoreDate(value) ? formatDate(value) : ''
}

function syncForm() {
  rating.value = myReview.value?.rating ?? 0
  content.value = myReview.value?.content ?? ''
}

/**
 * 拉当前筛选/页码的评价。首次加载（无旧数据）走骨架屏；翻页/切筛选/发表后刷新保留旧列表，
 * 失败时人话报错且不清空旧列表。syncForm 只在首次加载、换书、发表/删除后回填编辑框，
 * 翻页切筛选不打扰正在输入的内容。
 */
let loadSeq = 0

async function load(options: { syncForm?: boolean } = {}) {
  const seq = ++loadSeq
  if (summary.value) refreshing.value = true
  else loading.value = true
  error.value = ''
  try {
    const data = await api.reviews(props.bookId, {
      page: page.value,
      size: PAGE_SIZE,
      rating: ratingFilter.value,
    })
    // 发表/删除刷新、登录态变化、翻页切筛选并发时只认最新一次，旧响应后到不覆盖。
    if (seq !== loadSeq) return
    summary.value = data
    // 后端钳制后的页码为准（超页时列表为空但页码如实回显，分页条仍可点回）。
    page.value = summary.value.page
    if (options.syncForm) syncForm()
  } catch (e) {
    if (seq !== loadSeq) return
    error.value = message(e, '评价暂时加载不出来，请稍后重试')
    if (!summary.value) summary.value = null
  } finally {
    if (seq === loadSeq) {
      loading.value = false
      refreshing.value = false
    }
  }
}

function selectRatingFilter(value: number | null) {
  if (ratingFilter.value === value || refreshing.value) return
  ratingFilter.value = value
  page.value = 1
  void load()
}

function goPage(next: number) {
  if (next === page.value || refreshing.value) return
  page.value = next
  void load()
}

onMounted(() => load({ syncForm: true }))
watch(
  () => props.bookId,
  () => {
    page.value = 1
    ratingFilter.value = null
    summary.value = null
    void load({ syncForm: true })
  },
)
// 登录态变化后 mine 口径随之变化（登录出现本人评价、退出变 null），回第 1 页同步。
watch(
  () => auth.isAuthenticated,
  () => {
    page.value = 1
    void load({ syncForm: true })
  },
)

async function submit() {
  if (!auth.isAuthenticated) {
    toast.show('请先登录后再发表评价', 'error')
    void router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  // 前端先做非空/范围校验并人话提示，后端校验仍是准绳。
  if (!Number.isInteger(rating.value) || rating.value < 1 || rating.value > 5) {
    toast.show('请先选择 1 到 5 星评分', 'error')
    return
  }
  const text = content.value.trim()
  if (!text) {
    toast.show('请写下评价内容', 'error')
    return
  }
  if (text.length > 1000) {
    toast.show('评价内容不能超过 1000 个字', 'error')
    return
  }
  if (busy.value) return
  busy.value = true
  const editing = !!myReview.value
  try {
    await api.saveReview(props.bookId, { rating: rating.value, content: text })
    toast.show(editing ? '评价已更新' : '评价已发布，感谢分享')
    // 本人评价 updated_at 最新排最前：回全部筛选第 1 页才看得见刚发的评价
    //（停在不匹配的星级筛选下会像没发成功），并同步 mine 与全量汇总。
    ratingFilter.value = null
    page.value = 1
    await load({ syncForm: true })
  } catch (e) {
    toast.show(message(e, '评价保存失败，请稍后重试'), 'error')
  } finally {
    busy.value = false
  }
}

async function removeMine() {
  if (!auth.isAuthenticated || busy.value) return
  busy.value = true
  try {
    await api.deleteMyReview(props.bookId)
    toast.show('已删除我的评价')
    ratingFilter.value = null
    page.value = 1
    await load({ syncForm: true })
  } catch (e) {
    toast.show(message(e, '删除评价失败，请稍后重试'), 'error')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="mt-9 sm:mt-10" aria-labelledby="reviews-heading">
    <h2 id="reviews-heading" class="text-base font-bold text-ink">读者评价</h2>

    <!-- 汇总：平均分大字 + 星级 + 真实条数（全量口径，不随星级筛选/分页变小）；无评价时不编造 0 分 -->
    <div class="mt-6 flex flex-wrap items-center gap-x-10 gap-y-5">
      <div class="flex items-baseline gap-1">
        <span class="font-display text-5xl sm:text-6xl font-semibold text-ink tabular-nums">{{ averageText }}</span>
        <span class="text-xs text-muted">/ 5.0</span>
      </div>
      <div class="space-y-2">
        <StarRating :value="summary?.averageRating ?? 0" size="md" />
        <p class="text-xs text-muted tabular-nums" aria-live="polite">
          <template v-if="summary && summary.reviewCount > 0">共 {{ summary.reviewCount }} 条真实评价</template>
          <template v-else>暂无评分</template>
        </p>
      </div>
    </div>

    <div v-if="loading" class="mt-6 space-y-3" aria-busy="true">
      <span class="sr-only" role="status">正在加载读者评价…</span>
      <div v-for="n in 2" :key="n" class="py-2 space-y-3" aria-hidden="true">
        <div class="skeleton h-3 w-24 rounded"></div>
        <div class="skeleton h-3 w-full rounded"></div>
        <div class="skeleton h-3 w-2/3 rounded"></div>
      </div>
    </div>

    <div v-else-if="error && !summary" class="mt-6 py-6">
      <p class="text-sm text-muted">{{ error }}</p>
      <button type="button" class="btn-ghost mt-4" aria-label="重新加载读者评价" @click="load({ syncForm: true })">重新加载</button>
    </div>

    <template v-else-if="summary">
      <!-- 写/改自己的评价（回填来自服务端 mine） -->
      <div class="card-surface mt-6 p-5 sm:p-6">
        <form v-if="auth.isAuthenticated" aria-labelledby="review-form-heading" @submit.prevent="submit">
          <div class="flex flex-wrap items-center justify-between gap-3">
            <h3 id="review-form-heading" class="text-sm font-medium">{{ myReview ? '我的评价' : '写下你的评价' }}</h3>
            <span v-if="myReview" class="flex items-center gap-2">
              <span v-if="myReview.verifiedPurchase"
                class="rounded bg-brand-soft px-1.5 py-0.5 text-xs font-medium text-brand-text">已购评价</span>
              <span class="text-xs text-muted">已评价，可修改或删除</span>
            </span>
          </div>
          <div class="mt-4 flex flex-wrap items-center gap-3">
            <span class="text-xs text-muted">我的评分</span>
            <StarRating :value="rating" interactive :disabled="busy" size="lg" @select="rating = $event" />
            <span class="text-xs text-muted" aria-live="polite">{{ rating ? `${rating} 星` : '还未选择' }}</span>
          </div>
          <label class="sr-only" for="review-content-input">{{ bookName ? `评价《${bookName}》的内容` : '评价内容' }}</label>
          <textarea
            id="review-content-input"
            name="content"
            v-model="content"
            class="input-field mt-4 min-h-[104px] resize-y leading-relaxed"
            maxlength="1000"
            :disabled="busy"
            placeholder="说说这本书哪里打动你，或者哪里可以更好（1~1000 字）"
            :aria-label="bookName ? `评价《${bookName}》的内容` : '评价内容'"
            aria-required="true"
            aria-describedby="review-content-count"
          ></textarea>
          <div class="mt-4 flex flex-wrap items-center gap-3">
            <button type="submit" class="btn-primary" :disabled="busy" :aria-busy="busy" :aria-label="bookName ? `${myReview ? '修改' : '发表'}《${bookName}》的评价` : undefined">
              {{ busy ? '提交中…' : myReview ? '修改评价' : '发表评价' }}
            </button>
            <button v-if="myReview" type="button" class="rounded text-xs text-muted hover:text-accent-muted transition disabled:opacity-50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
              :disabled="busy" :aria-busy="busy" :aria-label="bookName ? `删除我对《${bookName}》的评价` : undefined" @click="removeMine">
              删除我的评价
            </button>
            <span id="review-content-count" class="text-xs text-muted tabular-nums">{{ content.trim().length }} / 1000 字</span>
          </div>
        </form>
        <template v-else>
          <h3 class="text-sm font-medium">想说说这本书？</h3>
          <p class="text-sm text-muted mt-2 leading-relaxed">登录后可以给这本书打分、写评价，也能随时修改或删除自己的评价。</p>
          <RouterLink :to="{ path: '/login', query: { redirect: route.fullPath } }" class="btn-primary mt-4">去登录</RouterLink>
        </template>
      </div>

      <!-- 星级筛选胶囊：条数为全量真实分布，切筛选回第 1 页 -->
      <div v-if="summary.reviewCount > 0" class="mt-6 flex flex-wrap items-center gap-2" role="group" aria-label="按星级筛选评价">
        <button
          v-for="option in ratingOptions"
          :key="option.label"
          type="button"
          :disabled="refreshing"
          :aria-pressed="ratingFilter === option.value"
          class="shrink-0 rounded-full border px-3.5 py-1.5 text-xs font-medium transition disabled:opacity-50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
          :class="ratingFilter === option.value
            ? 'border-brand bg-brand-soft text-brand-text'
            : 'border-line/60 bg-surface text-ink hover:border-brand/50'"
          @click="selectRatingFilter(option.value)"
        >
          {{ option.label }}<span class="ml-1 text-xs text-muted tabular-nums">{{ option.count }}</span>
        </button>
      </div>

      <!-- 翻页/切筛选失败：保留旧列表，只提示人话错误 -->
      <p v-if="error" class="mt-4 text-sm text-brand-text" role="alert">{{ error }}</p>

      <!-- 评价列表 / 真实空状态（区分无评价与该星级无评价） -->
      <div v-if="reviews.length === 0 && ratingFilter !== null && summary.reviewCount > 0"
        class="mt-5 py-5">
        <p class="font-display text-base font-medium">没有 {{ ratingFilter }} 星的评价</p>
        <p class="text-xs text-muted mt-2">换个星级看看，或清除筛选查看全部 {{ summary.reviewCount }} 条评价。</p>
        <button type="button" class="btn-ghost mt-4" :disabled="refreshing" @click="selectRatingFilter(null)">清除筛选</button>
      </div>

      <div v-else-if="reviews.length === 0" class="mt-5 py-5">
        <div class="inline-flex text-muted/45" aria-hidden="true">
          <svg width="34" height="34" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.4"
            stroke-linejoin="round" fill="none">
            <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
          </svg>
        </div>
        <p class="font-display text-base font-medium mt-3">还没有评价，来写第一条吧</p>
        <p class="text-xs text-muted mt-2">这里只会显示真实读者写下的内容，不会预置任何示例口碑。</p>
      </div>

      <template v-else>
        <ul class="mt-2 divide-y divide-line/60" :aria-busy="refreshing">
          <li v-for="r in reviews" :key="r.id" class="py-5">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex items-center gap-3">
                <span class="inline-flex w-8 h-8 items-center justify-center rounded-full bg-mist text-secondary text-xs font-medium" aria-hidden="true">
                  {{ r.username.slice(0, 1).toUpperCase() }}
                </span>
                <span class="text-sm font-medium">{{ r.username }}</span>
                <span v-if="r.verifiedPurchase"
                  class="rounded bg-brand-soft px-1.5 py-0.5 text-xs font-medium text-brand-text">已购评价</span>
                <StarRating :value="r.rating" size="sm" />
              </div>
              <time class="text-xs text-muted tabular-nums" :datetime="r.updatedAt || r.createdAt">{{ dateText(r.updatedAt) || dateText(r.createdAt) }}</time>
            </div>
            <p class="text-sm leading-7 text-ink/85 mt-3 whitespace-pre-wrap break-words">{{ r.content }}</p>
          </li>
        </ul>
        <PaginationBar
          :page="page"
          :total-pages="summary.totalPages"
          :total-elements="summary.totalElements"
          unit="条"
          :disabled="refreshing"
          @change="goPage"
        />
      </template>
    </template>
  </section>
</template>
