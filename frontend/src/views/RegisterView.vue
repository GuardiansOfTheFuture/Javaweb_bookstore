<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()
const error = ref('')
const form = ref({
  username: '',
  password: '',
  phone: '',
  cellphone: '',
  email: '',
  address: '',
})

async function submit() {
  error.value = ''
  try {
    await auth.register({ ...form.value })
    toast.show('注册成功，欢迎来到纸间')
    router.push('/')
  } catch (e) {
    error.value = e instanceof Error ? e.message : '注册失败，请稍后重试'
  }
}
</script>

<template>
  <div class="max-w-xl mx-auto animate-in">
    <div class="text-center mb-8">
      <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Join Us</p>
      <h1 class="font-display text-3xl font-semibold mt-2">创建账号</h1>
      <p class="text-sm text-muted mt-2">填写基本信息，开始你的阅读清单</p>
    </div>

    <form class="card-surface p-7 sm:p-8 space-y-5" @submit.prevent="submit">
      <div class="grid grid-cols-1 sm:grid-cols-2 gap-5">
        <div>
          <label class="label-text" for="username">用户名 *</label>
          <input id="username" v-model="form.username" required minlength="2" maxlength="40" class="input-field" placeholder="2-40 个字符" />
        </div>
        <div>
          <label class="label-text" for="password">密码 *</label>
          <input id="password" v-model="form.password" type="password" required minlength="6" class="input-field" placeholder="至少 6 位" autocomplete="new-password" />
        </div>
        <div>
          <label class="label-text" for="phone">联系电话 *</label>
          <input id="phone" v-model="form.phone" required maxlength="40" class="input-field" placeholder="例如 010-00000000" />
        </div>
        <div>
          <label class="label-text" for="cellphone">手机号 *</label>
          <input id="cellphone" v-model="form.cellphone" required maxlength="40" class="input-field" placeholder="请输入手机号" />
        </div>
        <div class="sm:col-span-2">
          <label class="label-text" for="email">邮箱 *</label>
          <input id="email" v-model="form.email" type="email" required maxlength="40" class="input-field" placeholder="name@example.com" />
        </div>
        <div class="sm:col-span-2">
          <label class="label-text" for="address">收货地址 *</label>
          <input id="address" v-model="form.address" required maxlength="255" class="input-field" placeholder="请输入收货地址" />
        </div>
      </div>

      <p v-if="error" class="rounded-xl bg-red-500/10 text-red-600 dark:text-red-400 px-4 py-2.5 text-xs">{{ error }}</p>

      <button type="submit" :disabled="auth.loading" class="btn-primary w-full !py-3">
        {{ auth.loading ? '注册中…' : '注册并登录' }}
      </button>
      <p class="text-center text-xs text-muted">已有账号？<RouterLink to="/login" class="text-accent hover:underline">去登录</RouterLink></p>
    </form>
  </div>
</template>
