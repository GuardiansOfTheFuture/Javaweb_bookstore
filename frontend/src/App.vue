<script setup lang="ts">
import { onMounted, watch } from 'vue'
import AppNav from '@/components/AppNav.vue'
import AppFooter from '@/components/AppFooter.vue'
import ChatWidget from '@/components/ChatWidget.vue'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { useFavoritesStore } from '@/stores/favorites'
import { useToastStore } from '@/stores/toast'

const auth = useAuthStore()
const cart = useCartStore()
const favorites = useFavoritesStore()
const toast = useToastStore()

onMounted(() => {
  auth.fetchMe()
  cart.refresh()
  favorites.refresh()
})

// 登录/注册拿到令牌后从后端拉取收藏；登出或 401 清会话时立即清空收藏状态。
watch(
  () => auth.token,
  (token) => {
    if (token) void favorites.refresh()
    else favorites.clear()
  },
)
</script>

<template>
  <div class="min-h-screen flex flex-col">
    <AppNav />
    <main class="flex-1 w-full max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-28 pb-20">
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
        class="fixed bottom-6 left-1/2 -translate-x-1/2 z-[70] px-5 py-3 rounded-full text-sm font-medium shadow-lift border animate-in"
        :class="toast.kind === 'error'
          ? 'bg-red-600 text-white border-red-500'
          : 'bg-ink text-canvas border-ink/20'"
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
