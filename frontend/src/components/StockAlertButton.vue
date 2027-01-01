<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, ApiError } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

/**
 * 缺货到货提醒按钮（只在 stock === 0 缺货时显示，有货/库存未知均隐藏）：
 * - 未登录点击：与收藏一致提示并跳转登录页（redirect 回当前详情页）；
 * - 已登录未订阅：「到货提醒我」；已订阅：「已订阅到货提醒（点击取消）」；
 * - 若点击订阅时后台恰好已补货，后端返回 409，展示后端人话提示并 emit refresh 让父页刷新真实库存。
 */
const props = defineProps<{ bookId: string; bookName?: string; stock: number | null | undefined }>()
const emit = defineEmits<{ refresh: [] }>()

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()

const subscribed = ref(false)
const busy = ref(false)
let statusSeq = 0

const visible = computed(() => props.stock === 0)
const rootClass = computed(() => subscribed.value
  ? 'inline-flex items-center justify-center gap-1.5 rounded-lg border border-brand/45 bg-surface px-4 py-2.5 text-xs sm:text-sm font-medium text-brand-text transition-all duration-200 hover:border-brand hover:bg-brand-soft/60 disabled:opacity-50 disabled:cursor-not-allowed focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50'
  : 'inline-flex items-center justify-center gap-1.5 rounded-lg border border-brand/60 bg-brand-soft px-5 py-2.5 text-sm font-medium text-brand-text transition-all duration-200 hover:bg-brand hover:text-on-brand disabled:opacity-50 disabled:cursor-not-allowed focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50')

async function loadStatus() {
  const seq = ++statusSeq
  if (props.stock !== 0 || !auth.isAuthenticated) {
    subscribed.value = false
    return
  }
  try {
    const status = await api.stockAlertStatus(props.bookId)
    if (seq !== statusSeq || props.bookId !== status.bookId) return
    subscribed.value = status.subscribed
  } catch {
    // 状态查询失败不阻塞详情页展示：默认显示未订阅按钮，用户点击时会以真实接口结果为准
    if (seq === statusSeq) subscribed.value = false
  }
}

async function onClick() {
  if (busy.value) return
  if (!auth.isAuthenticated) {
    toast.show('请先登录后再订阅到货提醒')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  busy.value = true
  try {
    if (subscribed.value) {
      await api.unsubscribeStockAlert(props.bookId)
      subscribed.value = false
      toast.show('已取消到货提醒')
    } else {
      await api.subscribeStockAlert(props.bookId)
      subscribed.value = true
      toast.show('已订阅到货提醒，补货后请留意消息通知')
    }
  } catch (e) {
    if (e instanceof ApiError && e.status === 409) {
      subscribed.value = false
      emit('refresh')
    }
    toast.show(e instanceof Error && e.message ? e.message : '操作失败，请稍后重试', 'error')
  } finally {
    busy.value = false
  }
}

watch(() => [props.bookId, props.stock, auth.token] as const, () => { void loadStatus() })
onMounted(loadStatus)
</script>

<template>
  <button
    v-if="visible"
    type="button"
    :class="rootClass"
    :disabled="busy"
    :aria-busy="busy"
    :aria-pressed="subscribed"
    :aria-label="bookName ? (subscribed ? `取消《${bookName}》到货提醒` : `订阅《${bookName}》到货提醒`) : (subscribed ? '取消到货提醒' : '订阅到货提醒')"
    :title="subscribed ? '已订阅到货提醒，点击取消订阅' : '缺货图书到货时通过站内消息通知你'"
    @click="onClick"
  >
    <svg class="w-4 h-4 shrink-0" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24" aria-hidden="true">
      <path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9" stroke-linecap="round" stroke-linejoin="round"/>
      <path d="M13.7 21a2 2 0 0 1-3.4 0" stroke-linecap="round" stroke-linejoin="round"/>
    </svg>
    <span>{{ busy ? '处理中…' : (subscribed ? '已订阅到货提醒（点击取消）' : '到货提醒我') }}</span>
  </button>
</template>
