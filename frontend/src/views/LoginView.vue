<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'
import BrandLogo from '@/components/BrandLogo.vue'
import FlowGradient from '@/components/FlowGradient.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()
const username = ref('')
const password = ref('')
const error = ref('')

/** 仅允许站内相对路径 redirect（防 // 外部跳转），否则回首页。 */
function redirectTarget(): string {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  return raw.startsWith('/') && !raw.startsWith('//') ? raw : '/'
}

// 已登录（含 localStorage 有 token、user 恢复中）访问 /login 直接回 redirect 或首页。
watch(
  () => auth.isAuthenticated,
  (loggedIn) => {
    if (loggedIn) router.replace(redirectTarget())
  },
  { immediate: true },
)

async function submit() {
  if (auth.loading) return // 防重复提交；按钮在 loading 期间同步禁用
  error.value = ''
  try {
    await auth.login(username.value.trim(), password.value)
    toast.show('欢迎回来')
    router.replace(redirectTarget())
  } catch (e) {
    error.value = e instanceof Error ? e.message : '登录失败，请稍后重试'
  }
}

function fillDemo() {
  username.value = 'demo'
  password.value = 'demo123456'
}
</script>

<template>
  <div class="login-flow max-w-md mx-auto animate-in">
    <FlowGradient :variant="1" />
    <div class="relative z-10 px-5 py-8 sm:px-7 sm:py-10">
    <div class="text-center mb-7 text-white">
      <BrandLogo variant="glass" :size="60" class="mb-5" />
      <h1 class="text-xl font-semibold mt-1">登录纸间</h1>
      <p class="text-sm text-white/75 mt-2">登录后即可提交订单、查看我的订单与明细</p>
    </div>

    <form class="login-glass-form p-7 sm:p-8 space-y-5" @submit.prevent="submit">
      <div>
        <label class="label-text" for="username">用户名</label>
        <input id="username" v-model="username" required class="input-field" placeholder="请输入用户名" autocomplete="username" />
      </div>
      <div>
        <label class="label-text" for="password">密码</label>
        <input id="password" v-model="password" type="password" required class="input-field" placeholder="请输入密码" autocomplete="current-password" />
      </div>

      <p v-if="error" class="rounded-md bg-accent-muted/10 border border-accent-muted/25 text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">{{ error }}</p>

      <button type="submit" :disabled="auth.loading" class="btn-primary w-full !py-3">
        {{ auth.loading ? '登录中…' : '登录' }}
      </button>

      <div class="flex items-center justify-between text-xs text-muted pt-1">
        <button type="button" @click="fillDemo" class="hover:text-accent-muted transition">填入演示账号 (demo)</button>
        <RouterLink to="/register" class="hover:text-accent-muted transition">还没有账号？注册 →</RouterLink>
      </div>
    </form>

    <p class="text-center text-[11px] text-white/65 mt-5">
      演示数据均为 demo 假数据；口令以 PBKDF2 哈希存储，仅用于本地演示。
    </p>
    </div>
  </div>
</template>

<style scoped>
/* 登录页是流动渐变的第二处大胆面：大圆角流动底 + 玻璃表单卡 + 黑胶囊按钮 */
.login-flow {
  position: relative;
  overflow: hidden;
  border-radius: 28px;
  box-shadow: 0 30px 60px -30px rgba(8, 47, 73, 0.55);
}
.login-glass-form {
  border-radius: 28px;
  background: linear-gradient(160deg, rgba(255, 255, 255, 0.8), rgba(224, 242, 254, 0.58) 58%, rgba(255, 255, 255, 0.66));
  border: 1px solid rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(24px) saturate(165%);
  -webkit-backdrop-filter: blur(24px) saturate(165%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.9), inset 1px 0 0 rgba(255,255,255,0.45), inset 0 -22px 36px -28px rgba(56,150,248,0.5), 0 28px 56px -24px rgba(2, 6, 23, 0.55);
}
</style>
