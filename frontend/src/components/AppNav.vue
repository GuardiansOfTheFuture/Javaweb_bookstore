<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { useNotificationsStore } from '@/stores/notifications'
import { useThemeStore } from '@/stores/theme'
import { useToastStore } from '@/stores/toast'
import { api, coverUrl, formatPrice } from '@/api/client'
import type { BookSuggestion } from '@/api/types'
import BrandLogo from '@/components/BrandLogo.vue'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const cart = useCartStore()
const notifications = useNotificationsStore()
const theme = useThemeStore()
const toast = useToastStore()

type SearchScope = 'desktop' | 'mobile'

const search = ref('')
const loggingOut = ref(false)
const mobileOpen = ref(false)
const userMenuOpen = ref(false)

// 桌面与移动搜索共用 search 输入和一套联想状态；suggestScope 决定下拉面板挂在哪一处。
const suggestions = ref<BookSuggestion[]>([])
const suggestOpen = ref(false)
const suggestScope = ref<SearchScope>('desktop')
const activeIndex = ref(-1)
const desktopSearchForm = ref<HTMLElement | null>(null)
const mobileSearchForm = ref<HTMLElement | null>(null)
let suggestTimer: ReturnType<typeof setTimeout> | null = null
let suggestSeq = 0

function clearSuggestTimer() {
  if (suggestTimer !== null) {
    clearTimeout(suggestTimer)
    suggestTimer = null
  }
}

function closeSuggestions() {
  suggestSeq++ // 立即使任何在途响应失效
  clearSuggestTimer()
  suggestOpen.value = false
  activeIndex.value = -1
}

function scheduleSuggest() {
  clearSuggestTimer()
  const seq = ++suggestSeq
  activeIndex.value = -1
  const q = search.value.trim()
  if (!q) {
    suggestions.value = []
    suggestOpen.value = false
    return
  }
  // 防抖期间先收起旧结果，避免旧词列表误导点击；失败时也保持收起。
  suggestOpen.value = false
  suggestTimer = setTimeout(async () => {
    suggestTimer = null
    try {
      const rows = await api.suggestBooks(q, 8)
      if (seq !== suggestSeq || search.value.trim() !== q) return
      suggestions.value = rows
      activeIndex.value = rows.length > 0 ? 0 : -1
      suggestOpen.value = true
    } catch {
      if (seq !== suggestSeq) return
      suggestions.value = []
      suggestOpen.value = false
      activeIndex.value = -1
    }
  }, 250)
}

// 程序化同步搜索框（URL q 变化）时不触发联想，避免导航后下拉自己弹出来。
let suppressSuggest = false
watch(search, () => { if (!suppressSuggest) scheduleSuggest() }, { flush: 'sync' })

// 搜索词与 URL q 同步（首页第九轮）：只在 q 本身变化时同步（返回完整首页/分类/后退
// 不再留旧词），排序等 q 不变的 query 变化不打扰未提交草稿。
watch(() => route.query.q, (q) => {
  if (route.path !== '/') return
  const next = typeof q === 'string' ? q : ''
  if (next === search.value) return
  suppressSuggest = true
  search.value = next
  suppressSuggest = false
  closeSuggestions()
}, { immediate: true })

function focusSearch(scope: SearchScope) {
  suggestScope.value = scope
  if (search.value.trim() && suggestions.value.length > 0) {
    suggestOpen.value = true
    if (activeIndex.value < 0) activeIndex.value = 0
  }
}

function moveActive(delta: number) {
  if (!suggestOpen.value || suggestions.value.length === 0) return
  const len = suggestions.value.length
  activeIndex.value = ((activeIndex.value < 0 ? 0 : activeIndex.value) + delta + len) % len
}

function onEnterKey(event: KeyboardEvent) {
  const active = suggestOpen.value && activeIndex.value >= 0
    ? suggestions.value[activeIndex.value] : undefined
  if (active) {
    event.preventDefault()
    selectSuggestion(active)
  }
}

function selectSuggestion(item: BookSuggestion) {
  closeSuggestions()
  suggestions.value = []
  search.value = ''
  mobileOpen.value = false
  router.push(`/books/${encodeURIComponent(item.id)}`)
}

