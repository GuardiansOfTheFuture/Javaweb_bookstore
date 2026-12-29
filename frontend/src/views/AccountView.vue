<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api, formatDateTime, parseBookstoreDate } from '@/api/client'
import type { ProfilePayload, StockAlertSubscription, User } from '@/api/types'
import BookCover from '@/components/BookCover.vue'
import StockBadge from '@/components/StockBadge.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()

const loading = ref(true)
const username = ref('')
const profile = ref<ProfilePayload>({ phone: '', cellphone: '', email: '', address: '' })
const profileError = ref('')
const profileSuccess = ref('')
const savingProfile = ref(false)

const passwordForm = ref({ currentPassword: '', newPassword: '', confirmPassword: '' })
const passwordError = ref('')
const passwordSuccess = ref('')
const changingPassword = ref(false)

const alertsLoading = ref(true)
const stockAlerts = ref<StockAlertSubscription[]>([])
const alertsError = ref('')
const removingBookId = ref<string | null>(null)

async function loadStockAlerts() {
  alertsLoading.value = true
  alertsError.value = ''
  try {
    stockAlerts.value = await api.stockAlertSubscriptions()
  } catch (e) {
    alertsError.value = e instanceof Error ? e.message : '到货提醒加载失败，请稍后重试'
    stockAlerts.value = []
  } finally {
    alertsLoading.value = false
  }
}

async function cancelStockAlert(item: StockAlertSubscription) {
  if (removingBookId.value) return
  removingBookId.value = item.bookId
  try {
    await api.unsubscribeStockAlert(item.bookId)
    stockAlerts.value = stockAlerts.value.filter(row => row.bookId !== item.bookId)
    toast.show('已取消到货提醒')
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '取消到货提醒失败，请稍后重试', 'error')
  } finally {
    removingBookId.value = null
  }
}

function formatAlertTime(value: string | null | undefined): string {
  return parseBookstoreDate(value) ? formatDateTime(value) : ''
}

async function load() {
  loading.value = true
  profileError.value = ''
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
  } catch (e) {
    profileError.value = e instanceof Error ? e.message : '资料加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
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
  // 先等会话恢复完成再决定是否拉取资料，避免刷新时带着过期 token 请求后闪错误条。
  await auth.ensureSession()
  if (auth.isAuthenticated) await Promise.all([load(), loadStockAlerts()])
})

// 会话过期或 401 被清除时回到登录页，并带上返回地址；重新登录/换号后重拉到货提醒。
watch(() => auth.token, (token) => {
  if (!token) {
    stockAlerts.value = []
    router.replace({ name: 'login', query: { redirect: '/account' } })
  } else {
    void loadStockAlerts()
  }
})
</script>

