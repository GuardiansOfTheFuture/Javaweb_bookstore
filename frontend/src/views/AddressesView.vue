<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '@/api/client'
import type { Address, AddressPayload } from '@/api/types'
import EmptyState from '@/components/EmptyState.vue'
import PaginationBar from '@/components/PaginationBar.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

interface FormState {
  receiver: string
  phone: string
  province: string
  city: string
  district: string
  detail: string
  label: string
  isDefault: boolean
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()

const PAGE_SIZE = 10

const addresses = ref<Address[]>([])
const page = ref(1)
const totalPages = ref(0)
const totalElements = ref(0)
const keywordInput = ref('')
const appliedQ = ref('')
const loadedOnce = ref(false)
const loading = ref(true)
const loadError = ref('')
const showForm = ref(false)
const editingId = ref<string | null>(null)
const saving = ref(false)
const formError = ref('')
/** 二次确认：记录待删除地址 id，在该卡片内展开确认条，不用浏览器弹窗。 */
const confirmingId = ref<string | null>(null)
const workingId = ref<string | null>(null)

function emptyForm(): FormState {
  return { receiver: '', phone: '', province: '', city: '', district: '', detail: '', label: '', isDefault: false }
}
const form = ref<FormState>(emptyForm())

function fullAddress(a: Address): string {
  return [a.province, a.city, a.district, a.detail].filter(Boolean).join(' ')
}

let requestSeq = 0

/** 搜索词/页码同步 URL query（q/page），刷新可恢复、非法页码回退 1。 */
function applyQueryToState() {
  const q = typeof route.query.q === 'string' ? route.query.q.trim() : ''
  appliedQ.value = q
  keywordInput.value = q
  const rawPage = typeof route.query.page === 'string' ? Number.parseInt(route.query.page, 10) : NaN
  page.value = Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1
}

function syncQuery() {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (key !== 'q' && key !== 'page' && typeof value === 'string') query[key] = value
  }
  if (appliedQ.value) query.q = appliedQ.value
  if (page.value > 1) query.page = String(page.value)
  void router.replace({ path: route.path, query })
}

async function load() {
  const seq = ++requestSeq
  loading.value = true
  try {
    const res = await api.addresses(page.value, PAGE_SIZE, appliedQ.value)
    if (seq !== requestSeq) return
    if (res.totalElements > 0 && res.items.length === 0 && page.value > res.totalPages) {
      page.value = Math.max(1, res.totalPages)
      syncQuery()
      await load()
      return
    }
    addresses.value = res.items
    totalElements.value = res.totalElements
    totalPages.value = res.totalPages
    loadedOnce.value = true
    loadError.value = ''
  } catch (e) {
    if (seq !== requestSeq) return
    // 常驻 loadError：首载失败整页错误态，刷新失败保留旧列表并上方明示+重试，不只靠 toast
    loadError.value = e instanceof Error ? e.message : '收货地址加载失败，请稍后重试'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

/** 显式触发搜索（回车/点按钮，不逐键请求）：应用 q 并回第 1 页。 */
function submitSearch() {
  if (loading.value) return
  appliedQ.value = keywordInput.value.trim()
  page.value = 1
  syncQuery()
  void load()
}

function clearSearch() {
  if (loading.value) return
  keywordInput.value = ''
  if (!appliedQ.value) return
  appliedQ.value = ''
  page.value = 1
  syncQuery()
  void load()
}

function goPage(target: number) {
  if (loading.value || target < 1 || target > totalPages.value || target === page.value) return
  page.value = target
  syncQuery()
  void load()
}

function openCreate() {
  if (saving.value) return
  editingId.value = null
  form.value = emptyForm()
  formError.value = ''
  confirmingId.value = null
  showForm.value = true
}

function openEdit(a: Address) {
  if (saving.value) return
  editingId.value = a.id
  form.value = {
    receiver: a.receiver,
    phone: a.phone,
    province: a.province,
    city: a.city,
    district: a.district,
    detail: a.detail,
    label: a.label ?? '',
    isDefault: a.isDefault,
  }
  formError.value = ''
  confirmingId.value = null
  showForm.value = true
}

function closeForm() {
  if (saving.value) return
  showForm.value = false
  formError.value = ''
}

/** 与后端同口径的人话前端校验（后端仍是准绳）。 */
function validate(): string | null {
  const f = form.value
  if (!f.receiver.trim()) return '请填写收货人'
  if (f.receiver.trim().length > 50) return '收货人不能超过 50 个字'
  if (!/^[0-9+\- ]{5,20}$/.test(f.phone.trim())) return '联系电话只能是 5-20 位数字、+、- 或空格，请重新输入'
  if (!f.province.trim()) return '请填写省份'
  if (f.province.trim().length > 50) return '省份不能超过 50 个字'
  if (!f.city.trim()) return '请填写城市'
  if (f.city.trim().length > 50) return '城市不能超过 50 个字'
  if (!f.district.trim()) return '请填写区/县'
  if (f.district.trim().length > 50) return '区/县不能超过 50 个字'
  if (!f.detail.trim()) return '请填写详细地址'
  if (f.detail.trim().length > 200) return '详细地址不能超过 200 个字'
  if (f.label.trim().length > 20) return '标签不能超过 20 个字'
  return null
}

function payload(): AddressPayload {
  const f = form.value
  return {
    receiver: f.receiver.trim(),
    phone: f.phone.trim(),
    province: f.province.trim(),
    city: f.city.trim(),
    district: f.district.trim(),
    detail: f.detail.trim(),
    label: f.label.trim() || null,
    isDefault: f.isDefault,
  }
}

async function save() {
  if (saving.value || workingId.value) return
  const error = validate()
  if (error) {
    formError.value = error
    return
  }
  saving.value = true
  formError.value = ''
  try {
    if (editingId.value) await api.updateAddress(editingId.value, payload())
    else await api.createAddress(payload())
    toast.show(editingId.value ? '收货地址已保存' : '收货地址已添加')
    // saving 仍为 true，closeForm 守卫会拦下成功关闭，这里直接收起
    showForm.value = false
    formError.value = ''
    await load()
  } catch (e) {
    formError.value = e instanceof Error ? e.message : '保存失败，请稍后重试'
    toast.show(formError.value, 'error')
  } finally {
    saving.value = false
  }
}

async function makeDefault(a: Address) {
  if (workingId.value || saving.value) return
  workingId.value = a.id
  try {
    await api.setDefaultAddress(a.id)
    toast.show('已设为默认地址')
    await load()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '设置默认地址失败', 'error')
  } finally {
    workingId.value = null
  }
}

async function confirmDelete(a: Address) {
  if (workingId.value || saving.value) return
  workingId.value = a.id
  try {
    await api.deleteAddress(a.id)
    confirmingId.value = null
    toast.show('收货地址已删除')
    await load()
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '删除失败，请稍后重试', 'error')
  } finally {
    workingId.value = null
  }
}

