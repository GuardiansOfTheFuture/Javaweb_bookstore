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
const showPassword = ref(false)
/** 大写锁定开启时贴字段提示（密码区分大小写）。 */
const capsLock = ref(false)
function trackCapsLock(e: KeyboardEvent) { capsLock.value = !!e.getModifierState?.('CapsLock') }
/** 无法归属到单个字段的服务端错误（限流/网络等），贴在提交按钮上方。 */
const serverError = ref('')
const form = ref({
  username: '',
  password: '',
  phone: '',
  cellphone: '',
  email: '',
  address: '',
})
type Field = keyof typeof form.value
const fieldErrors = ref<Partial<Record<Field, string>>>({})
const fieldOrder: Field[] = ['username', 'password', 'cellphone', 'email', 'phone', 'address']

/** 仅允许站内相对路径 redirect（防 // 外部跳转），否则回首页；与登录页同口径。 */
function redirectTarget(): string {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  // 自指认证页（/login、/register）会成功后又被送回认证页；反斜杠形 /\evil 浏览器按站外解析，一并回首页。
  const pathOnly = raw.split(/[?#]/)[0]
  const ok = raw.startsWith('/') && !raw.startsWith('//') && !raw.includes('\\')
    && pathOnly !== '/login' && pathOnly !== '/register'
  return ok ? raw : '/'
}
const hasRedirect = computed(() => redirectTarget() !== '/')
const subheading = computed(() =>
  redirectTarget() === '/cart'
    ? '注册后将回到购物车继续结算，刚才选的书还在。'
    : hasRedirect.value
      ? '注册后将返回刚才的页面。收货地址下单时还会让你确认。'
      : '填写基本信息，开始你的阅读清单。收货地址下单时还会让你确认。',
)
/** 回登录时带上 redirect，不在登录/注册之间来回丢去向。 */
const loginTo = computed(() =>
  hasRedirect.value ? { path: '/login', query: { redirect: redirectTarget() } } : '/login',
)
/** 校验失败汇总（sr-only 播报处数，焦点仍落首错字段）。 */
const errorSummary = ref('')

// 认证请求在飞时不许离开本页：跳走后成功会被 replace 拽回、失败错误贴已卸载页面无声消失。
// 成功路径 loading 先落定再 replace，不受此守卫影响。
onBeforeRouteLeave(() => !auth.loading)

const passwordDescribedBy = computed(() =>
  ['password-hint', fieldErrors.value.password ? 'password-error' : '', capsLock.value ? 'password-caps' : '']
    .filter(Boolean).join(' '),
)

/** 失焦即校验（仅非空字段，未填不提前报错）；粘贴带入的空格/连字符先清理再校验。 */
function onBlurField(field: Field) {
  if (field === 'cellphone') form.value.cellphone = form.value.cellphone.replace(/[\s-]/g, '')
  else if (field !== 'password') form.value[field] = form.value[field].trim()
  if (!form.value[field].trim()) return
  fieldErrors.value = { ...fieldErrors.value, [field]: validateField(field) }
}
const incomplete = computed(() => Object.values(form.value).some((v) => !v.trim()))

// 真实输入才清旧汇总与服务端错误：失焦 trim/清理等程序化改值不许误清，用户没修正错误不能自己消失。
function onInput(field: Field) {
  if (field === 'cellphone') form.value.cellphone = form.value.cellphone.replace(/[\s-]/g, '')
  fieldErrors.value[field] = undefined
  errorSummary.value = ''
  serverError.value = ''
}

// 已登录访问 /register 直接回 redirect 或首页（与登录页同口径），不静默注册新账号切换会话。
watch(
  () => auth.isAuthenticated,
  (loggedIn) => {
    if (loggedIn) router.replace(redirectTarget())
  },
  { immediate: true },
)

function validateField(field: Field): string | undefined {
  const v = form.value[field].trim()
  switch (field) {
    case 'username':
      if (!v) return '请输入用户名'
      if (v.length < 2 || v.length > 40) return '用户名需为 2-40 个字符'
      return undefined
    case 'password':
      // 全空格密码后端 @NotBlank 必拒，前端先拦贴字段（密码本身不 trim，长度按原文计）
      if (!form.value.password.trim()) return '请输入密码'
      if (form.value.password.length < 6) return '密码至少 6 位'
      if (form.value.password.length > 100) return '密码不能超过 100 位'
      return undefined
    case 'cellphone':
      if (!v) return '请输入手机号'
      if (!/^1[3-9]\d{9}$/.test(v)) return '手机号格式不正确，请输入 11 位手机号'
      return undefined
    case 'email':
      if (!v) return '请输入邮箱'
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v)) return '邮箱格式不正确，例如 name@example.com'
      if (v.length > 40) return '邮箱不能超过 40 个字符'
      return undefined
    case 'phone':
      if (!v) return '请输入联系电话'
      if (v.length > 40) return '联系电话不能超过 40 个字符'
      return undefined
    case 'address':
      if (!v) return '请输入收货地址'
      if (v.length > 255) return '收货地址不能超过 255 个字符'
      return undefined
  }
}

