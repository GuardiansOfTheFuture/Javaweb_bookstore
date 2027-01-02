<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, formatDateTime, parseBookstoreDate } from '@/api/client'
import type { MyReview, ProfilePayload, StockAlertSubscription, User } from '@/api/types'
import BookCover from '@/components/BookCover.vue'
import PaginationBar from '@/components/PaginationBar.vue'
import StockBadge from '@/components/StockBadge.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()

const loading = ref(true)
const profileLoaded = ref(false)
const loadProfileError = ref('')
const username = ref('')
const profile = ref<ProfilePayload>({ phone: '', cellphone: '', email: '', address: '' })
const profileError = ref('')
const profileSuccess = ref('')
const savingProfile = ref(false)

const passwordForm = ref({ currentPassword: '', newPassword: '', confirmPassword: '' })
const passwordError = ref('')
const passwordSuccess = ref('')
const changingPassword = ref(false)

const ALERTS_PAGE_SIZE = 12

const alertsLoading = ref(true)
const alertsLoadedOnce = ref(false)
const stockAlerts = ref<StockAlertSubscription[]>([])
const alertsError = ref('')
const alertsPage = ref(1)
const alertsTotalElements = ref(0)
const alertsTotalPages = ref(0)
const alertsKeywordInput = ref('')
const alertsAppliedQ = ref('')
const removingBookId = ref<string | null>(null)

let alertsRequestSeq = 0

/**
 * 到货提醒是个人中心内的一个区块，搜索/页码同步 URL query 时用 alertQ/alertPage 专名，
 * 避免与整页其它参数混淆；模式与收藏页一致（默认值省略、非法页码兜底第 1 页）。
 */
function parseAlertsQuery() {
  const q = typeof route.query.alertQ === 'string' ? route.query.alertQ.trim() : ''
  const rawPage = typeof route.query.alertPage === 'string'
    ? Number.parseInt(route.query.alertPage, 10)
    : NaN
  return { q, page: Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1 }
}

function applyAlertsQueryToState() {
  const parsed = parseAlertsQuery()
  alertsAppliedQ.value = parsed.q
  alertsKeywordInput.value = parsed.q
  alertsPage.value = parsed.page
}

function syncAlertsQuery() {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (key !== 'alertQ' && key !== 'alertPage' && typeof value === 'string') query[key] = value
  }
  if (alertsAppliedQ.value) query.alertQ = alertsAppliedQ.value
  if (alertsPage.value > 1) query.alertPage = String(alertsPage.value)
  void router.replace({ path: route.path, query })
}

async function loadStockAlerts() {
  if (!auth.isAuthenticated) return
  const seq = ++alertsRequestSeq
  alertsLoading.value = true
  try {
    const res = await api.stockAlertSubscriptions(alertsPage.value, ALERTS_PAGE_SIZE, alertsAppliedQ.value)
    if (seq !== alertsRequestSeq) return
    // 页码超出总页数（如取消订阅后总数变少）：回退到最后一页重拉，不停在空页
    if (res.totalElements > 0 && res.items.length === 0 && alertsPage.value > res.totalPages) {
      alertsPage.value = Math.max(1, res.totalPages)
      syncAlertsQuery()
      await loadStockAlerts()
      return
    }
    stockAlerts.value = res.items
    alertsTotalElements.value = res.totalElements
    alertsTotalPages.value = res.totalPages
    alertsLoadedOnce.value = true
    alertsError.value = ''
  } catch (e) {
    if (seq !== alertsRequestSeq) return
    // 失败保留旧列表不白屏，只人话报错（首次失败走区块内错误态 + 重试）
    alertsError.value = e instanceof Error ? e.message : '到货提醒加载失败，请稍后重试'
  } finally {
    if (seq === alertsRequestSeq) alertsLoading.value = false
  }
}

/** 显式触发搜索（回车/点按钮，与收藏页口径一致，不做逐键请求）：回第 1 页。 */
function submitAlertsSearch() {
  if (alertsLoading.value) return
  alertsAppliedQ.value = alertsKeywordInput.value.trim()
  alertsPage.value = 1
  syncAlertsQuery()
  void loadStockAlerts()
}

