<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { Book, Favorite } from '@/api/types'
import { api, formatDateTime, parseBookstoreDate } from '@/api/client'
import BookCard from '@/components/BookCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import PaginationBar from '@/components/PaginationBar.vue'
import SkeletonCard from '@/components/SkeletonCard.vue'
import { useAuthStore } from '@/stores/auth'
import { useFavoritesStore } from '@/stores/favorites'

const PAGE_SIZE = 12

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const favorites = useFavoritesStore()

const items = ref<Favorite[]>([])
const loading = ref(false)
const loadedOnce = ref(false)
const loadFailed = ref(false)
const loadError = ref('')
const page = ref(1)
const totalElements = ref(0)
const totalPages = ref(0)
const keywordInput = ref('')
const appliedQ = ref('')
const cancelingBookId = ref<string | null>(null)

let requestSeq = 0

/** URL query 解析：非法 page 兜底回第 1 页，不把非法值发给后端（与我的订单一致）。 */
function parseQuery() {
  const q = typeof route.query.q === 'string' ? route.query.q.trim() : ''
  const rawPage = typeof route.query.page === 'string' ? Number.parseInt(route.query.page, 10) : NaN
  return { q, page: Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1 }
}

function applyQueryToState() {
  const parsed = parseQuery()
  appliedQ.value = parsed.q
  keywordInput.value = parsed.q
  page.value = parsed.page
}

/** 搜索/页码同步 URL query（默认值省略），刷新或返回不丢状态。 */
function syncQuery() {
  const query: Record<string, string> = {}
  if (appliedQ.value) query.q = appliedQ.value
  if (page.value > 1) query.page = String(page.value)
  void router.replace({ path: route.path, query })
}

