<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '@/api/client'
import type { BookReview, BookReviewSummary } from '@/api/types'
import StarRating from '@/components/StarRating.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

const props = defineProps<{ bookId: string }>()

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()

const summary = ref<BookReviewSummary | null>(null)
const loading = ref(true)
const busy = ref(false)
const error = ref('')
const rating = ref(0)
const content = ref('')

/** 公开响应不含 userId，用展示名快照与登录用户名比对定位「我的评价」。 */
const myReview = computed<BookReview | null>(() => {
  const username = auth.user?.username
  if (!username || !summary.value) return null
  return summary.value.reviews.find((r) => r.username === username) ?? null
})

const averageText = computed(() => {
  const value = summary.value?.averageRating
  return value === null || value === undefined ? '—' : value.toFixed(1)
})
const reviews = computed<BookReview[]>(() => summary.value?.reviews ?? [])

function message(e: unknown, fallback: string): string {
  return e instanceof Error && e.message ? e.message : fallback
}

/** 后端 LocalDateTime 的 ISO 字符串；解析失败时静默不显示，不白屏。 */
function dateText(value: string): string {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return date.toLocaleDateString('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit' })
}

function syncForm() {
  rating.value = myReview.value?.rating ?? 0
  content.value = myReview.value?.content ?? ''
}

function setRating(n: number) {
  rating.value = n
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    summary.value = await api.reviews(props.bookId)
    syncForm()
  } catch (e) {
    error.value = message(e, '评价暂时加载不出来，请稍后重试')
    summary.value = null
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(() => props.bookId, load)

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
    await load()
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
    await load()
  } catch (e) {
    toast.show(message(e, '删除评价失败，请稍后重试'), 'error')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="mt-14 sm:mt-16 animate-in" aria-labelledby="reviews-heading">
    <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Reader reviews</p>
    <h2 id="reviews-heading" class="font-display text-2xl sm:text-3xl font-semibold mt-2">读者评价</h2>
    <p class="text-sm text-muted mt-2 leading-relaxed">评分来自登录用户的真实评价，一人一书只保留一条，可随时修改或删除。</p>

    <!-- 汇总：平均分大字 + 星级 + 真实条数；无评价时不编造 0 分 -->
    <div class="card-surface mt-6 p-5 sm:p-7 flex flex-wrap items-center gap-x-8 gap-y-5">
      <div class="flex items-baseline gap-1">
        <span class="font-display text-5xl sm:text-6xl font-semibold text-accent tabular-nums">{{ averageText }}</span>
        <span class="text-xs text-muted">/ 5.0</span>
      </div>
      <div class="space-y-2">
        <StarRating :value="summary?.averageRating ?? 0" size="md" />
        <p class="text-xs text-muted">
          <template v-if="summary && summary.reviewCount > 0">共 {{ summary.reviewCount }} 条真实评价</template>
          <template v-else>暂无评分</template>
        </p>
      </div>
    </div>

    <div v-if="loading" class="mt-6 space-y-3">
      <div v-for="n in 2" :key="n" class="card-surface p-5 space-y-3">
        <div class="skeleton h-3 w-24 rounded"></div>
        <div class="skeleton h-3 w-full rounded"></div>
        <div class="skeleton h-3 w-2/3 rounded"></div>
      </div>
    </div>

    <div v-else-if="error" class="card-surface mt-6 px-6 py-8 text-center">
      <p class="text-sm text-muted">{{ error }}</p>
      <button type="button" class="btn-ghost mt-4" @click="load">重新加载</button>
    </div>

    <template v-else>
      <!-- 写/改自己的评价 -->
      <div class="card-surface mt-6 p-5 sm:p-6">
        <template v-if="auth.isAuthenticated">
          <div class="flex flex-wrap items-center justify-between gap-3">
            <h3 class="text-sm font-medium">{{ myReview ? '我的评价' : '写下你的评价' }}</h3>
            <span v-if="myReview" class="text-[11px] text-muted">已评价，可修改或删除</span>
          </div>
          <div class="mt-4 flex flex-wrap items-center gap-3">
            <span class="text-xs text-muted">我的评分</span>
            <StarRating :value="rating" interactive :disabled="busy" size="lg" @select="setRating" />
            <span class="text-xs text-muted">{{ rating ? `${rating} 星` : '还未选择' }}</span>
          </div>
          <textarea
            v-model="content"
            class="input-field mt-4 min-h-[104px] resize-y leading-relaxed"
            maxlength="1000"
            :disabled="busy"
            placeholder="说说这本书哪里打动你，或者哪里可以更好（1~1000 字）"
            aria-label="评价内容"
          ></textarea>
          <div class="mt-4 flex flex-wrap items-center gap-3">
            <button type="button" class="btn-primary" :disabled="busy" @click="submit">
              {{ busy ? '提交中…' : myReview ? '修改评价' : '发表评价' }}
            </button>
            <button v-if="myReview" type="button" class="text-xs text-muted hover:text-rose-500 transition disabled:opacity-50"
              :disabled="busy" @click="removeMine">
              删除我的评价
            </button>
            <span class="text-[11px] text-muted">{{ content.trim().length }} / 1000 字</span>
          </div>
        </template>
        <template v-else>
          <h3 class="text-sm font-medium">想说说这本书？</h3>
          <p class="text-sm text-muted mt-2 leading-relaxed">登录后可以给这本书打分、写评价，也能随时修改或删除自己的评价。</p>
          <RouterLink :to="{ path: '/login', query: { redirect: route.fullPath } }" class="btn-primary mt-4">去登录</RouterLink>
        </template>
      </div>

      <!-- 评价列表 / 真实空状态 -->
      <div v-if="reviews.length === 0" class="card-surface mt-6 px-6 py-12 text-center">
        <div class="inline-flex text-muted/45" aria-hidden="true">
          <svg width="34" height="34" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.4"
            stroke-linejoin="round" fill="none">
            <polygon points="12,2 15.09,8.26 22,9.27 17,14.14 18.18,21.02 12,17.77 5.82,21.02 7,14.14 2,9.27 8.91,8.26" />
          </svg>
        </div>
        <p class="font-display text-base font-medium mt-3">还没有评价，来写第一条吧</p>
        <p class="text-xs text-muted mt-2">这里只会显示真实读者写下的内容，不会预置任何示例口碑。</p>
      </div>

      <ul v-else class="mt-6 space-y-3">
        <li v-for="r in reviews" :key="r.id" class="card-surface p-5 animate-in">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <div class="flex items-center gap-3">
              <span class="inline-flex w-8 h-8 items-center justify-center rounded-full bg-accent-soft text-accent text-xs font-medium">
                {{ r.username.slice(0, 1).toUpperCase() }}
              </span>
              <span class="text-sm font-medium">{{ r.username }}</span>
              <StarRating :value="r.rating" size="sm" />
            </div>
            <span class="text-[11px] text-muted">{{ dateText(r.updatedAt) || dateText(r.createdAt) }}</span>
          </div>
          <p class="text-sm leading-7 text-ink/85 mt-3 whitespace-pre-wrap break-words">{{ r.content }}</p>
        </li>
      </ul>
    </template>
  </section>
</template>
