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

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const cart = useCartStore()
const notifications = useNotificationsStore()
const theme = useThemeStore()
const toast = useToastStore()

type SearchScope = 'desktop' | 'mobile'

const search = ref('')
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

watch(search, scheduleSuggest, { flush: 'sync' })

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
  userMenuOpen.value = false
  await auth.logout()
  toast.show('已退出登录')
  router.push('/')
}
</script>

<template>
  <header class="fixed top-4 inset-x-0 z-50 px-4 sm:px-6">
    <div class="max-w-7xl mx-auto glass-nav rounded-lg px-3 sm:px-6 py-3">
      <div class="flex items-center gap-4">
        <RouterLink to="/" class="flex items-center gap-2.5 shrink-0">
          <span class="w-9 h-9 rounded-md bg-primary text-on-primary flex items-center justify-center text-lg font-display">纸</span>
          <span class="flex flex-col leading-none">
            <span class="font-display text-lg font-semibold tracking-wide">纸间</span>
            <span class="text-[10px] tracking-[0.24em] text-muted uppercase mt-1">Bookstore</span>
          </span>
        </RouterLink>

        <form ref="desktopSearchForm" class="hidden md:flex flex-1 max-w-md relative" @submit.prevent="submitSearch">
          <input
            v-model="search"
            type="search"
            placeholder="搜索书名、作者或主题…"
            autocomplete="off"
            role="combobox"
            aria-autocomplete="list"
            aria-controls="desktop-suggest-list"
            :aria-expanded="suggestOpen && suggestScope === 'desktop'"
            class="w-full rounded-full border border-line bg-canvas pl-11 pr-4 py-2.5 text-sm outline-none transition focus:border-primary focus:ring-2 focus:ring-primary/10"
            @focus="focusSearch('desktop')"
            @keydown.down.prevent="moveActive(1)"
            @keydown.up.prevent="moveActive(-1)"
            @keydown.enter="onEnterKey"
            @keydown.esc.prevent="closeSuggestions"
          />
          <button type="submit" class="absolute left-3.5 top-1/2 -translate-y-1/2 text-muted hover:text-accent-muted" aria-label="搜索">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
          </button>

          <div
            v-if="suggestOpen && suggestScope === 'desktop'"
            class="absolute left-0 right-0 top-full mt-2 z-50 card-surface overflow-hidden shadow-glass"
          >
            <ul v-if="suggestions.length" id="desktop-suggest-list" role="listbox" class="py-1.5 max-h-80 overflow-y-auto">
              <li v-for="(item, index) in suggestions" :key="item.id" role="option" :aria-selected="index === activeIndex">
                <button
                  type="button"
                  class="w-full flex items-center gap-3 px-3 py-2 text-left transition"
                  :class="index === activeIndex ? 'bg-canvas' : 'hover:bg-canvas/60'"
                  @mousedown.prevent
                  @mouseenter="activeIndex = index"
                  @click="selectSuggestion(item)"
                >
                  <span class="w-9 h-12 shrink-0 rounded-md overflow-hidden bg-canvas text-accent-muted flex items-center justify-center text-xs font-display">
                    <img v-if="item.imageUrl" :src="coverUrl(item.imageUrl)" :alt="item.name + ' 封面'" class="w-full h-full object-cover" />
                    <span v-else>书</span>
                  </span>
                  <span class="min-w-0 flex-1">
                    <span class="block text-sm font-medium truncate">{{ item.name }}</span>
                    <span class="block text-xs text-muted truncate mt-0.5">{{ item.author }}</span>
                  </span>
                  <span class="text-right shrink-0">
                    <span class="block text-sm font-semibold text-ink">¥{{ formatPrice(item.price) }}</span>
                    <span class="block text-[10px] text-muted mt-0.5">{{ item.matchType === 'TITLE' ? '书名命中' : '作者命中' }}</span>
                  </span>
                </button>
              </li>
            </ul>
            <p v-else class="px-4 py-5 text-center text-sm text-muted">没有找到相关图书</p>
          </div>
        </form>

        <nav class="hidden md:flex items-center gap-1 text-sm ml-auto">
          <RouterLink to="/" class="px-3 py-2 rounded-md transition hover:text-accent-muted tracking-wide" :class="route.path === '/' ? 'text-accent-muted font-medium' : 'text-muted'">书目</RouterLink>
          <RouterLink to="/orders" class="px-3 py-2 rounded-md transition hover:text-accent-muted tracking-wide" :class="route.path.startsWith('/orders') ? 'text-accent-muted font-medium' : 'text-muted'">我的订单</RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/favorites" class="px-3 py-2 rounded-md transition hover:text-accent-muted tracking-wide" :class="route.path === '/favorites' ? 'text-accent-muted font-medium' : 'text-muted'">我的收藏</RouterLink>
          <RouterLink v-if="auth.isAdmin" to="/admin" class="px-3 py-2 rounded-md transition hover:text-accent-muted tracking-wide" :class="route.path.startsWith('/admin') ? 'text-accent-muted font-medium' : 'text-muted'">运营台</RouterLink>
        </nav>

        <div class="flex items-center gap-1.5 sm:gap-2 ml-auto md:ml-0">
          <button @click="theme.toggle()" class="w-9 h-9 rounded-md border border-line flex items-center justify-center text-muted hover:text-accent-muted transition" :aria-label="theme.isDark ? '切换浅色' : '切换深色'">
            <svg v-if="theme.isDark" class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg>
            <svg v-else class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8Z"/></svg>
          </button>

          <RouterLink to="/cart" class="relative w-9 h-9 rounded-md border border-line flex items-center justify-center text-muted hover:text-accent-muted transition shrink-0" aria-label="购物车">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M3 4h2l2.4 11.2a2 2 0 0 0 2 1.6h7.8a2 2 0 0 0 2-1.6L21 8H6"/><circle cx="10" cy="20" r="1"/><circle cx="18" cy="20" r="1"/></svg>
            <span v-if="cart.totalQuantity" class="absolute -top-1 -right-1 min-w-[18px] h-[18px] px-1 rounded-full bg-primary text-on-primary text-[10px] font-bold flex items-center justify-center">{{ cart.totalQuantity }}</span>
          </RouterLink>

          <RouterLink
            v-if="auth.isAuthenticated"
            to="/notifications"
            class="relative w-9 h-9 rounded-md border flex items-center justify-center transition shrink-0"
            :class="route.path === '/notifications' ? 'border-accent-muted/60 text-accent-muted bg-accent-soft' : 'border-line text-muted hover:text-accent-muted'"
            :aria-label="notifications.unreadCount > 0 ? `消息通知，${notifications.unreadCount} 条未读` : '消息通知'"
            title="消息通知"
          >
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.7 21a2 2 0 0 1-3.4 0"/></svg>
            <span v-if="notifications.unreadCount > 0" class="absolute -top-1 -right-1 min-w-[18px] h-[18px] px-1 rounded-full bg-primary text-on-primary text-[10px] font-bold flex items-center justify-center leading-none">{{ notifications.badgeText }}</span>
          </RouterLink>

          <template v-if="auth.isAuthenticated">
            <div class="relative hidden sm:block pl-2 border-l border-line">
              <button
                type="button"
                @click="userMenuOpen = !userMenuOpen"
                class="flex items-center gap-2 text-sm text-ink hover:text-accent-muted transition"
                aria-haspopup="menu"
                :aria-expanded="userMenuOpen"
              >
                <span class="w-8 h-8 rounded-full bg-primary text-on-primary flex items-center justify-center text-xs font-semibold">{{ (auth.user?.username || '我').slice(0, 1).toUpperCase() }}</span>
                <span class="max-w-[90px] truncate">{{ auth.user?.username || '我的账号' }}</span>
                <svg class="w-3 h-3 text-muted" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="m6 9 6 6 6-6"/></svg>
              </button>
              <div v-if="userMenuOpen" class="absolute right-0 top-full mt-2 w-44 card-surface p-1.5 flex flex-col gap-0.5 animate-in" role="menu">
                <span class="px-3 py-2 text-[11px] text-muted border-b border-line mb-0.5 truncate">{{ auth.user?.username || '我的账号' }}</span>
                <RouterLink to="/orders" class="px-3 py-2 rounded-md text-sm text-muted hover:text-accent-muted hover:bg-canvas/60 transition">我的订单</RouterLink>
                <RouterLink to="/favorites" class="px-3 py-2 rounded-md text-sm hover:text-accent-muted hover:bg-canvas/60 transition" :class="route.path === '/favorites' ? 'text-accent-muted font-medium' : 'text-muted'">我的收藏</RouterLink>
                <RouterLink to="/notifications" class="flex items-center justify-between gap-2 px-3 py-2 rounded-md text-sm hover:text-accent-muted hover:bg-canvas/60 transition" :class="route.path === '/notifications' ? 'text-accent-muted font-medium' : 'text-muted'">
                  <span>消息通知</span>
                  <span v-if="notifications.unreadCount > 0" class="px-1.5 py-0.5 rounded-full bg-primary text-on-primary text-[10px] font-bold leading-none">{{ notifications.badgeText }}</span>
                </RouterLink>
                <RouterLink to="/addresses" class="px-3 py-2 rounded-md text-sm hover:text-accent-muted hover:bg-canvas/60 transition" :class="route.path === '/addresses' ? 'text-accent-muted font-medium' : 'text-muted'">收货地址</RouterLink>
                <RouterLink to="/account" class="px-3 py-2 rounded-md text-sm hover:text-accent-muted hover:bg-canvas/60 transition" :class="route.path === '/account' ? 'text-accent-muted font-medium' : 'text-muted'">账号设置</RouterLink>
                <RouterLink v-if="auth.isAdmin" to="/admin" class="px-3 py-2 rounded-md text-sm text-muted hover:text-accent-muted hover:bg-canvas/60 transition">运营台</RouterLink>
                <button @click="handleLogout" class="text-left px-3 py-2 rounded-md text-sm text-muted hover:text-accent-muted hover:bg-canvas/60 transition border-t border-line mt-0.5">退出登录</button>
              </div>
            </div>
          </template>
          <RouterLink v-else to="/login" class="btn-primary !px-4 !py-2 text-xs sm:text-sm">登录</RouterLink>

          <button @click="mobileOpen = !mobileOpen" class="md:hidden w-9 h-9 rounded-full border border-line flex items-center justify-center text-muted" aria-label="菜单">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M4 7h16M4 12h16M4 17h16"/></svg>
          </button>
        </div>
      </div>

      <div v-if="mobileOpen" class="md:hidden mt-3 pt-3 border-t border-line space-y-3 animate-in">
        <form ref="mobileSearchForm" class="relative" @submit.prevent="submitSearch">
          <input
            v-model="search"
            type="search"
            placeholder="搜索书名、作者或主题…"
            autocomplete="off"
            role="combobox"
            aria-autocomplete="list"
            aria-controls="mobile-suggest-list"
            :aria-expanded="suggestOpen && suggestScope === 'mobile'"
            class="input-field !rounded-full pl-10"
            @focus="focusSearch('mobile')"
            @keydown.down.prevent="moveActive(1)"
            @keydown.up.prevent="moveActive(-1)"
            @keydown.enter="onEnterKey"
            @keydown.esc.prevent="closeSuggestions"
          />
          <button type="submit" class="absolute left-3.5 top-1/2 -translate-y-1/2 text-muted" aria-label="搜索"><svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg></button>

          <div
            v-if="suggestOpen && suggestScope === 'mobile'"
            class="absolute left-0 right-0 top-full mt-2 z-50 card-surface overflow-hidden shadow-glass"
          >
            <ul v-if="suggestions.length" id="mobile-suggest-list" role="listbox" class="py-1.5 max-h-72 overflow-y-auto">
              <li v-for="(item, index) in suggestions" :key="item.id" role="option" :aria-selected="index === activeIndex">
                <button
                  type="button"
                  class="w-full flex items-center gap-3 px-3 py-2 text-left transition"
                  :class="index === activeIndex ? 'bg-canvas' : 'hover:bg-canvas/60'"
                  @mousedown.prevent
                  @mouseenter="activeIndex = index"
                  @click="selectSuggestion(item)"
                >
                  <span class="w-9 h-12 shrink-0 rounded-md overflow-hidden bg-canvas text-accent-muted flex items-center justify-center text-xs font-display">
                    <img v-if="item.imageUrl" :src="coverUrl(item.imageUrl)" :alt="item.name + ' 封面'" class="w-full h-full object-cover" />
                    <span v-else>书</span>
                  </span>
                  <span class="min-w-0 flex-1">
                    <span class="block text-sm font-medium truncate">{{ item.name }}</span>
                    <span class="block text-xs text-muted truncate mt-0.5">{{ item.author }}</span>
                  </span>
                  <span class="text-right shrink-0">
                    <span class="block text-sm font-semibold text-ink">¥{{ formatPrice(item.price) }}</span>
                    <span class="block text-[10px] text-muted mt-0.5">{{ item.matchType === 'TITLE' ? '书名命中' : '作者命中' }}</span>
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
          <RouterLink to="/orders" @click="mobileOpen = false" class="pill">我的订单</RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/favorites" @click="mobileOpen = false" class="pill">我的收藏</RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/notifications" @click="mobileOpen = false" class="pill">
            消息通知{{ notifications.unreadCount > 0 ? `（${notifications.badgeText} 未读）` : '' }}
          </RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/addresses" @click="mobileOpen = false" class="pill">收货地址</RouterLink>
          <RouterLink v-if="auth.isAuthenticated" to="/account" @click="mobileOpen = false" class="pill">账号设置</RouterLink>
          <RouterLink v-if="auth.isAdmin" to="/admin" @click="mobileOpen = false" class="pill">运营台</RouterLink>
          <button v-if="auth.isAuthenticated" @click="handleLogout(); mobileOpen = false" class="pill">退出登录</button>
          <RouterLink v-if="!auth.isAuthenticated" to="/login" @click="mobileOpen = false" class="pill">登录</RouterLink>
        </div>
      </div>
    </div>
  </header>
</template>