async function load() {
  if (!auth.isAuthenticated) {
    items.value = []
    totalElements.value = 0
    totalPages.value = 0
    loadedOnce.value = false
    return
  }
  const seq = ++requestSeq
  loading.value = true
  try {
    const res = await api.favoritesPage(page.value, PAGE_SIZE, appliedQ.value)
    if (seq !== requestSeq) return
    // 页码超出总页数（如取消收藏后总数变少）：回退到最后一页重拉，不停在空页
    if (res.totalElements > 0 && res.items.length === 0 && page.value > res.totalPages) {
      page.value = Math.max(1, res.totalPages)
      syncQuery()
      await load()
      return
    }
    items.value = res.items
    totalElements.value = res.totalElements
    totalPages.value = res.totalPages
    loadedOnce.value = true
    loadFailed.value = false
    loadError.value = ''
  } catch (e) {
    if (seq !== requestSeq) return
    // 失败保留旧列表不白屏；常驻 loadError 明示（首载走整页错误态，刷新失败上方提示+重试，不只靠 toast）
    loadFailed.value = true
    loadError.value = e instanceof Error ? e.message : '收藏加载失败，请稍后重试'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

/** 显式触发搜索（回车/点按钮，与我的订单口径一致，不做逐键请求）：回第 1 页。 */
function submitSearch() {
  if (loading.value) return
  appliedQ.value = keywordInput.value.trim()
  page.value = 1
  syncQuery()
  void load()
}

function clearSearch() {
  if (loading.value) return
  keywordInput.value = ''
  if (!appliedQ.value) return
  appliedQ.value = ''
  page.value = 1
  syncQuery()
  void load()
}

function goPage(target: number) {
  if (loading.value || target < 1 || target > totalPages.value || target === page.value) return
  page.value = target
  syncQuery()
  void load()
}

/** 取消收藏：同步 ids 集合（store.remove 内完成），再刷新当前页（页空自动退一页由 load 兜底）。 */
async function cancel(book: Book) {
  if (cancelingBookId.value) return
  cancelingBookId.value = book.id
  try {
    const result = await favorites.remove(book.id)
    if (result === 'removed') {
      await load()
    }
  } finally {
    cancelingBookId.value = null
  }
}

const showEmptyNoFavorites = computed(
  () => loadedOnce.value && totalElements.value === 0 && !appliedQ.value,
)
const showEmptyNoMatch = computed(
  () => loadedOnce.value && totalElements.value === 0 && appliedQ.value !== '',
)

/** 收藏时间按上海墙钟解析显示；解析失败时静默不显示，不白屏。 */
function favoritedAtText(value: string): string {
  return parseBookstoreDate(value) ? formatDateTime(value) : ''
}

onMounted(() => {
  applyQueryToState()
  void favorites.refresh()
  void load()
})
watch(() => auth.token, () => { void load() })
// 浏览器前进/后退等外部 query 变化时同步状态重拉；与当前状态一致（自家 syncQuery 触发）则跳过防循环
watch(
  () => route.query,
  () => {
    if (route.path !== '/favorites') return
    const parsed = parseQuery()
    if (parsed.q === appliedQ.value && parsed.page === page.value) return
    applyQueryToState()
    void load()
  },
)
</script>

<template>
  <div>
    <div class="flex items-end justify-between gap-4 mt-2">
      <h1 class="text-xl font-semibold">我的收藏</h1>
      <span v-if="loadedOnce" class="text-xs text-muted shrink-0 tabular-nums" aria-live="polite">共 {{ totalElements }} 本</span>
    </div>
    <p class="text-sm text-muted mt-3 leading-relaxed">
      想买又暂时不下单的书先放这里；收藏会保存在账号里，换设备或刷新页面后依然在。
    </p>

    <!-- 关键词搜索：书名/作者，搜索回第 1 页，状态同步 URL query -->
    <form class="flex flex-col sm:flex-row gap-2.5 max-w-lg mt-6" role="search" aria-label="搜索我的收藏" @submit.prevent="submitSearch">
      <label for="favorite-search-input" class="sr-only">搜索收藏的书名或作者</label>
      <input
        id="favorite-search-input"
        name="q"
        v-model="keywordInput"
        type="search"
        maxlength="100"
        enterkeyhint="search"
        autocomplete="off"
        placeholder="搜索书名或作者…"
        class="input-field flex-1 min-w-0"
      />
      <button type="submit" :disabled="loading" class="btn-primary !px-6 shrink-0">搜索</button>
      <button
        v-if="keywordInput || appliedQ"
        type="button"
        :disabled="loading"
        class="btn-ghost shrink-0"
        @click="clearSearch"
      >清除</button>
    </form>

    <p v-if="loadedOnce && loadError" role="status" class="mt-5 text-xs text-muted leading-relaxed">
        收藏列表刷新失败（{{ loadError }}），以下为上次加载的内容。
        <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="loading" @click="load">重新加载</button>
      </p>

    <div v-if="loading && !loadedOnce" class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4 mt-5" aria-busy="true"><span class="sr-only" role="status">收藏加载中</span>
      <SkeletonCard v-for="n in 3" :key="n" />
    </div>

    <EmptyState
      v-else-if="loadFailed && !loadedOnce"
      title="收藏加载失败"
      description="网络或服务暂时不可用，请稍后重试。"
      class="mt-5"
    >
      <button type="button" class="btn-primary" @click="load">重新加载</button>
    </EmptyState>

    <EmptyState
      v-else-if="showEmptyNoMatch"
      title="没有匹配的收藏"
      :description="`收藏里没有书名或作者包含「${appliedQ}」的书，换个关键词试试。`"
      class="mt-5"
    >
      <button type="button" class="btn-primary" @click="clearSearch">清除搜索</button>
    </EmptyState>

    <EmptyState
      v-else-if="showEmptyNoFavorites"
      title="还没有收藏任何书"
      description="看到喜欢的书，点一下封面右上角的心形就能存到这里；去逛逛书目吧。"
      class="mt-5"
    >
      <RouterLink to="/" class="btn-primary">去逛逛书目</RouterLink>
    </EmptyState>

    <template v-else-if="items.length">
      <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4 mt-5">
        <div v-for="f in items" :key="f.book.id" class="space-y-2">
          <BookCard :book="f.book" />
          <div class="flex items-center justify-between gap-2 px-1">
            <span class="text-xs text-muted tabular-nums">{{ favoritedAtText(f.favoritedAt) ? `收藏于 ${favoritedAtText(f.favoritedAt)}` : '已收藏' }}</span>
            <button
              type="button"
              class="text-xs text-muted hover:text-accent-muted transition disabled:opacity-50 disabled:cursor-not-allowed rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
              :disabled="cancelingBookId !== null"
              :aria-busy="cancelingBookId === f.book.id"
              :aria-label="`取消收藏《${f.book.name}》`"
              @click="cancel(f.book)"
            >
              {{ cancelingBookId === f.book.id ? '取消中…' : '取消收藏' }}
            </button>
          </div>
          <p v-if="f.book.stock === 0" class="text-xs text-accent-muted px-1 leading-relaxed">
            《{{ f.book.name }}》暂时缺货，暂时无法加入购物车，等补货后再来。
          </p>
        </div>
      </div>
      <PaginationBar
        :page="page"
        :total-pages="totalPages"
        :total-elements="totalElements"
        unit="本"
        :disabled="loading"
        @change="goPage"
      />
    </template>
  </div>
</template>