<template>
  <div class="max-w-5xl mx-auto animate-in">
    <div class="mb-8">
      <p class="eyebrow">Account Settings</p>
      <h1 class="font-display text-3xl sm:text-4xl font-semibold mt-2">个人中心</h1>
      <p class="text-sm text-muted mt-2">查看并修改本人资料，或在登录后自助修改密码。</p>
    </div>

    <div v-if="loading" class="grid grid-cols-1 lg:grid-cols-2 gap-6">
      <div v-for="n in 2" :key="n" class="skeleton h-96 rounded-2xl"></div>
    </div>

    <div v-else class="grid grid-cols-1 lg:grid-cols-2 gap-6 items-start">
      <!-- 本人资料 -->
      <form class="card-surface p-6 sm:p-8 space-y-5" @submit.prevent="saveProfile">
        <div>
          <h2 class="font-display text-xl font-semibold">账号资料</h2>
          <p class="text-xs text-muted mt-1">仅可修改本人信息，服务端以登录会话为准。</p>
        </div>

        <div>
          <label class="label-text" for="account-username">用户名（不可修改）</label>
          <input id="account-username" :value="username" disabled class="input-field opacity-60 cursor-not-allowed" />
          <p class="text-[11px] text-muted mt-1.5">用户名会写入订单与登录会话，修改会影响订单归属和会话记录，因此保持不变。</p>
        </div>

        <div class="grid grid-cols-1 sm:grid-cols-2 gap-5">
          <div>
            <label class="label-text" for="account-phone">联系电话 *</label>
            <input id="account-phone" v-model="profile.phone" required maxlength="40" class="input-field" placeholder="例如 010-00000000" />
          </div>
          <div>
            <label class="label-text" for="account-cellphone">手机号 *</label>
            <input id="account-cellphone" v-model="profile.cellphone" required maxlength="40" class="input-field" placeholder="请输入手机号" />
          </div>
          <div class="sm:col-span-2">
            <label class="label-text" for="account-email">邮箱 *</label>
            <input id="account-email" v-model="profile.email" type="email" required maxlength="40" class="input-field" placeholder="name@example.com" />
          </div>
          <div class="sm:col-span-2">
            <label class="label-text" for="account-address">收货地址 *</label>
            <input id="account-address" v-model="profile.address" required maxlength="255" class="input-field" placeholder="请输入收货地址" />
          </div>
        </div>

        <p v-if="profileSuccess" class="rounded-md bg-accent-soft text-accent-muted border border-accent-muted/25 px-4 py-2.5 text-xs leading-relaxed break-words">{{ profileSuccess }}</p>
        <p v-if="profileError" class="rounded-md bg-accent-muted/10 border border-accent-muted/25 text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">{{ profileError }}</p>

        <button type="submit" :disabled="savingProfile" class="btn-primary w-full !py-3">
          {{ savingProfile ? '保存中…' : '保存资料' }}
        </button>
      </form>

      <!-- 修改密码 -->
      <form class="card-surface p-6 sm:p-8 space-y-5" @submit.prevent="changePassword">
        <div>
          <h2 class="font-display text-xl font-semibold">修改密码</h2>
          <p class="text-xs text-muted mt-1">需要先验证当前密码，新密码至少 6 个字符。</p>
        </div>

        <div>
          <label class="label-text" for="current-password">当前密码 *</label>
          <input id="current-password" v-model="passwordForm.currentPassword" type="password" required class="input-field" placeholder="请输入当前密码" autocomplete="current-password" />
        </div>
        <div>
          <label class="label-text" for="new-password">新密码 *</label>
          <input id="new-password" v-model="passwordForm.newPassword" type="password" required minlength="6" maxlength="100" class="input-field" placeholder="6-100 个字符" autocomplete="new-password" />
        </div>
        <div>
          <label class="label-text" for="confirm-password">确认新密码 *</label>
          <input id="confirm-password" v-model="passwordForm.confirmPassword" type="password" required minlength="6" maxlength="100" class="input-field" placeholder="再输入一次新密码" autocomplete="new-password" />
        </div>

        <p v-if="passwordSuccess" class="rounded-md bg-accent-soft text-accent-muted border border-accent-muted/25 px-4 py-2.5 text-xs leading-relaxed break-words">{{ passwordSuccess }}</p>
        <p v-if="passwordError" class="rounded-md bg-accent-muted/10 border border-accent-muted/25 text-accent-muted px-4 py-2.5 text-xs leading-relaxed break-words">{{ passwordError }}</p>

        <button type="submit" :disabled="changingPassword" class="btn-primary w-full !py-3">
          {{ changingPassword ? '修改中…' : '修改密码' }}
        </button>

        <div class="text-[11px] text-muted space-y-1.5 pt-1 border-t border-line/70">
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
        <span v-if="!alertsLoading && !alertsError" class="text-xs text-muted">共 {{ stockAlerts.length }} 本</span>
      </div>

      <div v-if="alertsLoading" class="mt-5 space-y-3">
        <div v-for="n in 2" :key="n" class="skeleton h-20 rounded-xl"></div>
      </div>

      <div v-else-if="alertsError" class="mt-5 rounded-xl bg-canvas px-5 py-6 text-center">
        <p class="text-sm text-muted">{{ alertsError }}</p>
        <button type="button" class="btn-ghost mt-4 !px-4 !py-2 text-xs" @click="loadStockAlerts">重新加载</button>
      </div>

      <div v-else-if="!stockAlerts.length" class="mt-5 rounded-xl border border-dashed border-line bg-canvas px-6 py-10 text-center">
        <p class="text-sm font-medium text-ink">还没有订阅任何到货提醒</p>
        <p class="text-xs text-muted mt-2 leading-relaxed">遇到暂时缺货的书，在图书详情页购买区点「到货提醒我」，补货后就能在这里和消息通知里看到。</p>
        <RouterLink to="/" class="btn-primary mt-5 !py-2 !px-4 text-xs">去逛逛书目</RouterLink>
      </div>

      <ul v-else class="mt-5 divide-y divide-line border border-line rounded-xl overflow-hidden">
        <li v-for="item in stockAlerts" :key="item.id" class="flex flex-wrap sm:flex-nowrap items-center gap-3 sm:gap-4 p-3.5 sm:p-4 bg-surface">
          <RouterLink :to="`/books/${encodeURIComponent(item.bookId)}`" class="w-12 shrink-0 block">
            <BookCover :image="item.image" :title="item.bookName" :seed="item.bookId" />
          </RouterLink>
          <div class="flex-1 min-w-0 basis-48">
            <RouterLink :to="`/books/${encodeURIComponent(item.bookId)}`" class="text-sm font-medium text-ink hover:text-jd-red-text transition line-clamp-2 break-words">
              {{ item.bookName }}
            </RouterLink>
            <div class="mt-1.5 flex flex-wrap items-center gap-2">
              <StockBadge :stock="item.stock" />
              <span
                class="inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-medium"
                :class="item.notified ? 'bg-jd-red-soft text-jd-red-text border-jd-red/25' : 'bg-mist text-muted border-line'"
              >{{ item.notified ? '已通知' : '等待中' }}</span>
            </div>
            <p class="text-[11px] text-muted mt-1.5 leading-relaxed">
              订阅于 {{ formatAlertTime(item.createdAt) || item.createdAt }}
              <template v-if="item.notifiedAt && formatAlertTime(item.notifiedAt)"> · 通知于 {{ formatAlertTime(item.notifiedAt) }}</template>
            </p>
          </div>
          <button
            type="button"
            class="btn-wine-line shrink-0 ml-auto"
            :disabled="removingBookId === item.bookId"
            :aria-label="`取消《${item.bookName}》的到货提醒`"
            @click="cancelStockAlert(item)"
          >{{ removingBookId === item.bookId ? '取消中…' : '取消提醒' }}</button>
        </li>
      </ul>
    </section>
  </div>
</template>
