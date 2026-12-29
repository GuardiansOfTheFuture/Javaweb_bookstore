<script setup lang="ts">
import { onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppNav from '@/components/AppNav.vue'
import AppFooter from '@/components/AppFooter.vue'
import ChatWidget from '@/components/ChatWidget.vue'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { useFavoritesStore } from '@/stores/favorites'
import { useNotificationsStore } from '@/stores/notifications'
import { usePreviewStore } from '@/stores/preview'
import { useToastStore } from '@/stores/toast'

const auth = useAuthStore()
const cart = useCartStore()
const favorites = useFavoritesStore()
const notifications = useNotificationsStore()
const previewStore = usePreviewStore()
const toast = useToastStore()
const route = useRoute()

onMounted(() => {
  auth.fetchMe()
  cart.refresh()
  favorites.refresh()
  void notifications.refreshUnreadCount()
  void previewStore.ensureLoaded()
})

// 登录/注册拿到令牌后从后端拉取收藏与未读通知；登出或 401 清会话时立即清空两者。
watch(
  () => auth.token,
  (token) => {
    if (token) {
      void favorites.refresh()
      void notifications.refreshUnreadCount()
    } else {
      favorites.clear()
      notifications.clear()
    }
  },
)

// 仅监听路由 path（不含首页筛选 query 变化）切换轻量刷新未读数，无定时轮询。
watch(
  () => route.path,
  () => {
    if (auth.isAuthenticated) void notifications.refreshUnreadCount()
  },
)
</script>

<template>
  <div class="min-h-screen flex flex-col">
    <AppNav />
    <main class="flex-1 w-full max-w-[1400px] mx-auto px-3 sm:px-6 lg:px-8 pt-20 pb-24 lg:pb-20">
      <RouterView v-slot="{ Component }">
        <Transition name="fade" mode="out-in">
          <component :is="Component" />
        </Transition>
      </RouterView>
    </main>
    <AppFooter />
    <ChatWidget />

    <Transition name="fade">
      <div
        v-if="toast.message"
        class="fixed bottom-6 left-1/2 -translate-x-1/2 z-[70] max-w-[calc(100vw-2rem)] text-center px-5 py-3 rounded-md text-sm font-medium tracking-wide shadow-soft border animate-in"
        :class="toast.kind === 'error'
          ? 'bg-primary-deep text-on-primary border-accent'
          : 'bg-primary text-on-primary border-primary'"
        role="status"
      >
        {{ toast.message }}
      </div>
    </Transition>
  </div>
</template>

<style>
.fade-enter-active, .fade-leave-active { transition: opacity 0.18s ease; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
</style>