function onDocumentClick(event: MouseEvent) {
  const target = event.target as Node | null
  if (!target) return
  if (desktopSearchForm.value?.contains(target) || mobileSearchForm.value?.contains(target)) return
  closeSuggestions()
}

watch(() => route.fullPath, () => {
  userMenuOpen.value = false
  closeSuggestions()
})
watch(mobileOpen, (open) => { if (!open) closeSuggestions() })

onMounted(() => document.addEventListener('click', onDocumentClick))
onBeforeUnmount(() => {
  closeSuggestions()
  document.removeEventListener('click', onDocumentClick)
})

function submitSearch() {
  closeSuggestions()
  const q = search.value.trim()
  router.push(q ? { path: '/', query: { q } } : { path: '/' })
  mobileOpen.value = false
}

async function handleLogout() {
  if (loggingOut.value) return
  loggingOut.value = true
  userMenuOpen.value = false
  try {
    await auth.logout()
    toast.show('已退出登录')
    router.push('/')
  } finally {
    loggingOut.value = false
  }
}
</script>

<template>
  <!-- 液态玻璃顶栏：磨砂透光 + 搜索胶囊 + 圆形玻璃图标按钮（无红色） -->
  <header class="fixed top-0 inset-x-0 z-50 glass-nav">
    <div class="site-container">
      <div class="h-16 flex items-center gap-2.5 sm:gap-5">
        <RouterLink to="/" class="nav-motion nav-motion--link flex items-center shrink-0 min-w-0 px-1 py-1" aria-label="纸间书店首页">
          <span class="nav-ico nav-ico--logo"><BrandLogo variant="glass" :size="32" show-text text-class="text-[16px] sm:text-[17px] text-ink font-semibold" /></span>
        </RouterLink>

        <form ref="desktopSearchForm" class="hidden md:flex flex-1 min-w-0 max-w-2xl relative" role="search" aria-label="搜索图书" @submit.prevent="submitSearch">
          <label for="desktop-search-input" class="sr-only">搜索书名、作者或主题</label>
          <div class="liquid-capsule flex w-full items-stretch overflow-hidden focus-within:ring-2 focus-within:ring-brand/20">
            <input
              id="desktop-search-input"
              name="q"
              v-model="search"
              type="search"
              placeholder="搜索书名、作者或主题，如「算法」「三体」…"
              maxlength="100"
              enterkeyhint="search"
              autocomplete="off"
              role="combobox"
              aria-autocomplete="list"
              aria-controls="desktop-suggest-list"
              :aria-activedescendant="suggestOpen && suggestScope === 'desktop' && activeIndex >= 0 ? `desktop-suggest-option-${activeIndex}` : undefined"
              :aria-expanded="suggestOpen && suggestScope === 'desktop'"
              class="flex-1 min-w-0 bg-transparent pl-3.5 pr-2 py-2 text-sm text-ink placeholder:text-muted/80 outline-none"
              @focus="focusSearch('desktop')"
              @keydown.down.prevent="moveActive(1)"
              @keydown.up.prevent="moveActive(-1)"
              @keydown.enter="onEnterKey"
              @keydown.esc.prevent="closeSuggestions"
            />
            <button type="submit" class="nav-motion shrink-0 bg-brand hover:bg-brand-hover text-on-brand text-sm font-medium px-4 lg:px-5 transition flex items-center gap-1.5" aria-label="搜索">
              <svg class="nav-ico nav-ico--search w-4 h-4" fill="none" stroke="currentColor" stroke-width="2.2" viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
              <span class="hidden lg:inline">搜索</span>
            </button>
          </div>

          <div
            v-if="suggestOpen && suggestScope === 'desktop'"
            class="card-surface shadow-lg absolute left-0 right-0 top-full mt-2 z-50 overflow-hidden"
          >
            <ul v-if="suggestions.length" id="desktop-suggest-list" role="listbox" class="py-1.5 max-h-80 overflow-y-auto">
              <li v-for="(item, index) in suggestions" :key="item.id" :id="`desktop-suggest-option-${index}`" role="option" :aria-selected="index === activeIndex">
                <button
                  type="button"
                  class="w-full flex items-center gap-3 px-3 py-2 text-left transition focus-visible:ring-2 ring-inset ring-accent-muted/50 outline-none"
                  :class="index === activeIndex ? 'bg-canvas' : 'hover:bg-canvas/70'"
                  @mousedown.prevent
                  @mouseenter="activeIndex = index"
                  @click="selectSuggestion(item)"
                >
                  <span class="w-9 h-12 shrink-0 rounded-md overflow-hidden bg-canvas text-accent-muted flex items-center justify-center text-xs">
                    <img v-if="item.imageUrl" :src="coverUrl(item.imageUrl)" :alt="item.name + ' 封面'" decoding="async" class="w-full h-full object-cover" />
                    <span v-else>书</span>
                  </span>
                  <span class="min-w-0 flex-1">
                    <span class="block text-sm font-medium text-ink truncate">{{ item.name }}</span>
                    <span class="block text-xs text-muted truncate mt-0.5">{{ item.author }}</span>
                  </span>
                  <span class="text-right shrink-0">
                    <span class="block text-sm font-semibold text-brand-text tabular-nums">¥{{ formatPrice(item.price) }}</span>
                    <span class="block text-xs text-muted mt-0.5">{{ item.matchType === 'TITLE' ? '书名命中' : '作者命中' }}</span>
                  </span>
                </button>
              </li>
            </ul>
            <p v-else class="px-4 py-5 text-center text-sm text-muted">没有找到相关图书</p>
          </div>
        </form>

        <nav class="hidden lg:flex items-center gap-0.5 text-sm ml-auto shrink-0">
          <RouterLink to="/" class="nav-motion nav-motion--link px-2 py-2 rounded-md transition hover:text-brand-text whitespace-nowrap inline-flex items-center gap-1.5" :class="route.path === '/' ? 'text-brand-text font-medium' : 'text-ink'"><svg class="nav-ico nav-ico--book w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20V4a2 2 0 0 0-2-2H6.5A2.5 2.5 0 0 0 4 4.5v15Z"/><path d="M4 19.5A2.5 2.5 0 0 0 6.5 22H20v-5"/></svg>书目</RouterLink>
          <RouterLink to="/seckill" class="nav-motion nav-motion--link px-2 py-2 rounded-md transition hover:text-brand-text whitespace-nowrap inline-flex items-center gap-1.5" :class="route.path === '/seckill' ? 'text-brand-text font-medium' : 'text-ink'"><svg class="nav-ico nav-ico--bolt w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M13 2 4.5 13.5H11L9.5 22 19 10h-6.5L13 2Z"/></svg>秒杀</RouterLink>
          <RouterLink to="/coupons" class="nav-motion nav-motion--link px-2 py-2 rounded-md transition hover:text-brand-text whitespace-nowrap inline-flex items-center gap-1.5" :class="route.path === '/coupons' ? 'text-brand-text font-medium' : 'text-ink'"><svg class="nav-ico nav-ico--ticket w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M3 9V7a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v2a3 3 0 0 0 0 6v2a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-2a3 3 0 0 0 0-6Z"/><path d="M13 5v2m0 4v2m0 4v2"/></svg>领券</RouterLink>
          <RouterLink to="/ai" class="nav-motion nav-motion--link px-2 py-2 rounded-md transition hover:text-brand-text whitespace-nowrap inline-flex items-center gap-1.5" :class="route.path === '/ai' ? 'text-brand-text font-medium' : 'text-ink'"><svg class="nav-ico w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M21 11.5a8.5 8.5 0 0 1-12.4 7.5L3 21l2-5.6A8.5 8.5 0 1 1 21 11.5Z"/><circle class="nav-ai-dot" cx="8.5" cy="11.5" r="0.6" fill="currentColor"/><circle class="nav-ai-dot" cx="12" cy="11.5" r="0.6" fill="currentColor"/><circle class="nav-ai-dot" cx="15.5" cy="11.5" r="0.6" fill="currentColor"/></svg>AI 问书</RouterLink>
          <RouterLink to="/orders" class="nav-motion nav-motion--link px-2 py-2 rounded-md transition hover:text-brand-text whitespace-nowrap inline-flex items-center gap-1.5" :class="route.path.startsWith('/orders') ? 'text-brand-text font-medium' : 'text-ink'"><svg class="nav-ico nav-ico--order w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M21 8 12 3 3 8v8l9 5 9-5V8Z"/><path d="m3 8 9 5 9-5M12 13v8"/></svg>我的订单</RouterLink>
          <RouterLink v-if="auth.isAdmin" to="/admin" class="nav-motion nav-motion--link px-2 py-2 rounded-md transition hover:text-brand-text whitespace-nowrap inline-flex items-center gap-1.5" :class="route.path.startsWith('/admin') ? 'text-brand-text font-medium' : 'text-ink'"><svg class="nav-ico nav-ico--grid w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/></svg>运营台</RouterLink>
        </nav>

        <div class="flex items-center gap-1.5 sm:gap-2 ml-auto lg:ml-0 shrink-0">
          <button @click="theme.toggle()" class="nav-motion nav-motion--icon liquid-circle w-10 h-10 flex items-center justify-center text-muted hover:text-ink transition" :data-tip="theme.isDark ? '浅色' : '深色'" :aria-label="theme.isDark ? '切换浅色' : '切换深色'">
            <svg v-if="theme.isDark" class="nav-ico nav-ico--theme w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg>
            <svg v-else class="nav-ico nav-ico--theme w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8Z"/></svg>
          </button>

          <RouterLink to="/cart" class="nav-motion nav-motion--icon relative h-10 w-10 xl:w-auto px-2.5 rounded-full flex items-center justify-center gap-1.5 text-ink hover:text-brand-text transition shrink-0" aria-label="购物车" data-tip="购物车">
            <svg class="nav-ico nav-ico--cart w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M3 4h2l2.4 11.2a2 2 0 0 0 2 1.6h7.8a2 2 0 0 0 2-1.6L21 8H6"/><circle cx="10" cy="20" r="1"/><circle cx="18" cy="20" r="1"/></svg>
            <span class="hidden xl:inline text-xs font-medium">购物车</span>
            <span v-if="cart.totalQuantity" class="absolute -top-1.5 -right-1.5 min-w-[18px] h-[18px] px-1 rounded-full bg-brand text-on-brand text-xs font-bold tabular-nums flex items-center justify-center">{{ cart.totalQuantity }}</span>
          </RouterLink>

          <RouterLink
            v-if="auth.isAuthenticated"
            to="/notifications"
            class="nav-motion nav-motion--icon liquid-circle relative w-10 h-10 flex items-center justify-center transition shrink-0" data-tip="消息通知"
            :class="route.path === '/notifications' ? 'border-accent-muted/60 text-accent-muted bg-accent-soft' : 'border-line/60 text-muted hover:text-ink'"
            :aria-label="notifications.unreadCount > 0 ? `消息通知，${notifications.unreadCount} 条未读` : '消息通知'"
            >
            <svg class="nav-ico nav-ico--bell w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.7 21a2 2 0 0 1-3.4 0"/></svg>
            <span v-if="notifications.unreadCount > 0" class="absolute -top-1 -right-1 min-w-[18px] h-[18px] px-1 rounded-full bg-brand text-on-brand text-xs font-bold tabular-nums flex items-center justify-center leading-none">{{ notifications.badgeText }}</span>
          </RouterLink>

          <template v-if="auth.isAuthenticated">
            <div class="relative hidden md:block pl-2">
              <button
                type="button"
                @click="userMenuOpen = !userMenuOpen"
                class="nav-motion nav-motion--link flex items-center gap-2 text-sm text-ink hover:text-accent-muted transition px-1.5 py-1"
                aria-haspopup="menu"
                :aria-expanded="userMenuOpen"
              >
                <span class="nav-ico nav-ico--user w-8 h-8 rounded-full bg-brand text-on-brand flex items-center justify-center text-xs font-semibold">{{ (auth.user?.username || '我').slice(0, 1).toUpperCase() }}</span>
                <span class="max-w-[80px] truncate">{{ auth.user?.username || '我的账号' }}</span>
                <svg class="nav-ico nav-ico--chevron w-3 h-3 text-muted" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="m6 9 6 6 6-6"/></svg>
              </button>
              <div v-if="userMenuOpen" class="absolute right-0 top-full mt-2 w-44 card-surface p-1.5 flex flex-col gap-0.5 animate-in" role="menu">
                <span class="px-3 py-2 text-xs text-muted border-b border-line/60 mb-0.5 truncate">{{ auth.user?.username || '我的账号' }}</span>
                <RouterLink to="/orders" class="px-3 py-2 rounded-md text-sm text-muted hover:text-ink hover:bg-canvas transition focus-visible:ring-2 ring-inset ring-accent-muted/50 outline-none">我的订单</RouterLink>
                <RouterLink to="/favorites" class="nav-motion nav-motion--link px-3 py-2 rounded-md text-sm hover:text-ink hover:bg-canvas transition" :class="route.path === '/favorites' ? 'text-brand-text font-medium' : 'text-muted'"><svg class="nav-ico nav-ico--heart w-4 h-4 inline-block align-[-2px] mr-1.5" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M19.5 12.6 12 20l-7.5-7.4A5 5 0 1 1 12 6.2a5 5 0 1 1 7.5 6.4Z"/></svg>我的收藏</RouterLink>
                <RouterLink to="/notifications" class="flex items-center justify-between gap-2 px-3 py-2 rounded-md text-sm hover:text-ink hover:bg-canvas transition focus-visible:ring-2 ring-inset ring-accent-muted/50 outline-none" :class="route.path === '/notifications' ? 'text-brand-text font-medium' : 'text-muted'">
                  <span>消息通知</span>
                  <span v-if="notifications.unreadCount > 0" class="px-1.5 py-0.5 rounded-full bg-brand text-on-brand text-xs font-bold tabular-nums leading-none">{{ notifications.badgeText }}</span>
                </RouterLink>
                <RouterLink to="/addresses" class="px-3 py-2 rounded-md text-sm text-muted hover:text-ink hover:bg-canvas transition focus-visible:ring-2 ring-inset ring-accent-muted/50 outline-none">收货地址</RouterLink>
                <RouterLink to="/account" class="px-3 py-2 rounded-md text-sm text-muted hover:text-ink hover:bg-canvas transition focus-visible:ring-2 ring-inset ring-accent-muted/50 outline-none">账号设置</RouterLink>
                <RouterLink v-if="auth.isAdmin" to="/admin" class="px-3 py-2 rounded-md text-sm text-muted hover:text-ink hover:bg-canvas transition focus-visible:ring-2 ring-inset ring-accent-muted/50 outline-none">运营台</RouterLink>
                <button @click="handleLogout" :disabled="loggingOut" :aria-busy="loggingOut" class="text-left px-3 py-2 rounded-md text-sm text-muted hover:text-ink hover:bg-canvas transition border-t border-line/60 mt-0.5 focus-visible:ring-2 ring-inset ring-accent-muted/50 outline-none disabled:opacity-60">{{ loggingOut ? '退出中…' : '退出登录' }}</button>
              </div>
            </div>
          </template>
          <RouterLink v-else to="/login" class="btn-primary !px-3.5 !py-2 !text-xs">登录</RouterLink>

          <button @click="mobileOpen = !mobileOpen" class="nav-motion nav-motion--icon lg:hidden w-9 h-9 rounded-full border border-line/60 flex items-center justify-center text-muted" aria-label="菜单" aria-controls="mobile-menu" :aria-expanded="mobileOpen" data-tip="菜单">
            <svg class="nav-ico nav-ico--menu w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M4 7h16M4 12h16M4 17h16"/></svg>
          </button>
        </div>
      </div>

      <div v-if="mobileOpen" id="mobile-menu" class="lg:hidden pb-3 pt-1 border-t border-line/60 space-y-3 animate-in">
        <form ref="mobileSearchForm" class="relative" role="search" aria-label="搜索图书" @submit.prevent="submitSearch">
          <label for="mobile-search-input" class="sr-only">搜索书名、作者或主题</label>
          <div class="liquid-capsule flex items-stretch overflow-hidden">
            <input
              id="mobile-search-input"
              name="q"
              v-model="search"
              type="search"
              placeholder="搜索书名、作者或主题…"
              maxlength="100"
              enterkeyhint="search"
              autocomplete="off"
              role="combobox"
              aria-autocomplete="list"
              aria-controls="mobile-suggest-list"
              :aria-activedescendant="suggestOpen && suggestScope === 'mobile' && activeIndex >= 0 ? `mobile-suggest-option-${activeIndex}` : undefined"
              :aria-expanded="suggestOpen && suggestScope === 'mobile'"
              class="flex-1 min-w-0 bg-transparent pl-3.5 pr-2 py-2 text-sm text-ink outline-none"
              @focus="focusSearch('mobile')"
              @keydown.down.prevent="moveActive(1)"
              @keydown.up.prevent="moveActive(-1)"
              @keydown.enter="onEnterKey"
              @keydown.esc.prevent="closeSuggestions"
            />
            <button type="submit" class="nav-motion shrink-0 bg-brand text-on-brand text-sm font-medium px-4 flex items-center gap-1.5" aria-label="搜索"><svg class="nav-ico nav-ico--search w-4 h-4" fill="none" stroke="currentColor" stroke-width="2.2" viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>搜索</button>
          </div>

          <div
            v-if="suggestOpen && suggestScope === 'mobile'"
            class="card-surface shadow-lg absolute left-0 right-0 top-full mt-2 z-50 overflow-hidden"
          >
            <ul v-if="suggestions.length" id="mobile-suggest-list" role="listbox" class="py-1.5 max-h-72 overflow-y-auto">
              <li v-for="(item, index) in suggestions" :key="item.id" :id="`mobile-suggest-option-${index}`" role="option" :aria-selected="index === activeIndex">
                <button
                  type="button"
                  class="w-full flex items-center gap-3 px-3 py-2 text-left transition focus-visible:ring-2 ring-inset ring-accent-muted/50 outline-none"
                  :class="index === activeIndex ? 'bg-canvas' : 'hover:bg-canvas/60'"
                  @mousedown.prevent
                  @mouseenter="activeIndex = index"
                  @click="selectSuggestion(item)"
                >
                  <span class="w-9 h-12 shrink-0 rounded-md overflow-hidden bg-canvas text-accent-muted flex items-center justify-center text-xs">
                    <img v-if="item.imageUrl" :src="coverUrl(item.imageUrl)" :alt="item.name + ' 封面'" decoding="async" class="w-full h-full object-cover" />
                    <span v-else>书</span>
                  </span>
                  <span class="min-w-0 flex-1">
                    <span class="block text-sm font-medium text-ink truncate">{{ item.name }}</span>
                    <span class="block text-xs text-muted truncate mt-0.5">{{ item.author }}</span>
                  </span>
                  <span class="text-right shrink-0">
                    <span class="block text-sm font-semibold text-brand-text tabular-nums">¥{{ formatPrice(item.price) }}</span>
                    <span class="block text-xs text-muted mt-0.5">{{ item.matchType === 'TITLE' ? '书名命中' : '作者命中' }}</span>
                  </span>
                </button>
              </li>
            </ul>
            <p v-else class="px-4 py-5 text-center text-sm text-muted">没有找到相关图书</p>
          </div>
        </form>
        <div v-if="auth.isAuthenticated" class="px-1 text-xs text-muted">
          当前账号：<span class="text-ink font-medium">{{ auth.user?.username || '我的账号（正在恢复…）' }}</span>
        </div>
        <div class="flex flex-wrap gap-2 text-sm">
          <RouterLink to="/" @click="mobileOpen = false" class="pill">书目</RouterLink>
          <RouterLink to="/seckill" @click="mobileOpen = false" class="pill">限时秒杀</RouterLink>
          <RouterLink to="/coupons" @click="mobileOpen = false" class="pill">领券中心</RouterLink>
          <RouterLink to="/ai" @click="mobileOpen = false" class="pill">AI 问书</RouterLink>
          <RouterLink to="/orders" @click="mobileOpen = false" class="pill">我的订单</RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/favorites" @click="mobileOpen = false" class="pill">我的收藏</RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/notifications" @click="mobileOpen = false" class="pill">
            消息通知{{ notifications.unreadCount > 0 ? `（${notifications.badgeText} 未读）` : '' }}
          </RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/addresses" @click="mobileOpen = false" class="pill">收货地址</RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/account" @click="mobileOpen = false" class="pill">账号设置</RouterLink>
          <RouterLink v-if="auth.isAdmin" to="/admin" @click="mobileOpen = false" class="pill">运营台</RouterLink>
          <button v-if="auth.isAuthenticated" @click="handleLogout(); mobileOpen = false" :disabled="loggingOut" :aria-busy="loggingOut" class="pill disabled:opacity-60">{{ loggingOut ? '退出中…' : '退出登录' }}</button>
          <RouterLink v-if="!auth.isAuthenticated" to="/login" @click="mobileOpen = false" class="pill">登录</RouterLink>
        </div>
      </div>
    </div>
  </header>
</template>