onMounted(() => {
  applyQueryToState()
  if (auth.isAuthenticated) void load()
})

// 会话过期或 401 被清除时回到登录页，并带上返回地址。
watch(() => auth.token, (token) => {
  if (!token) router.replace({ name: 'login', query: { redirect: '/addresses' } })
})
</script>

<template>
  <div class="reading-container">
    <div class="flex flex-col sm:flex-row sm:items-end justify-between gap-4 mb-8">
      <div>
        <h1 class="text-xl font-semibold mt-1">收货地址</h1>
        <p class="text-sm text-muted mt-2 leading-relaxed">
          维护本人的收货地址簿，下单时选择其中一条；订单会保存当时的收货快照，之后改地址或删地址都不影响已下的订单。
        </p>
      </div>
      <button type="button" :disabled="saving" @click="showForm ? closeForm() : openCreate()" class="btn-primary shrink-0">
        {{ showForm ? '收起表单' : '新增地址' }}
      </button>
    </div>

    <p class="text-xs text-muted mb-6 leading-relaxed">
      最多保存 10 条地址；第一个地址自动设为默认，默认地址在列表中排第一，删除默认地址后由创建时间最早的一条自动升为默认。
      本店运费、发货时效与退换货规则以订单页面和店主确认为准，地址簿不承诺任何时效。
    </p>

    <!-- 新增 / 编辑表单 -->
    <form v-if="showForm" class="card-surface p-6 sm:p-8 mb-8 space-y-5" aria-labelledby="address-form-heading" :aria-busy="saving" @submit.prevent="save">
      <div>
        <h2 id="address-form-heading" class="font-display text-xl font-semibold">{{ editingId ? '编辑收货地址' : '新增收货地址' }}</h2>
        <p class="text-xs text-muted mt-1">只修改本人地址，服务端以登录会话为准；带 * 为必填。</p>
      </div>

      <fieldset class="space-y-5 min-w-0" :disabled="saving">
      <div class="grid grid-cols-1 sm:grid-cols-2 gap-5">
        <div>
          <label class="label-text" for="addr-receiver">收货人 *</label>
          <input id="addr-receiver" name="receiver" v-model="form.receiver" maxlength="50" autocomplete="name" aria-required="true" enterkeyhint="next" class="input-field" placeholder="例如 张三" />
        </div>
        <div>
          <label class="label-text" for="addr-phone">联系电话 *</label>
          <input id="addr-phone" name="phone" v-model="form.phone" type="tel" inputmode="tel" autocomplete="tel" maxlength="20" aria-required="true" enterkeyhint="next" class="input-field tabular-nums" placeholder="数字、+、- 或空格，5-20 位" />
        </div>
        <div>
          <label class="label-text" for="addr-province">省份 *</label>
          <input id="addr-province" name="province" v-model="form.province" maxlength="50" autocomplete="address-level1" aria-required="true" enterkeyhint="next" class="input-field" placeholder="例如 北京市" />
        </div>
        <div>
          <label class="label-text" for="addr-city">城市 *</label>
          <input id="addr-city" name="city" v-model="form.city" maxlength="50" autocomplete="address-level2" aria-required="true" enterkeyhint="next" class="input-field" placeholder="例如 北京市" />
        </div>
        <div>
          <label class="label-text" for="addr-district">区/县 *</label>
          <input id="addr-district" name="district" v-model="form.district" maxlength="50" autocomplete="address-level3" aria-required="true" enterkeyhint="next" class="input-field" placeholder="例如 海淀区" />
        </div>
        <div>
          <label class="label-text" for="addr-label">标签（可空，{{ form.label.length }}/20）</label>
          <input id="addr-label" name="label" v-model="form.label" maxlength="20" autocomplete="off" enterkeyhint="next" class="input-field" placeholder="例如 家 / 学校" />
        </div>
        <div class="sm:col-span-2">
          <label class="label-text" for="addr-detail">详细地址 *（{{ form.detail.length }}/200）</label>
          <input id="addr-detail" name="detail" v-model="form.detail" maxlength="200" autocomplete="street-address" aria-required="true" enterkeyhint="done" class="input-field" placeholder="街道、门牌号、楼栋等" />
        </div>
      </div>

      <div class="flex items-center gap-3">
        <button
          type="button"
          @click="form.isDefault = !form.isDefault"
          :class="form.isDefault ? 'bg-brand' : 'bg-mist'"
          class="relative w-11 h-6 shrink-0 rounded-full transition-colors outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50 disabled:opacity-60 disabled:cursor-not-allowed"
          role="switch" :aria-checked="form.isDefault"
          aria-label="设为默认地址" aria-describedby="addr-default-hint"
        >
          <span :class="[form.isDefault ? 'translate-x-5 bg-on-brand' : 'translate-x-0 bg-accent-muted']" class="absolute left-1 top-1 w-4 h-4 rounded-full transition-transform"></span>
        </button>
        <span id="addr-default-hint" class="text-xs text-muted">设为默认地址（同账号至多一个默认；第一个地址自动默认）</span>
      </div>

      <p v-if="formError" id="address-form-error" role="alert" class="w-fit max-w-full rounded-full bg-accent-muted/10 px-4 py-2 text-xs leading-relaxed break-words text-accent-muted">{{ formError }}</p>

      <div class="flex flex-wrap gap-3">
        <button type="submit" :disabled="saving" :aria-busy="saving" :aria-describedby="formError ? 'address-form-error' : undefined" class="btn-primary">{{ saving ? '保存中…' : '保存地址' }}</button>
        <button type="button" @click="closeForm" class="btn-ghost">取消</button>
      </div>
      </fieldset>
    </form>

    <form class="flex gap-2 flex-wrap mb-6" role="search" aria-label="搜索收货地址" @submit.prevent="submitSearch">
      <label for="address-search-input" class="sr-only">搜索收货地址</label>
      <input
        id="address-search-input"
        name="q"
        v-model="keywordInput"
        type="search"
        maxlength="100"
        enterkeyhint="search"
        autocomplete="off"
        class="input-field !w-56 sm:!w-72 !py-2 text-sm"
        placeholder="搜收货人 / 电话 / 省市区 / 详细地址 / 标签"
        aria-label="搜索收货地址"
      />
      <button type="submit" class="btn-primary !px-4 !py-2 text-xs shrink-0" :disabled="loading">搜索</button>
      <button
        v-if="keywordInput || appliedQ"
        type="button"
        class="btn-ghost !px-3 !py-2 text-xs shrink-0"
        :disabled="loading"
        @click="clearSearch"
      >清除</button>
    </form>

    <p v-if="loadedOnce && loadError" role="status" class="mb-5 text-xs text-muted leading-relaxed">
      地址列表刷新失败（{{ loadError }}），以下为上次加载的内容。
      <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="loading" @click="load">重新加载</button>
    </p>

    <div v-if="loading && !loadedOnce" class="grid grid-cols-1 lg:grid-cols-2 gap-5">
      <div v-for="n in 2" :key="n" class="skeleton h-44 rounded-2xl"></div>
    </div>

    <div v-else-if="loadError && !loadedOnce" class="py-5">
      <p class="text-sm text-muted">{{ loadError }}</p>
      <button type="button" @click="load" class="btn-ghost mt-4">重新加载</button>
    </div>

    <EmptyState
      v-else-if="!addresses.length && appliedQ"
      title="没有匹配的地址"
      description="换个关键词再试，或清除搜索看全部收货地址。"
      class="mt-2"
    >
      <button type="button" @click="clearSearch" class="btn-primary">清除搜索</button>
    </EmptyState>

    <EmptyState
      v-else-if="!addresses.length"
      title="还没有收货地址"
      description="地址簿是真实空状态（演示数据不含假地址）。新增一条后即可在购物车结算时选用；不新增也能按旧流程用账号资料里的注册地址下单。"
      class="mt-2"
    >
      <button type="button" @click="openCreate" class="btn-primary">新增收货地址</button>
    </EmptyState>

    <div v-else class="grid grid-cols-1 lg:grid-cols-2 gap-5">
      <div v-for="a in addresses" :key="a.id" class="card-surface p-5 sm:p-6 flex flex-col gap-3">
        <div class="flex items-start justify-between gap-3 flex-wrap">
          <div class="flex items-center gap-2 flex-wrap min-w-0">
            <span v-if="a.label" class="rounded-sm bg-mist text-secondary px-2.5 py-0.5 text-xs font-medium tracking-wider truncate max-w-[8rem]">{{ a.label }}</span>
            <span v-if="a.isDefault" class="rounded-full border border-accent-muted/30 bg-accent-soft text-accent-muted px-2.5 py-0.5 text-xs font-medium">默认</span>
          </div>
          <span class="text-xs text-muted shrink-0 tabular-nums">共 {{ totalElements }} 条 · 至多 10 条</span>
        </div>

        <div class="min-w-0">
          <p class="font-display text-base font-semibold break-words">{{ a.receiver }} <span class="text-sm font-sans font-normal text-muted tabular-nums">{{ a.phone }}</span></p>
          <p class="text-sm text-muted mt-1.5 leading-relaxed break-words">{{ fullAddress(a) }}</p>
        </div>

        <div v-if="confirmingId === a.id" class="rounded-md bg-accent-muted/10 px-4 py-3 flex flex-wrap items-center gap-3">
          <span class="text-xs text-accent-muted flex-1 min-w-[10rem]">确定删除这条地址吗？删除后无法恢复（历史订单快照不受影响）。</span>
          <button type="button" @click="confirmDelete(a)" :disabled="workingId !== null || saving" :aria-busy="workingId === a.id" :aria-label="`确认删除 ${a.receiver} 的收货地址`" class="btn-primary !px-3.5 !py-1.5 text-xs">{{ workingId === a.id ? '删除中…' : '确认删除' }}</button>
          <button type="button" @click="confirmingId = null" :disabled="workingId !== null || saving" class="text-xs text-muted disabled:opacity-50 hover:text-accent-muted rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">取消</button>
        </div>

        <div class="flex flex-wrap items-center gap-4 pt-1 border-t border-line/60 text-xs">
          <button type="button" @click="openEdit(a)" :disabled="workingId !== null || saving" :aria-label="`编辑 ${a.receiver} 的收货地址`" class="text-muted hover:text-accent-muted transition disabled:opacity-50 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">编辑</button>
          <button v-if="!a.isDefault" type="button" @click="makeDefault(a)" :disabled="workingId !== null || saving" :aria-busy="workingId === a.id" :aria-label="`将 ${a.receiver} 的地址设为默认`" class="text-muted hover:text-accent-muted transition disabled:opacity-50 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">{{ workingId === a.id ? '设置中…' : '设为默认' }}</button>
          <button type="button" @click="confirmingId = a.id" :disabled="workingId !== null || saving" :aria-label="`删除 ${a.receiver} 的收货地址`" class="text-muted hover:text-accent-muted transition disabled:opacity-50 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">删除</button>
          <RouterLink to="/cart" class="text-muted hover:text-accent-muted transition ml-auto rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">去购物车结算 →</RouterLink>
        </div>
      </div>
    </div>

    <PaginationBar
      v-if="addresses.length"
      :page="page"
      :total-pages="totalPages"
      :total-elements="totalElements"
      unit="条地址"
      :disabled="loading"
      @change="goPage"
    />
  </div>
</template>