function validate(): boolean {
  const errors: Partial<Record<Field, string>> = {}
  for (const f of fieldOrder) {
    const msg = validateField(f)
    if (msg) errors[f] = msg
  }
  fieldErrors.value = errors
  return Object.keys(errors).length === 0
}

async function focusFirstError() {
  await nextTick()
  const first = fieldOrder.find((f) => fieldErrors.value[f])
  if (first) document.getElementById(first)?.focus()
}

async function submit() {
  if (auth.loading) return // 防重复提交；按钮 loading 期间同步禁用且不移位
  serverError.value = ''
  errorSummary.value = ''
  if (!validate()) {
    errorSummary.value = `有 ${Object.keys(fieldErrors.value).length} 处需要修正，已定位到第一处`
    await focusFirstError()
    return
  }
  try {
    await auth.register({
      username: form.value.username.trim(),
      password: form.value.password,
      phone: form.value.phone.trim(),
      cellphone: form.value.cellphone.trim(),
      email: form.value.email.trim(),
      address: form.value.address.trim(),
    })
    toast.show('注册成功，欢迎来到纸间')
    router.replace(redirectTarget())
  } catch (e) {
    showPassword.value = false // 失败后回到隐藏，保留的密码不继续明文展示
    const message = e instanceof Error ? e.message : '注册失败，请稍后重试'
    // 能归属字段的服务端错误贴回字段（用户名已被注册/邮箱格式/手机号等），其余贴按钮上方；输入全部保留。
    // 顺序注意：「联系电话」先于「手机号」判，避免电话文案误贴手机号字段。
    const attributed: Field | undefined =
      message.includes('用户名') ? 'username'
      : message.includes('联系电话') ? 'phone'
      : message.includes('手机号') ? 'cellphone'
      : message.includes('邮箱') ? 'email'
      : message.includes('收货地址') ? 'address'
      : message.includes('密码') ? 'password'
      : undefined
    if (attributed) {
      fieldErrors.value = { ...fieldErrors.value, [attributed]: message }
      await focusFirstError()
    } else {
      serverError.value = message
      await nextTick()
      document.getElementById('register-error')?.focus()
    }
  }
}
</script>