function clearAlertsSearch() {
  if (alertsLoading.value) return
  alertsKeywordInput.value = ''
  if (!alertsAppliedQ.value) return
  alertsAppliedQ.value = ''
  alertsPage.value = 1
  syncAlertsQuery()
  void loadStockAlerts()
}

function goAlertsPage(target: number) {
  if (alertsLoading.value || target < 1 || target > alertsTotalPages.value || target === alertsPage.value) return
  alertsPage.value = target
  syncAlertsQuery()
  void loadStockAlerts()
}

const showAlertsEmptyNoSubscriptions = computed(
  () => alertsLoadedOnce.value && alertsTotalElements.value === 0 && !alertsAppliedQ.value,
)
const showAlertsEmptyNoMatch = computed(
  () => alertsLoadedOnce.value && alertsTotalElements.value === 0 && alertsAppliedQ.value !== '',
)

async function cancelStockAlert(item: StockAlertSubscription) {
  if (removingBookId.value) return
  removingBookId.value = item.bookId
  try {
    await api.unsubscribeStockAlert(item.bookId)
    toast.show('已取消到货提醒')
    // 刷新当前页（页被取消空时 loadStockAlerts 自动退一页）
    await loadStockAlerts()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '取消到货提醒失败，请稍后重试', 'error')
  } finally {
    removingBookId.value = null
  }
}

function formatAlertTime(value: string | null | undefined): string {
  return parseBookstoreDate(value) ? formatDateTime(value) : ''
}


const REVIEWS_PAGE_SIZE = 12

const reviewsLoading = ref(true)
const reviewsLoadedOnce = ref(false)
const myReviews = ref<MyReview[]>([])
const reviewsError = ref('')
const reviewsPage = ref(1)
const reviewsTotalElements = ref(0)
const reviewsTotalPages = ref(0)
const reviewsKeywordInput = ref('')
const reviewsAppliedQ = ref('')
const deletingBookId = ref<string | null>(null)

let reviewsRequestSeq = 0

/**
 * 我的评价同为个人中心内的区块，搜索/页码同步 URL query 时用 reviewQ/reviewPage 专名，
 * 与到货提醒的 alertQ/alertPage 互不干扰（各自 sync 时保留对方参数）。
 */
function parseReviewsQuery() {
  const q = typeof route.query.reviewQ === 'string' ? route.query.reviewQ.trim() : ''
  const rawPage = typeof route.query.reviewPage === 'string'
    ? Number.parseInt(route.query.reviewPage, 10)
    : NaN
  return { q, page: Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1 }
}

function applyReviewsQueryToState() {
  const parsed = parseReviewsQuery()
  reviewsAppliedQ.value = parsed.q
  reviewsKeywordInput.value = parsed.q
  reviewsPage.value = parsed.page
}

function syncReviewsQuery() {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (key !== 'reviewQ' && key !== 'reviewPage' && typeof value === 'string') query[key] = value
  }
  if (reviewsAppliedQ.value) query.reviewQ = reviewsAppliedQ.value
  if (reviewsPage.value > 1) query.reviewPage = String(reviewsPage.value)
  void router.replace({ path: route.path, query })
}

async function loadMyReviews() {
  if (!auth.isAuthenticated) return
  const seq = ++reviewsRequestSeq
  reviewsLoading.value = true
  try {
    const res = await api.myReviews(reviewsPage.value, REVIEWS_PAGE_SIZE, reviewsAppliedQ.value)
    if (seq !== reviewsRequestSeq) return
    // 页码超出总页数（如删除评价后总数变少）：回退到最后一页重拉，不停在空页
    if (res.totalElements > 0 && res.items.length === 0 && reviewsPage.value > res.totalPages) {
      reviewsPage.value = Math.max(1, res.totalPages)
      syncReviewsQuery()
      await loadMyReviews()
      return
    }
    myReviews.value = res.items
    reviewsTotalElements.value = res.totalElements
    reviewsTotalPages.value = res.totalPages
    reviewsLoadedOnce.value = true
    reviewsError.value = ''
  } catch (e) {
    if (seq !== reviewsRequestSeq) return
    // 失败保留旧列表不白屏，只人话报错（首次失败走区块内错误态 + 重试）
    reviewsError.value = e instanceof Error ? e.message : '我的评价加载失败，请稍后重试'
  } finally {
    if (seq === reviewsRequestSeq) reviewsLoading.value = false
  }
}

