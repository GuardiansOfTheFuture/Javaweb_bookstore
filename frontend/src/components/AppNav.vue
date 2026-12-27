<script setup lang="ts">
import { ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { useThemeStore } from '@/stores/theme'
import { useToastStore } from '@/stores/toast'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const cart = useCartStore()
const theme = useThemeStore()
const toast = useToastStore()

const search = ref('')
const mobileOpen = ref(false)

function submitSearch() {
  const q = search.value.trim()
  router.push(q ? { path: '/', query: { q } } : { path: '/' })
  mobileOpen.value = false
}

async function handleLogout() {
  await auth.logout()
  toast.show('已退出登录')
  router.push('/')
}
</script>

<template>
  <header class="fixed top-4 inset-x-0 z-50 px-4 sm:px-6">
    <div class="max-w-7xl mx-auto glass-nav rounded-2xl shadow-glass px-4 sm:px-6 py-3">
      <div class="flex items-center gap-4">
        <RouterLink to="/" class="flex items-center gap-2.5 shrink-0">
          <span class="w-9 h-9 rounded-xl bg-accent text-white flex items-center justify-center text-lg font-display shadow-soft">纸</span>
          <span class="flex flex-col leading-none">
            <span class="font-display text-lg font-semibold tracking-wide">纸间</span>
            <span class="text-[10px] tracking-[0.22em] text-muted uppercase mt-1">Bookstore</span>
          </span>
        </RouterLink>

        <form class="hidden md:flex flex-1 max-w-md relative" @submit.prevent="submitSearch">
          <input
            v-model="search"
            type="search"
            placeholder="搜索书名、作者或主题…"
            class="w-full rounded-full border border-line bg-canvas/80 pl-11 pr-4 py-2.5 text-sm outline-none transition focus:border-accent focus:bg-surface focus:ring-4 focus:ring-accent/10"
          />
          <button type="submit" class="absolute left-3.5 top-1/2 -translate-y-1/2 text-muted hover:text-accent" aria-label="搜索">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
          </button>
        </form>

        <nav class="hidden md:flex items-center gap-1 text-sm ml-auto">
          <RouterLink to="/" class="px-3 py-2 rounded-full transition hover:text-accent" :class="route.path === '/' ? 'text-accent font-medium' : 'text-muted'">书目</RouterLink>
          <RouterLink to="/orders" class="px-3 py-2 rounded-full transition hover:text-accent" :class="route.path.startsWith('/orders') ? 'text-accent font-medium' : 'text-muted'">我的订单</RouterLink>
          <RouterLink v-if="auth.isAdmin" to="/admin" class="px-3 py-2 rounded-full transition hover:text-accent" :class="route.path.startsWith('/admin') ? 'text-accent font-medium' : 'text-muted'">运营台</RouterLink>
        </nav>

        <div class="flex items-center gap-2 ml-auto md:ml-0">
          <button @click="theme.toggle()" class="w-9 h-9 rounded-full border border-line flex items-center justify-center text-muted hover:text-accent transition" :aria-label="theme.isDark ? '切换浅色' : '切换深色'">
            <svg v-if="theme.isDark" class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg>
            <svg v-else class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8Z"/></svg>
          </button>

          <RouterLink to="/cart" class="relative w-9 h-9 rounded-full border border-line flex items-center justify-center text-muted hover:text-accent transition" aria-label="购物车">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M3 4h2l2.4 11.2a2 2 0 0 0 2 1.6h7.8a2 2 0 0 0 2-1.6L21 8H6"/><circle cx="10" cy="20" r="1"/><circle cx="18" cy="20" r="1"/></svg>
            <span v-if="cart.totalQuantity" class="absolute -top-1 -right-1 min-w-[18px] h-[18px] px-1 rounded-full bg-accent text-white text-[10px] font-bold flex items-center justify-center">{{ cart.totalQuantity }}</span>
          </RouterLink>

          <template v-if="auth.isAuthenticated">
            <div class="hidden sm:flex items-center gap-2 pl-2 border-l border-line">
              <span class="text-sm text-ink max-w-[90px] truncate">{{ auth.user?.username }}</span>
              <button @click="handleLogout" class="text-xs text-muted hover:text-accent transition">退出</button>
            </div>
          </template>
          <RouterLink v-else to="/login" class="btn-primary !px-4 !py-2 text-xs sm:text-sm">登录</RouterLink>

          <button @click="mobileOpen = !mobileOpen" class="md:hidden w-9 h-9 rounded-full border border-line flex items-center justify-center text-muted" aria-label="菜单">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M4 7h16M4 12h16M4 17h16"/></svg>
          </button>
        </div>
      </div>

      <div v-if="mobileOpen" class="md:hidden mt-3 pt-3 border-t border-line space-y-3 animate-in">
        <form class="relative" @submit.prevent="submitSearch">
          <input v-model="search" type="search" placeholder="搜索书名、作者或主题…" class="input-field !rounded-full pl-10" />
          <button type="submit" class="absolute left-3.5 top-1/2 -translate-y-1/2 text-muted"><svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg></button>
        </form>
        <div class="flex flex-wrap gap-2 text-sm">
          <RouterLink to="/" @click="mobileOpen = false" class="pill">书目</RouterLink>
          <RouterLink to="/orders" @click="mobileOpen = false" class="pill">我的订单</RouterLink>
          <RouterLink v-if="auth.isAdmin" to="/admin" @click="mobileOpen = false" class="pill">运营台</RouterLink>
          <button v-if="auth.isAuthenticated" @click="handleLogout(); mobileOpen = false" class="pill">退出登录 ({{ auth.user?.username }})</button>
        </div>
      </div>
    </div>
  </header>
</template>
