<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'
import AuthShell from '@/components/AuthShell.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()
const username = ref('')
const password = ref('')
const showPassword = ref(false)
/** 大写锁定开启时贴字段提示（密码区分大小写，登录失败常见因）。 */
const capsLock = ref(false)
function trackCapsLock(e: KeyboardEvent) { capsLock.value = !!e.getModifierState?.('CapsLock') }
/** 服务端错误（账号/口令/限流）：贴在密码字段下，保留用户名、只清密码。 */
const serverError = ref('')
/** 非凭据错误（账号锁定/限流/网络/5xx）：密码未被证明有误，落按钮上方表单级错误、不清密码不误标字段。 */
const formError = ref('')
const fieldErrors = ref<{ username?: string; password?: string }>({})

const passwordDescribedBy = computed(() =>
  [fieldErrors.value.password ? 'password-error' : serverError.value ? 'login-error' : '', capsLock.value ? 'password-caps' : '']
    .filter(Boolean).join(' ') || undefined,
)
const incomplete = computed(() => !username.value.trim() || !password.value.trim())

/** 仅允许站内相对路径 redirect（防 // 外部跳转），否则回首页。 */
function redirectTarget(): string {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  // 自指认证页（/login、/register）会成功后又被送回认证页；反斜杠形 /\evil 浏览器按站外解析，一并回首页。
  const pathOnly = raw.split(/[?#]/)[0]
  const ok = raw.startsWith('/') && !raw.startsWith('//') && !raw.includes('\\')
    && pathOnly !== '/login' && pathOnly !== '/register'
  return ok ? raw : '/'
}
const hasRedirect = computed(() => redirectTarget() !== '/')
/** 带 redirect 进来时明示登录后回哪，不让用户猜刚才的页面还在不在。 */
const subheading = computed(() =>
  redirectTarget() === '/cart'
    ? '登录后将回到购物车继续结算，刚才选的书还在。'
    : hasRedirect.value
      ? '登录后将返回刚才的页面。'
      : '登录后即可提交订单、查看订单明细与到货提醒。',
)
/** 去注册时带上 redirect，注册成功同样回原页，不在半路丢掉去向。 */
const registerTo = computed(() =>
  hasRedirect.value ? { path: '/register', query: { redirect: redirectTarget() } } : '/register',
)
/** 校验失败汇总（sr-only 播报处数，焦点仍落首错字段）。 */
const errorSummary = ref('')

// 认证请求在飞时不许离开本页：跳走后成功会被 replace 拽回、失败错误贴已卸载页面无声消失。
// 成功路径 loading 先落定再 replace，不受此守卫影响。
onBeforeRouteLeave(() => !auth.loading)

// 已登录（含 localStorage 有 token、user 恢复中）访问 /login 直接回 redirect 或首页。
watch(
  () => auth.isAuthenticated,
  (loggedIn) => {
    if (loggedIn) router.replace(redirectTarget())
  },
  { immediate: true },
)

// 用户开始修正后旧汇总即失效，不留在 DOM 里被读屏重复播报
watch([username, password], () => { errorSummary.value = '' })

function validate(): boolean {
  const errors: typeof fieldErrors.value = {}
  if (!username.value.trim()) errors.username = '请输入用户名'
  // 全空格密码后端 @NotBlank 必拒，前端先拦贴字段，不发请求（密码本身不 trim，含内容按原文提交）
  if (!password.value.trim()) errors.password = '请输入密码'
  fieldErrors.value = errors
  return Object.keys(errors).length === 0
}

async function focusFirstError() {
  await nextTick()
  const first = fieldErrors.value.username ? 'username' : 'password'
  document.getElementById(first)?.focus()
}

async function submit() {
  if (auth.loading) return // 防重复提交；按钮 loading 期间同步禁用且不移位
  serverError.value = ''
  formError.value = ''
  errorSummary.value = ''
  if (!validate()) {
    errorSummary.value = `有 ${Object.keys(fieldErrors.value).length} 处需要修正，已定位到第一处`
    await focusFirstError()
    return
  }
  try {
    await auth.login(username.value.trim(), password.value)
    toast.show('欢迎回来')
    router.replace(redirectTarget())
  } catch (e) {
    const message = e instanceof Error ? e.message : '登录失败，请稍后重试'
    showPassword.value = false // 失败后回到隐藏，保留的密码不继续明文展示
    if (message === '用户名或密码不正确') {
      // 只有凭据错误贴密码字段：保留用户名、只清密码，改完直接重提
      serverError.value = message
      password.value = ''
      await nextTick()
      document.getElementById('password')?.focus()
    } else {
      // 锁定/限流/网络等非凭据错误：密码可能本来是对的，不清不误标，表单级明示并聚焦
      formError.value = message
      await nextTick()
      document.getElementById('login-form-error')?.focus()
    }
  }
}

async function fillDemo() {
  if (auth.loading) return // 提交中不许整份换掉正在提交的凭据
  username.value = 'demo'
  password.value = 'demo123456'
  showPassword.value = false // 演示密码也不明文展示
  capsLock.value = false
  errorSummary.value = ''
  fieldErrors.value = {}
  serverError.value = ''
  formError.value = ''
  // 填完焦点落提交钮，回车即可登录，不用再找按钮
  await nextTick()
  document.querySelector<HTMLButtonElement>('.auth-submit')?.focus()
}
</script>

<template>
  <AuthShell heading="登录纸间" :subheading="subheading" :variant="1">
    <form novalidate aria-labelledby="auth-heading" aria-describedby="auth-subheading" :aria-busy="auth.loading" @submit.prevent="submit">
      <p v-if="errorSummary" class="sr-only" role="status">{{ errorSummary }}</p>
      <div class="space-y-5">
        <div class="auth-field">
          <label for="username">用户名</label>
          <input
            id="username"
            name="username"
            v-model="username"
            class="auth-input"
            :disabled="auth.loading"
            placeholder="请输入用户名"
            autocomplete="username"
            aria-required="true"
            enterkeyhint="next"
            maxlength="40"
            autocapitalize="none"
            autocorrect="off"
            spellcheck="false"
            :aria-invalid="!!fieldErrors.username"
            :aria-describedby="fieldErrors.username ? 'username-error' : undefined"
            @input="fieldErrors.username = undefined; serverError = ''; formError = ''"
            @blur="username = username.trim()"
          />
          <p v-if="fieldErrors.username" id="username-error" class="auth-error" role="alert">
            <span aria-hidden="true">!</span>{{ fieldErrors.username }}
          </p>
        </div>

        <div class="auth-field">
          <div class="flex items-baseline justify-between">
            <label for="password">密码</label>
            <span class="text-xs text-muted">忘记密码请联系店主重置</span>
          </div>
          <div class="relative">
            <input
              id="password"
              name="password"
              v-model="password"
              :type="showPassword ? 'text' : 'password'"
              class="auth-input pr-12"
              :disabled="auth.loading"
              placeholder="请输入密码"
              autocomplete="current-password"
              aria-required="true"
              enterkeyhint="done"
              maxlength="100"
              :aria-invalid="!!(fieldErrors.password || serverError)"
              :aria-describedby="passwordDescribedBy"
              @keydown="trackCapsLock"
              @keyup="trackCapsLock"
              @blur="capsLock = false"
              @input="fieldErrors.password = undefined; serverError = ''; formError = ''"
            />
            <button
              type="button"
              class="auth-eye"
              :disabled="auth.loading"
              :aria-label="showPassword ? '隐藏密码' : '显示密码'"
              :aria-pressed="showPassword"
              aria-controls="password"
              @click="showPassword = !showPassword"
            >
              <svg v-if="!showPassword" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>
              <svg v-else width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9.9 4.24A9.12 9.12 0 0 1 12 4c6.5 0 10 8 10 8a13.16 13.16 0 0 1-1.67 2.68"/><path d="M6.61 6.61A13.526 13.526 0 0 0 2 12s3.5 8 10 8a9.74 9.74 0 0 0 5.39-1.61"/><line x1="2" x2="22" y1="2" y2="22"/><path d="M9.88 9.88a3 3 0 1 0 4.24 4.24"/></svg>
            </button>
          </div>
          <p v-if="capsLock" id="password-caps" class="mt-2 text-xs text-muted" role="status">大写锁定已开启，密码区分大小写</p>
          <p v-if="fieldErrors.password" id="password-error" class="auth-error" role="alert">
            <span aria-hidden="true">!</span>{{ fieldErrors.password }}
          </p>
          <p v-else-if="serverError" id="login-error" class="auth-error" role="alert">
            <span aria-hidden="true">!</span>{{ serverError }}
          </p>
        </div>
      </div>

      <p v-if="formError" id="login-form-error" class="auth-error mt-5 outline-none" role="alert" tabindex="-1">
        <span aria-hidden="true">!</span>{{ formError }}
      </p>

      <button
        type="submit"
        :disabled="auth.loading"
        class="auth-submit mt-7"
        :aria-describedby="formError ? 'login-form-error' : undefined"
        :class="{ 'is-incomplete': incomplete && !auth.loading }"
        :aria-busy="auth.loading"
      >
        <span v-if="auth.loading" class="auth-spinner" aria-hidden="true"></span>
        {{ auth.loading ? '登录中…' : '登录' }}
      </button>

      <div class="mt-5 flex items-center justify-between text-[13px]">
        <button type="button" class="rounded text-muted underline decoration-line underline-offset-4 outline-none transition hover:text-ink hover:decoration-ink focus-visible:ring-2 focus-visible:ring-accent-muted/50 disabled:cursor-not-allowed disabled:opacity-50" :disabled="auth.loading" @click="fillDemo">
          填入演示账号 demo
        </button>
        <RouterLink :to="registerTo" class="rounded font-medium text-ink underline decoration-line underline-offset-4 outline-none transition hover:decoration-ink focus-visible:ring-2 focus-visible:ring-accent-muted/50" :class="{ 'pointer-events-none opacity-50': auth.loading }" :aria-disabled="auth.loading || undefined" :tabindex="auth.loading ? -1 : undefined" @click="auth.loading && $event.preventDefault()">
          还没有账号？注册
        </RouterLink>
      </div>
    </form>
  </AuthShell>
</template>