/** 显式触发搜索（回车/点按钮，与到货提醒口径一致，不做逐键请求）：回第 1 页。 */
function submitReviewsSearch() {
  if (reviewsLoading.value) return
  reviewsAppliedQ.value = reviewsKeywordInput.value.trim()
  reviewsPage.value = 1
  syncReviewsQuery()
  void loadMyReviews()
}

function clearReviewsSearch() {
  if (reviewsLoading.value) return
  reviewsKeywordInput.value = ''
  if (!reviewsAppliedQ.value) return
  reviewsAppliedQ.value = ''
  reviewsPage.value = 1
  syncReviewsQuery()
  void loadMyReviews()
}

function goReviewsPage(target: number) {
  if (reviewsLoading.value || target < 1 || target > reviewsTotalPages.value || target === reviewsPage.value) return
  reviewsPage.value = target
  syncReviewsQuery()
  void loadMyReviews()
}

const showReviewsEmptyNone = computed(
  () => reviewsLoadedOnce.value && reviewsTotalElements.value === 0 && !reviewsAppliedQ.value,
)
const showReviewsEmptyNoMatch = computed(
  () => reviewsLoadedOnce.value && reviewsTotalElements.value === 0 && reviewsAppliedQ.value !== '',
)

async function deleteMyReview(item: MyReview) {
  if (deletingBookId.value) return
  deletingBookId.value = item.bookId
  try {
    await api.deleteMyReview(item.bookId)
    toast.show('已删除我的评价')
    // 刷新当前页（页被删空时 loadMyReviews 自动退一页）
    await loadMyReviews()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '删除评价失败，请稍后重试', 'error')
  } finally {
    deletingBookId.value = null
  }
}