<template>
  <AuthShell heading="创建账号" :subheading="subheading" :variant="2">
    <form novalidate aria-labelledby="auth-heading" aria-describedby="auth-subheading" :aria-busy="auth.loading" @submit.prevent="submit">
      <p v-if="errorSummary" class="sr-only" role="status">{{ errorSummary }}</p>
      <!-- 第一组：账号 -->
      <fieldset :disabled="auth.loading">
        <legend class="text-[13px] font-semibold text-ink">账号</legend>
        <div class="mt-3.5 grid grid-cols-1 gap-5 sm:grid-cols-2">
          <div class="auth-field">
            <label for="username">用户名</label>
            <input
              id="username"
              name="username"
              v-model="form.username"
              class="auth-input"
              placeholder="2-40 个字符"
              autocomplete="username"
              aria-required="true"
              enterkeyhint="next"
              minlength="2"
              autocapitalize="none"
              autocorrect="off"
              spellcheck="false"
              maxlength="40"
              :aria-invalid="!!fieldErrors.username"
              :aria-describedby="fieldErrors.username ? 'username-error' : undefined"
              @input="onInput('username')"
              @blur="onBlurField('username')"
            />
            <p v-if="fieldErrors.username" id="username-error" class="auth-error" role="alert">
              <span aria-hidden="true">!</span>{{ fieldErrors.username }}
            </p>
          </div>
          <div class="auth-field">
            <label for="password">密码</label>
            <div class="relative">
              <input
                id="password"
                name="password"
                v-model="form.password"
                :type="showPassword ? 'text' : 'password'"
                class="auth-input pr-12"
                placeholder="至少 6 位"
                autocomplete="new-password"
                aria-required="true"
                enterkeyhint="next"
                minlength="6"
                maxlength="100"
                :aria-invalid="!!fieldErrors.password"
                :aria-describedby="passwordDescribedBy"
                @keydown="trackCapsLock"
                @keyup="trackCapsLock"
                @blur="capsLock = false; onBlurField('password')"
                @input="onInput('password')"
              />
              <button
                type="button"
                class="auth-eye"
                :aria-label="showPassword ? '隐藏密码' : '显示密码'"
                :aria-pressed="showPassword"
              aria-controls="password"
                @click="showPassword = !showPassword"
              >
                <svg v-if="!showPassword" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>
                <svg v-else width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9.9 4.24A9.12 9.12 0 0 1 12 4c6.5 0 10 8 10 8a13.16 13.16 0 0 1-1.67 2.68"/><path d="M6.61 6.61A13.526 13.526 0 0 0 2 12s3.5 8 10 8a9.74 9.74 0 0 0 5.39-1.61"/><line x1="2" x2="22" y1="2" y2="22"/><path d="M9.88 9.88a3 3 0 1 0 4.24 4.24"/></svg>
              </button>
            </div>
            <p id="password-hint" class="mt-2 text-xs text-muted">密码至少 6 位</p>
            <p v-if="capsLock" id="password-caps" class="mt-2 text-xs text-muted" role="status">大写锁定已开启，密码区分大小写</p>
            <p v-if="fieldErrors.password" id="password-error" class="auth-error" role="alert">
              <span aria-hidden="true">!</span>{{ fieldErrors.password }}
            </p>
          </div>
        </div>
      </fieldset>

      <!-- 第二组：联系与收货（留白分区，不套卡不加分割线） -->
      <fieldset class="mt-6" :disabled="auth.loading">
        <legend class="text-[13px] font-semibold text-ink">联系与收货</legend>
        <div class="mt-3.5 grid grid-cols-1 gap-5 sm:grid-cols-2">
          <div class="auth-field">
            <label for="cellphone">手机号</label>
            <input
              id="cellphone"
              name="cellphone"
              v-model="form.cellphone"
              class="auth-input tabular-nums"
              placeholder="11 位手机号"
              autocomplete="tel"
              aria-required="true"
              enterkeyhint="next"
              inputmode="tel"
              maxlength="15"
              :aria-invalid="!!fieldErrors.cellphone"
              :aria-describedby="fieldErrors.cellphone ? 'cellphone-error' : undefined"
              @input="onInput('cellphone')"
              @blur="onBlurField('cellphone')"
            />
            <p v-if="fieldErrors.cellphone" id="cellphone-error" class="auth-error" role="alert">
              <span aria-hidden="true">!</span>{{ fieldErrors.cellphone }}
            </p>
          </div>
          <div class="auth-field">
            <label for="email">邮箱</label>
            <input
              id="email"
              name="email"
              v-model="form.email"
              type="email"
              class="auth-input"
              placeholder="name@example.com"
              autocomplete="email"
              aria-required="true"
              enterkeyhint="next"
              autocapitalize="none"
              autocorrect="off"
              spellcheck="false"
              maxlength="40"
              :aria-invalid="!!fieldErrors.email"
              :aria-describedby="fieldErrors.email ? 'email-error' : undefined"
              @input="onInput('email')"
              @blur="onBlurField('email')"
            />
            <p v-if="fieldErrors.email" id="email-error" class="auth-error" role="alert">
              <span aria-hidden="true">!</span>{{ fieldErrors.email }}
            </p>
          </div>
          <div class="auth-field">
            <label for="phone">联系电话</label>
            <input
              id="phone"
              name="phone"
              v-model="form.phone"
              class="auth-input tabular-nums"
              placeholder="例如 010-00000000"
              autocomplete="tel"
              aria-required="true"
              enterkeyhint="next"
              inputmode="tel"
              maxlength="40"
              :aria-invalid="!!fieldErrors.phone"
              :aria-describedby="fieldErrors.phone ? 'phone-error' : undefined"
              @input="onInput('phone')"
              @blur="onBlurField('phone')"
            />
            <p v-if="fieldErrors.phone" id="phone-error" class="auth-error" role="alert">
              <span aria-hidden="true">!</span>{{ fieldErrors.phone }}
            </p>
          </div>
          <div class="auth-field">
            <div class="flex items-baseline justify-between">
              <label for="address">收货地址</label>
              <span class="text-xs tabular-nums text-muted">{{ form.address.length }}/255</span>
            </div>
            <input
              id="address"
              name="address"
              v-model="form.address"
              class="auth-input"
              placeholder="请输入收货地址"
              autocomplete="street-address"
              aria-required="true"
              enterkeyhint="done"
              maxlength="255"
              :aria-invalid="!!fieldErrors.address"
              :aria-describedby="fieldErrors.address ? 'address-error' : undefined"
              @input="onInput('address')"
              @blur="onBlurField('address')"
            />
            <p v-if="fieldErrors.address" id="address-error" class="auth-error" role="alert">
              <span aria-hidden="true">!</span>{{ fieldErrors.address }}
            </p>
          </div>
        </div>
      </fieldset>

      <p v-if="serverError" id="register-error" class="auth-error mt-5 outline-none" role="alert" tabindex="-1">
        <span aria-hidden="true">!</span>{{ serverError }}
      </p>

      <button
        type="submit"
        :disabled="auth.loading"
        class="auth-submit mt-7"
        :class="{ 'is-incomplete': incomplete && !auth.loading }"
        :aria-busy="auth.loading"
        :aria-describedby="serverError ? 'register-error' : undefined"
      >
        <span v-if="auth.loading" class="auth-spinner" aria-hidden="true"></span>
        {{ auth.loading ? '注册中…' : '注册并登录' }}
      </button>

      <p class="mt-5 text-[13px] text-muted">
        已有账号？
        <RouterLink :to="loginTo" class="rounded font-medium text-ink underline decoration-line underline-offset-4 outline-none transition hover:decoration-ink focus-visible:ring-2 focus-visible:ring-accent-muted/50" :class="{ 'pointer-events-none opacity-50': auth.loading }" :aria-disabled="auth.loading || undefined" :tabindex="auth.loading ? -1 : undefined" @click="auth.loading && $event.preventDefault()">
          去登录
        </RouterLink>
      </p>
    </form>
  </AuthShell>
</template>