async function load() {
  loading.value = true
  loadProfileError.value = ''
  try {
    const user: User = await api.profile()
    username.value = user.username
    profile.value = {
      phone: user.phone,
      cellphone: user.cellphone,
      email: user.email,
      address: user.address,
    }
    auth.setUser(user)
    profileLoaded.value = true
  } catch (e) {
    // 加载失败单独记：上方常驻提示+重试，未成功加载前资料表单冻结不可保存（不与保存错误混杂）
    loadProfileError.value = e instanceof Error ? e.message : '资料加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
  if (savingProfile.value) return
  profileError.value = ''
  profileSuccess.value = ''
  savingProfile.value = true
  try {
    const updated = await api.updateProfile({ ...profile.value })
    username.value = updated.username
    profile.value = {
      phone: updated.phone,
      cellphone: updated.cellphone,
      email: updated.email,
      address: updated.address,
    }
    auth.setUser(updated)
    profileSuccess.value = '资料已保存，下次下单会使用新的收货信息。'
    toast.show('资料已保存')
  } catch (e) {
    profileError.value = e instanceof Error ? e.message : '资料保存失败，请稍后重试'
    toast.show(profileError.value, 'error')
  } finally {
    savingProfile.value = false
  }
}

async function changePassword() {
  if (changingPassword.value) return
  passwordError.value = ''
  passwordSuccess.value = ''
  if (passwordForm.value.newPassword !== passwordForm.value.confirmPassword) {
    passwordError.value = '两次输入的新密码不一致，请重新输入'
    return
  }
  if (passwordForm.value.newPassword.length < 6 || passwordForm.value.newPassword.length > 100) {
    passwordError.value = '新密码长度需为 6-100 个字符'
    return
  }
  changingPassword.value = true
  try {
    await api.changePassword({
      currentPassword: passwordForm.value.currentPassword,
      newPassword: passwordForm.value.newPassword,
    })
    passwordForm.value = { currentPassword: '', newPassword: '', confirmPassword: '' }
    passwordSuccess.value = '密码修改成功，其他设备的登录已失效，当前设备保持登录。'
    toast.show('密码修改成功')
  } catch (e) {
    passwordError.value = e instanceof Error ? e.message : '密码修改失败，请稍后重试'
    toast.show(passwordError.value, 'error')
  } finally {
    changingPassword.value = false
  }
}

onMounted(async () => {
  applyAlertsQueryToState()
  applyReviewsQueryToState()
  // 先等会话恢复完成再决定是否拉取资料，避免刷新时带着过期 token 请求后闪错误条。
  await auth.ensureSession()
  if (auth.isAuthenticated) await Promise.all([load(), loadStockAlerts(), loadMyReviews()])
})

// 会话过期或 401 被清除时回到登录页，并带上返回地址；重新登录/换号后重拉到货提醒。
watch(() => auth.token, (token) => {
  if (!token) {
    stockAlerts.value = []
    alertsLoadedOnce.value = false
    alertsTotalElements.value = 0
    alertsTotalPages.value = 0
    myReviews.value = []
    reviewsLoadedOnce.value = false
    reviewsTotalElements.value = 0
    reviewsTotalPages.value = 0
    router.replace({ name: 'login', query: { redirect: '/account' } })
  } else {
    void loadStockAlerts()
    void loadMyReviews()
  }
})

// 浏览器前进/后退等外部 query 变化时同步到货提醒/我的评价状态重拉；与当前状态一致（自家 sync 触发）则跳过防循环
watch(
  () => route.query,
  () => {
    if (route.path !== '/account') return
    const parsed = parseAlertsQuery()
    if (parsed.q !== alertsAppliedQ.value || parsed.page !== alertsPage.value) {
      applyAlertsQueryToState()
      void loadStockAlerts()
    }
    const parsedReviews = parseReviewsQuery()
    if (parsedReviews.q !== reviewsAppliedQ.value || parsedReviews.page !== reviewsPage.value) {
      applyReviewsQueryToState()
      void loadMyReviews()
    }
  },
)
</script>

<template>
  <div class="reading-container">
    <div class="mb-8">
      <h1 class="text-xl font-semibold mt-1">个人中心</h1>
      <p class="text-sm text-muted mt-2">查看并修改本人资料，或在登录后自助修改密码。</p>
    </div>

    <div v-if="loading" class="grid grid-cols-1 lg:grid-cols-2 gap-6">
      <div v-for="n in 2" :key="n" class="skeleton h-96 rounded-2xl"></div>
    </div>

    <p v-if="!loading && loadProfileError" role="status" class="mb-5 text-xs text-muted leading-relaxed">
      账号资料加载失败（{{ loadProfileError }}），资料表单已暂停编辑，加载成功后可继续修改。
      <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" @click="load">重新加载</button>
    </p>

    <div v-if="!loading" class="grid grid-cols-1 lg:grid-cols-2 gap-6 items-start">
      <!-- 本人资料 -->
      <form class="card-surface p-6 sm:p-8 space-y-5" aria-labelledby="account-profile-heading" :aria-busy="savingProfile" @submit.prevent="saveProfile">
        <div>
          <h2 id="account-profile-heading" class="font-display text-xl font-semibold">账号资料</h2>
          <p class="text-xs text-muted mt-1">仅可修改本人信息，服务端以登录会话为准。</p>
        </div>

        <fieldset class="space-y-5 min-w-0" :disabled="savingProfile || !profileLoaded">
        <div>
          <label class="label-text" for="account-username">用户名（不可修改）</label>
          <input id="account-username" name="username" :value="username" disabled autocomplete="username" aria-describedby="account-username-hint" class="input-field opacity-60 cursor-not-allowed" />
          <p id="account-username-hint" class="text-xs text-muted mt-1.5">用户名会写入订单与登录会话，修改会影响订单归属和会话记录，因此保持不变。</p>
        </div>

        <div class="grid grid-cols-1 sm:grid-cols-2 gap-5">
          <div>
            <label class="label-text" for="account-phone">联系电话 *</label>
            <input id="account-phone" name="phone" v-model="profile.phone" type="tel" inputmode="tel" autocomplete="tel" required aria-required="true" maxlength="40" enterkeyhint="next" class="input-field tabular-nums" placeholder="例如 010-00000000" />
          </div>
          <div>
            <label class="label-text" for="account-cellphone">手机号 *</label>
            <input id="account-cellphone" name="cellphone" v-model="profile.cellphone" type="tel" inputmode="tel" autocomplete="tel" required aria-required="true" maxlength="40" enterkeyhint="next" class="input-field tabular-nums" placeholder="请输入手机号" />
          </div>
          <div class="sm:col-span-2">
            <label class="label-text" for="account-email">邮箱 *</label>
            <input id="account-email" name="email" v-model="profile.email" type="email" inputmode="email" autocomplete="email" required aria-required="true" maxlength="40" enterkeyhint="next" class="input-field" placeholder="name@example.com" />
          </div>
          <div class="sm:col-span-2">
            <label class="label-text" for="account-address">收货地址 *（{{ profile.address.length }}/255）</label>
            <input id="account-address" name="address" v-model="profile.address" autocomplete="street-address" required aria-required="true" maxlength="255" enterkeyhint="done" class="input-field" placeholder="请输入收货地址" />
          </div>
        </div>

        <p v-if="profileSuccess" id="account-profile-success" role="status" class="rounded-md bg-accent-soft text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">{{ profileSuccess }}</p>
        <p v-if="profileError" id="account-profile-error" role="alert" class="rounded-md bg-accent-muted/10 text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">{{ profileError }}</p>

        <button type="submit" :disabled="savingProfile" :aria-busy="savingProfile" :aria-describedby="profileError ? 'account-profile-error' : profileSuccess ? 'account-profile-success' : undefined" class="btn-primary w-full !py-3">
          {{ savingProfile ? '保存中…' : '保存资料' }}
        </button>
        </fieldset>
      </form>

      <!-- 修改密码 -->
      <form class="card-surface p-6 sm:p-8 space-y-5" aria-labelledby="account-password-heading" :aria-busy="changingPassword" @submit.prevent="changePassword">
        <div>
          <h2 id="account-password-heading" class="font-display text-xl font-semibold">修改密码</h2>
          <p class="text-xs text-muted mt-1">需要先验证当前密码，新密码至少 6 个字符。</p>
        </div>

        <fieldset class="space-y-5 min-w-0" :disabled="changingPassword">
        <div>
          <label class="label-text" for="current-password">当前密码 *</label>
          <input id="current-password" name="currentPassword" v-model="passwordForm.currentPassword" type="password" required aria-required="true" maxlength="100" enterkeyhint="next" class="input-field" placeholder="请输入当前密码" autocomplete="current-password" />
        </div>
        <div>
          <label class="label-text" for="new-password">新密码 *</label>
          <input id="new-password" name="newPassword" v-model="passwordForm.newPassword" type="password" required aria-required="true" minlength="6" maxlength="100" enterkeyhint="next" aria-describedby="new-password-hint" class="input-field" placeholder="6-100 个字符" autocomplete="new-password" />
          <p id="new-password-hint" class="text-xs text-muted mt-1.5">新密码至少 6 个字符，最多 100 个。</p>
        </div>
        <div>
          <label class="label-text" for="confirm-password">确认新密码 *</label>
          <input id="confirm-password" name="confirmPassword" v-model="passwordForm.confirmPassword" type="password" required aria-required="true" minlength="6" maxlength="100" enterkeyhint="done" class="input-field" placeholder="再输入一次新密码" autocomplete="new-password" />
        </div>

        <p v-if="passwordSuccess" id="account-password-success" role="status" class="rounded-md bg-accent-soft text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">{{ passwordSuccess }}</p>
        <p v-if="passwordError" id="account-password-error" role="alert" class="rounded-md bg-accent-muted/10 text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">{{ passwordError }}</p>

        <button type="submit" :disabled="changingPassword" :aria-busy="changingPassword" :aria-describedby="passwordError ? 'account-password-error' : passwordSuccess ? 'account-password-success' : undefined" class="btn-primary w-full !py-3">
          {{ changingPassword ? '修改中…' : '修改密码' }}
        </button>
        </fieldset>

        <div class="text-xs text-muted space-y-1.5 pt-1 border-t border-line/60">
          <p>改密成功后，除当前设备外的其他登录会话会失效，当前设备保持登录；口令继续以 PBKDF2 哈希存储。</p>
          <p>当前版本没有自助找回密码功能，忘记密码请联系店主重置。</p>
        </div>
      </form>
    </div>

    <!-- 到货提醒：与资料/密码卡同一 card-surface 体系，全宽置于下方 -->
    <section v-if="!loading && auth.isAuthenticated" class="card-surface p-6 sm:p-8 mt-6">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 class="font-display text-xl font-semibold">到货提醒</h2>
          <p class="text-xs text-muted mt-1">订阅的缺货图书补货后会在这里更新为「已通知」，并在「消息通知」中留下到货提醒。</p>
        </div>
        <span v-if="alertsLoadedOnce" class="text-xs text-muted tabular-nums" aria-live="polite">共 {{ alertsTotalElements }} 本</span>
      </div>

      <!-- 关键词搜索：书名/作者，搜索回第 1 页，状态同步 URL query（alertQ/alertPage） -->
      <form class="flex flex-col sm:flex-row gap-2.5 max-w-lg mt-5" role="search" aria-label="搜索到货提醒" @submit.prevent="submitAlertsSearch">
        <label for="stock-alert-search-input" class="sr-only">搜索到货提醒的书名或作者</label>
        <input
          id="stock-alert-search-input"
          name="q"
          v-model="alertsKeywordInput"
          type="search"
          maxlength="100"
          enterkeyhint="search"
          autocomplete="off"
          placeholder="搜索书名或作者…"
          class="input-field flex-1 min-w-0"
        />
        <button type="submit" :disabled="alertsLoading" class="btn-primary !px-6 shrink-0">搜索</button>
        <button
          v-if="alertsKeywordInput || alertsAppliedQ"
          type="button"
          :disabled="alertsLoading"
          class="btn-ghost shrink-0"
          @click="clearAlertsSearch"
        >清除</button>
      </form>

      <p v-if="alertsError && alertsLoadedOnce" class="mt-4 rounded-md bg-accent-muted/10 text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">
        {{ alertsError }}（已保留上次加载的列表）
        <button type="button" class="underline underline-offset-2 ml-1 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" @click="loadStockAlerts">重新加载</button>
      </p>

      <div v-if="alertsLoading && !alertsLoadedOnce" class="mt-5 space-y-3">
        <div v-for="n in 2" :key="n" class="skeleton h-20 rounded-xl"></div>
      </div>

      <div v-else-if="alertsError && !alertsLoadedOnce" class="mt-5 py-5">
        <p class="text-sm text-muted">{{ alertsError }}</p>
        <button type="button" class="btn-ghost mt-4 !px-4 !py-2 text-xs" @click="loadStockAlerts">重新加载</button>
      </div>

      <div v-else-if="showAlertsEmptyNoMatch" class="mt-5 py-5">
        <p class="text-sm font-medium text-ink">没有匹配的到货提醒</p>
        <p class="text-xs text-muted mt-2 leading-relaxed">订阅里没有书名或作者包含「{{ alertsAppliedQ }}」的书，换个关键词试试。</p>
        <button type="button" class="btn-primary mt-5 !py-2 !px-4 text-xs" @click="clearAlertsSearch">清除搜索</button>
      </div>

      <div v-else-if="showAlertsEmptyNoSubscriptions" class="mt-5 py-5">
        <p class="text-sm font-medium text-ink">还没有订阅任何到货提醒</p>
        <p class="text-xs text-muted mt-2 leading-relaxed">遇到暂时缺货的书，在图书详情页购买区点「到货提醒我」，补货后就能在这里和消息通知里看到。</p>
        <RouterLink to="/" class="btn-primary mt-5 !py-2 !px-4 text-xs">去逛逛书目</RouterLink>
      </div>

      <ul v-else-if="stockAlerts.length" class="mt-5 divide-y divide-line/60">
        <li v-for="item in stockAlerts" :key="item.id" class="flex flex-wrap sm:flex-nowrap items-center gap-3 sm:gap-4 py-4">
          <RouterLink :to="`/books/${encodeURIComponent(item.bookId)}`" class="w-12 shrink-0 block rounded-md outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
            <BookCover :image="item.image" :title="item.bookName" :seed="item.bookId" />
          </RouterLink>
          <div class="flex-1 min-w-0 basis-48">
            <RouterLink :to="`/books/${encodeURIComponent(item.bookId)}`" class="text-sm font-medium text-ink hover:text-brand-text transition line-clamp-2 break-words rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
              {{ item.bookName }}
            </RouterLink>
            <div class="mt-1.5 flex flex-wrap items-center gap-2">
              <StockBadge :stock="item.stock" />
              <span
                class="inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium"
                :class="item.notified ? 'bg-brand-soft text-brand-text' : 'bg-mist text-muted'"
              >{{ item.notified ? '已通知' : '等待中' }}</span>
            </div>
            <p class="text-xs text-muted mt-1.5 leading-relaxed tabular-nums">
              订阅于 {{ formatAlertTime(item.createdAt) || item.createdAt }}
              <template v-if="item.notifiedAt && formatAlertTime(item.notifiedAt)"> · 通知于 {{ formatAlertTime(item.notifiedAt) }}</template>
            </p>
          </div>
          <button
            type="button"
            class="btn-wine-line shrink-0 ml-auto"
            :disabled="removingBookId !== null"
            :aria-busy="removingBookId === item.bookId"
            :aria-label="`取消《${item.bookName}》的到货提醒`"
            @click="cancelStockAlert(item)"
          >{{ removingBookId === item.bookId ? '取消中…' : '取消提醒' }}</button>
        </li>
      </ul>

      <PaginationBar
        v-if="stockAlerts.length"
        :page="alertsPage"
        :total-pages="alertsTotalPages"
        :total-elements="alertsTotalElements"
        unit="本"
        :disabled="alertsLoading"
        @change="goAlertsPage"
      />
    </section>

    <!-- 我的评价：与到货提醒同一 card-surface 体系，全宽置于下方 -->
    <section v-if="!loading && auth.isAuthenticated" class="card-surface p-6 sm:p-8 mt-6">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 class="font-display text-xl font-semibold">我的评价</h2>
          <p class="text-xs text-muted mt-1">集中查看自己写过的全部评价，点书名或封面可回到图书详情修改。</p>
        </div>
        <span v-if="reviewsLoadedOnce" class="text-xs text-muted tabular-nums" aria-live="polite">共 {{ reviewsTotalElements }} 条</span>
      </div>

      <!-- 关键词搜索：书名/作者/评价内容，搜索回第 1 页，状态同步 URL query（reviewQ/reviewPage） -->
      <form class="flex flex-col sm:flex-row gap-2.5 max-w-lg mt-5" role="search" aria-label="搜索我的评价" @submit.prevent="submitReviewsSearch">
        <label for="my-review-search-input" class="sr-only">搜索我的评价的书名、作者或评价内容</label>
        <input
          id="my-review-search-input"
          name="q"
          v-model="reviewsKeywordInput"
          type="search"
          maxlength="100"
          enterkeyhint="search"
          autocomplete="off"
          placeholder="搜索书名、作者或评价内容…"
          class="input-field flex-1 min-w-0"
        />
        <button type="submit" :disabled="reviewsLoading" class="btn-primary !px-6 shrink-0">搜索</button>
        <button
          v-if="reviewsKeywordInput || reviewsAppliedQ"
          type="button"
          :disabled="reviewsLoading"
          class="btn-ghost shrink-0"
          @click="clearReviewsSearch"
        >清除</button>
      </form>

      <p v-if="reviewsError && reviewsLoadedOnce" class="mt-4 rounded-md bg-accent-muted/10 text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">
        {{ reviewsError }}（已保留上次加载的列表）
        <button type="button" class="underline underline-offset-2 ml-1 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" @click="loadMyReviews">重新加载</button>
      </p>

      <div v-if="reviewsLoading && !reviewsLoadedOnce" class="mt-5 space-y-3">
        <div v-for="n in 2" :key="n" class="skeleton h-20 rounded-xl"></div>
      </div>

      <div v-else-if="reviewsError && !reviewsLoadedOnce" class="mt-5 py-5">
        <p class="text-sm text-muted">{{ reviewsError }}</p>
        <button type="button" class="btn-ghost mt-4 !px-4 !py-2 text-xs" @click="loadMyReviews">重新加载</button>
      </div>

      <div v-else-if="showReviewsEmptyNoMatch" class="mt-5 py-5">
        <p class="text-sm font-medium text-ink">没有匹配的评价</p>
        <p class="text-xs text-muted mt-2 leading-relaxed">你的评价里没有书名、作者或内容包含「{{ reviewsAppliedQ }}」的，换个关键词试试。</p>
        <button type="button" class="btn-primary mt-5 !py-2 !px-4 text-xs" @click="clearReviewsSearch">清除搜索</button>
      </div>

      <div v-else-if="showReviewsEmptyNone" class="mt-5 py-5">
        <p class="text-sm font-medium text-ink">还没有写过评价</p>
        <p class="text-xs text-muted mt-2 leading-relaxed">读完一本书后，在图书详情页的「读者评价」里写下你的看法，就会收在这里。</p>
        <RouterLink to="/" class="btn-primary mt-5 !py-2 !px-4 text-xs">去逛逛书目</RouterLink>
      </div>

      <ul v-else-if="myReviews.length" class="mt-5 divide-y divide-line/60">
        <li v-for="item in myReviews" :key="item.id" class="flex flex-wrap sm:flex-nowrap items-start gap-3 sm:gap-4 py-4">
          <RouterLink :to="`/books/${encodeURIComponent(item.bookId)}`" class="w-12 shrink-0 block rounded-md outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
            <BookCover :image="item.image" :title="item.bookName" :seed="item.bookId" />
          </RouterLink>
          <div class="flex-1 min-w-0 basis-48">
            <RouterLink :to="`/books/${encodeURIComponent(item.bookId)}`" class="text-sm font-medium text-ink hover:text-brand-text transition line-clamp-2 break-words rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
              {{ item.bookName }}
            </RouterLink>
            <p class="text-xs text-muted mt-0.5">{{ item.author }}</p>
            <p class="mt-1.5 text-sm tracking-wide" :aria-label="`评分 ${item.rating} 星`">
              <span class="text-brand-text">{{ '★'.repeat(item.rating) }}</span><span class="text-line">{{ '★'.repeat(5 - item.rating) }}</span>
              <span class="text-xs text-muted ml-1.5 tabular-nums">{{ item.rating }} 星</span>
            </p>
            <p class="text-sm text-ink mt-1.5 leading-relaxed break-words">{{ item.content }}</p>
            <p class="text-xs text-muted mt-1.5 leading-relaxed tabular-nums">
              发表于 {{ formatAlertTime(item.createdAt) || item.createdAt }}
              <template v-if="item.updatedAt !== item.createdAt"> · 更新于 {{ formatAlertTime(item.updatedAt) || item.updatedAt }}</template>
            </p>
          </div>
          <button
            type="button"
            class="btn-wine-line shrink-0 ml-auto"
            :disabled="deletingBookId !== null"
            :aria-busy="deletingBookId === item.bookId"
            :aria-label="`删除对《${item.bookName}》的评价`"
            @click="deleteMyReview(item)"
          >{{ deletingBookId === item.bookId ? '删除中…' : '删除评价' }}</button>
        </li>
      </ul>

      <PaginationBar
        v-if="myReviews.length"
        :page="reviewsPage"
        :total-pages="reviewsTotalPages"
        :total-elements="reviewsTotalElements"
        unit="条"
        :disabled="reviewsLoading"
        @change="goReviewsPage"
      />
    </section>
  </div>
</template>
