<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  AUDIT_ACTION_OPTIONS,
  api,
  auditActionLabel,
  auditTargetLabel,
  coverUrl,
  formatPrice,
  orderBadgeClass,
  orderEffectiveStatus,
  orderStatusLabel,
} from '@/api/client'
import type { AdminAuditLog, Book, Category, Faq, Order, OrderStatus, StockAlert } from '@/api/types'
import StockBadge from '@/components/StockBadge.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

type Tab = 'books' | 'stock' | 'categories' | 'orders' | 'faqs' | 'audit'
const tabs: { key: Tab; label: string }[] = [
  { key: 'books', label: '图书管理' },
  { key: 'stock', label: '库存预警' },
  { key: 'categories', label: '分类管理' },
  { key: 'orders', label: '订单管理' },
  { key: 'faqs', label: 'FAQ 管理' },
  { key: 'audit', label: '操作审计' },
]
type OrderFilter = 'all' | OrderStatus
const orderTabs: { key: OrderFilter; label: string }[] = [
  { key: 'all', label: '全部' },
  { key: 'PENDING', label: '待发货' },
  { key: 'SHIPPED', label: '已发货' },
  { key: 'COMPLETED', label: '已完成' },
  { key: 'CANCELLED', label: '已取消' },
]
const auth = useAuthStore()
const toast = useToastStore()
const tab = ref<Tab>('books')
const books = ref<Book[]>([])
const categories = ref<Category[]>([])
const orders = ref<Order[]>([])
const faqs = ref<Faq[]>([])
const stockAlerts = ref<StockAlert | null>(null)
const stockLoading = ref(false)
const restockingId = ref<string | null>(null)
/** 每本预警书各自的补货数量输入，默认 10，提交前校验 1~9999 整数 */
const restockQty = reactive<Record<string, string>>({})
const lowStockCount = computed(() => stockAlerts.value?.total ?? 0)
const orderFilter = ref<OrderFilter>('all')
const exportingOrders = ref(false)
const editingBookId = ref<string | null>(null)
const editingFaqId = ref<string | null>(null)
const saving = ref(false)

// 操作审计（只读）：不提供删除/修改入口，动作枚举映射为人话中文标签，未知动作原样显示。
const auditLogs = ref<AdminAuditLog[]>([])
const auditPage = ref(1)
const auditPageSize = 10
const auditTotalElements = ref(0)
const auditTotalPages = ref(0)
const auditAction = ref('')
const auditLoading = ref(false)

const bookForm = reactive({
  name: '',
  author: '',
  price: 0,
  stock: '', // 留空 = 库存未知（null）；0 = 缺货；>0 = 在售库存
  categoryId: '',
  description: '',
  image: '',
})
const categoryForm = reactive({ name: '', description: '' })
const faqForm = reactive({
  question: '',
  answer: '',
  keywords: '',
  sortOrder: 0,
  enabled: true,
})

function fail(e: unknown, fallback: string) {
  toast.show(e instanceof Error ? e.message : fallback, 'error')
}

async function loadAll() {
  try {
    const [b, c, o, f, s] = await Promise.all([
      api.adminBooks(1, 100),
      api.adminCategories(),
      api.adminOrders(),
      api.adminFaqs(),
      api.lowStockAlerts(),
    ])
    books.value = b.items
    categories.value = c
    orders.value = o
    faqs.value = f
    stockAlerts.value = s
    for (const book of s.items) {
      if (restockQty[book.id] === undefined) restockQty[book.id] = '10'
    }
    if (!bookForm.categoryId && c.length) bookForm.categoryId = c[0].id
  } catch (e) {
    fail(e, '后台数据加载失败')
  }
}

// 初始批量数据每个组件实例只自动加载一次，防 watch / ensureSession 重复触发重复请求。
let initialLoadStarted = false

async function ensureAdminDataLoaded() {
  if (!auth.sessionReady || !auth.isAdmin || initialLoadStarted) return
  initialLoadStarted = true
  await loadAll()
}

onMounted(async () => {
  await auth.ensureSession()
  await ensureAdminDataLoaded()
})

watch(
  () => [auth.sessionReady, auth.isAdmin, auth.isAuthenticated] as const,
  ([ready, admin, authenticated]) => {
    if (!authenticated) {
      initialLoadStarted = false
      return
    }
    if (ready && admin) void ensureAdminDataLoaded()
  },
)

async function loadAuditLogs() {
  auditLoading.value = true
  try {
    const res = await api.adminAuditLogs({
      page: auditPage.value,
      size: auditPageSize,
      action: auditAction.value || undefined,
    })
    auditLogs.value = res.items
    auditTotalElements.value = res.totalElements
    auditTotalPages.value = res.totalPages
  } catch (e) {
    fail(e, '操作审计加载失败')
  } finally {
    auditLoading.value = false
  }
}

function changeAuditPage(delta: number) {
  const next = auditPage.value + delta
  if (next < 1 || (auditTotalPages.value > 0 && next > auditTotalPages.value)) return
  auditPage.value = next
  loadAuditLogs()
}

function applyAuditFilter() {
  auditPage.value = 1
  loadAuditLogs()
}

function formatAuditTime(value: string): string {
  const d = new Date(value)
  return Number.isNaN(d.getTime()) ? value : d.toLocaleString('zh-CN')
}

// 切到「操作审计」/「库存预警」标签时拉取最新数据（含刚完成的后台操作/补货）。
watch(tab, (value) => {
  if (value === 'audit') loadAuditLogs()
  if (value === 'stock') loadLowStock()
})

async function loadLowStock() {
  stockLoading.value = true
  try {
    const res = await api.lowStockAlerts()
    stockAlerts.value = res
    for (const book of res.items) {
      if (restockQty[book.id] === undefined) restockQty[book.id] = '10'
    }
  } catch (e) {
    fail(e, '低库存预警加载失败')
  } finally {
    stockLoading.value = false
  }
}

async function restockBook(book: Book) {
  const raw = String(restockQty[book.id] ?? '10').trim()
  const quantity = Number(raw)
  if (!Number.isInteger(quantity) || quantity < 1 || quantity > 9999) {
    toast.show('补货数量需填写 1 到 9999 之间的整数', 'error')
    return
  }
  if (!window.confirm(`确定为《${book.name}》补货 +${quantity} 本吗？`)) return
  restockingId.value = book.id
  try {
    const updated = await api.restockBook(book.id, quantity)
    toast.show(`《${updated.name}》已补货 +${quantity} 本，当前库存 ${updated.stock}`)
    await loadAll()
  } catch (e) {
    fail(e, '补货失败')
    await loadLowStock()
  } finally {
    restockingId.value = null
  }
}

function resetBookForm() {
  editingBookId.value = null
  Object.assign(bookForm, { name: '', author: '', price: 0, stock: '', categoryId: categories.value[0]?.id || '', description: '', image: '' })
}

function editBook(book: Book) {
  editingBookId.value = book.id
  Object.assign(bookForm, {
    name: book.name,
    author: book.author,
    price: book.price,
    stock: book.stock === null || book.stock === undefined ? '' : String(book.stock),
    categoryId: book.categoryId || '',
    description: book.description || '',
    image: book.image || '',
  })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function saveBook() {
  const stockRaw = String(bookForm.stock).trim()
  const stock = stockRaw === '' ? null : Number(stockRaw)
  if (stock !== null && (!Number.isInteger(stock) || stock < 0)) {
    toast.show('库存需填写非负整数，留空表示库存未知', 'error')
    return
  }
  saving.value = true
  try {
    const payload = {
      name: bookForm.name,
      author: bookForm.author,
      price: Number(bookForm.price),
      stock,
      categoryId: bookForm.categoryId,
      description: bookForm.description || null,
      image: bookForm.image || null,
    }
    if (editingBookId.value) {
      await api.updateBook(editingBookId.value, payload)
      toast.show('图书已更新')
    } else {
      await api.createBook(payload)
      toast.show('图书已添加')
    }
    resetBookForm()
    await loadAll()
  } catch (e) {
    fail(e, '保存图书失败')
  } finally {
    saving.value = false
  }
}

async function removeBook(id: string) {
  if (!window.confirm('确定删除这本图书吗？已被订单引用的图书无法删除。')) return
  try {
    await api.deleteBook(id)
    toast.show('图书已删除')
    await loadAll()
  } catch (e) {
    fail(e, '删除失败')
  }
}

async function uploadCover(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    const res = await api.uploadCover(file)
    bookForm.image = res.filename
    toast.show('封面已上传，保存图书后生效')
  } catch (e) {
    fail(e, '封面上传失败')
  }
}

async function saveCategory() {
  try {
    await api.createCategory(categoryForm.name, categoryForm.description)
    categoryForm.name = ''
    categoryForm.description = ''
    toast.show('分类已添加')
    await loadAll()
  } catch (e) {
    fail(e, '添加分类失败')
  }
}

async function confirmOrder(id: string) {
  try {
    await api.confirmOrder(id)
    toast.show('已确认发货')
    await loadAll()
  } catch (e) {
    fail(e, '确认发货失败')
    await loadAll()
  }
}

/** 按当前订单筛选导出 CSV：带 Bearer fetch Blob 后触发浏览器下载，防重复点击、失败不白屏。 */
async function exportOrders() {
  if (exportingOrders.value) return
  exportingOrders.value = true
  try {
    const current = orderFilter.value
    const res = await api.exportAdminOrders(current === 'all' ? {} : { status: current })
    const url = URL.createObjectURL(res.blob)
    const link = document.createElement('a')
    link.href = url
    link.download = res.filename || 'orders.csv'
    document.body.appendChild(link)
    link.click()
    link.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    if (res.truncated) {
      toast.show('仅导出前 5000 单，请缩小筛选范围')
    } else {
      toast.show('订单 CSV 导出完成')
    }
  } catch (e) {
    fail(e, '订单导出失败，请稍后重试')
  } finally {
    exportingOrders.value = false
  }
}

function resetFaqForm() {
  editingFaqId.value = null
  Object.assign(faqForm, { question: '', answer: '', keywords: '', sortOrder: 0, enabled: true })
}

function editFaq(faq: Faq) {
  editingFaqId.value = faq.id
  Object.assign(faqForm, {
    question: faq.question,
    answer: faq.answer,
    keywords: faq.keywords || '',
    sortOrder: faq.sortOrder,
    enabled: faq.enabled,
  })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function saveFaq() {
  const question = faqForm.question.trim()
  const answer = faqForm.answer.trim()
  if (!question) { toast.show('请输入常见问题的问题', 'error'); return }
  if (question.length > 200) { toast.show('问题不能超过 200 个字', 'error'); return }
  if (!answer) { toast.show('请输入常见问题的回答', 'error'); return }
  if (answer.length > 2000) { toast.show('回答不能超过 2000 个字', 'error'); return }
  saving.value = true
  try {
    const payload = {
      question,
      answer,
      keywords: faqForm.keywords,
      sortOrder: Number(faqForm.sortOrder) || 0,
      enabled: faqForm.enabled,
    }
    if (editingFaqId.value) {
      await api.updateFaq(editingFaqId.value, payload)
      toast.show('常见问题已更新')
    } else {
      await api.createFaq(payload)
      toast.show('常见问题已添加')
    }
    resetFaqForm()
    await loadAll()
  } catch (e) {
    fail(e, '保存常见问题失败')
  } finally {
    saving.value = false
  }
}

async function toggleFaq(faq: Faq) {
  try {
    await api.setFaqEnabled(faq.id, !faq.enabled)
    toast.show(faq.enabled ? '常见问题已停用' : '常见问题已启用')
    await loadAll()
  } catch (e) {
    fail(e, '更新启用状态失败')
  }
}

async function removeFaq(faq: Faq) {
  if (!window.confirm(`确定删除「${faq.question}」吗？删除后 AI 聊天与知识库检索将不再显示它。`)) return
  try {
    await api.deleteFaq(faq.id)
    if (editingFaqId.value === faq.id) resetFaqForm()
    toast.show('常见问题已删除')
    await loadAll()
  } catch (e) {
    fail(e, '删除失败')
  }
}

const filteredOrders = computed(() => orders.value.filter(o =>
  orderFilter.value === 'all' ? true : orderEffectiveStatus(o) === orderFilter.value))
</script>

<template>
  <div>
    <p class="eyebrow">Operations</p>
    <h1 class="font-display text-3xl sm:text-4xl font-semibold mt-2">后台运营台</h1>
    <p class="text-sm text-muted mt-2">管理书目、分类、订单发货状态与 AI 知识库 FAQ（仅管理员可访问）</p>

    <div v-if="!auth.sessionReady" class="mt-8" aria-busy="true" aria-live="polite">
      <div class="card-surface px-6 py-14 text-center">
        <h2 class="font-display text-lg font-semibold">正在恢复登录状态…</h2>
        <p class="text-xs text-muted mt-2">正在校验登录会话并准备后台数据，请稍候。</p>
      </div>
    </div>

    <div v-else-if="!auth.isAdmin" class="mt-8">
      <div class="card-surface px-6 py-14 text-center">
        <p class="text-3xl mb-3">🔐</p>
        <h2 class="font-display text-lg font-semibold">需要管理员权限</h2>
        <p class="text-xs text-muted mt-2">请使用配置在 BOOKSTORE_ADMIN_USERS 中的管理员账号登录。</p>
        <RouterLink to="/login" class="btn-primary mt-6">去登录</RouterLink>
      </div>
    </div>

    <template v-else>
      <div class="flex gap-2 mt-8 border-b border-line pb-3 overflow-x-auto">
        <button v-for="t in tabs" :key="t.key" @click="tab = t.key"
          class="rounded-md px-5 py-2 text-sm tracking-wide transition whitespace-nowrap shrink-0"
          :class="tab === t.key ? 'bg-primary text-on-primary border border-primary' : 'border border-transparent text-muted hover:text-accent-muted'">
          {{ t.label }}
          <span v-if="t.key === 'stock' && lowStockCount > 0"
            class="ml-1.5 inline-flex min-w-[18px] items-center justify-center rounded-full bg-canvas px-1.5 py-0.5 text-[10px] font-medium text-accent-muted">{{ lowStockCount }}</span>
        </button>
      </div>

      <!-- 图书管理 -->
      <div v-if="tab === 'books'" class="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
        <div v-if="lowStockCount > 0" class="lg:col-span-12 card-surface px-5 py-4 border-l-2 border-l-accent-muted flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div class="min-w-0">
            <p class="font-display font-semibold text-sm text-accent-muted">低库存预警：{{ lowStockCount }} 本图书需要补货</p>
            <p class="text-xs text-muted mt-1 break-words">
              缺货 {{ stockAlerts?.outOfStockCount ?? 0 }} 本 · 低库存 {{ stockAlerts?.lowStockCount ?? 0 }} 本（阈值 ≤ {{ stockAlerts?.threshold ?? 5 }}）· 另有 {{ stockAlerts?.unknownCount ?? 0 }} 本库存未知不计入预警
            </p>
          </div>
          <button type="button" @click="tab = 'stock'" class="btn-primary !px-4 !py-2 text-xs shrink-0">去处理</button>
        </div>
        <form class="lg:col-span-4 card-surface p-6 space-y-4" @submit.prevent="saveBook">
          <h2 class="font-display text-lg font-semibold">{{ editingBookId ? '编辑图书' : '添加新书' }}</h2>
          <div>
            <label class="label-text">书名 *</label>
            <input v-model="bookForm.name" required class="input-field" />
          </div>
          <div>
            <label class="label-text">作者 *</label>
            <input v-model="bookForm.author" required class="input-field" />
          </div>
          <div class="grid grid-cols-2 gap-3">
            <div>
              <label class="label-text">价格 *</label>
              <input v-model.number="bookForm.price" type="number" step="0.01" min="0.01" required class="input-field" />
            </div>
            <div>
              <label class="label-text">分类 *</label>
              <select v-model="bookForm.categoryId" required class="input-field">
                <option disabled value="">选择分类</option>
                <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
              </select>
            </div>
          </div>
          <div>
            <label class="label-text">库存（留空 = 未知）</label>
            <input v-model="bookForm.stock" type="text" inputmode="numeric" placeholder="留空表示库存未知；0 表示缺货" class="input-field" />
            <p class="text-[11px] text-muted mt-1">不填为「库存未知」，0 为「缺货」，正整数为在售库存。</p>
          </div>
          <div>
            <label class="label-text">简介</label>
            <textarea v-model="bookForm.description" rows="3" maxlength="255" class="input-field resize-none"></textarea>
          </div>
          <div>
            <label class="label-text">封面文件（可选）</label>
            <input type="file" accept=".png,.jpg,.jpeg,.webp,.gif" class="text-xs text-muted file:mr-3 file:rounded-md file:border file:border-line file:bg-accent-soft file:px-3 file:py-1.5 file:text-accent-muted" @change="uploadCover" />
            <p v-if="bookForm.image" class="text-[11px] text-muted mt-1">当前封面：{{ bookForm.image }}</p>
          </div>
          <div class="flex gap-2">
            <button type="submit" :disabled="saving" class="btn-primary flex-1">{{ saving ? '保存中…' : (editingBookId ? '保存修改' : '添加图书') }}</button>
            <button v-if="editingBookId" type="button" @click="resetBookForm" class="btn-ghost">取消</button>
          </div>
        </form>

        <div class="lg:col-span-8 space-y-3">
          <div v-for="book in books" :key="book.id" class="card-surface p-4 flex items-center gap-4">
            <div class="w-12 h-16 rounded-lg overflow-hidden bg-accent-soft shrink-0">
              <img v-if="coverUrl(book.image)" :src="coverUrl(book.image)" :alt="book.name" class="w-full h-full object-cover" />
              <div v-else class="w-full h-full flex items-center justify-center font-display text-accent-muted text-sm">书</div>
            </div>
            <div class="flex-1 min-w-0">
              <p class="font-display font-semibold text-sm truncate">{{ book.name }}</p>
              <div class="flex flex-wrap items-center gap-2 mt-1">
                <p class="text-xs text-muted truncate">{{ book.author }} · {{ book.categoryName || '未分类' }}</p>
                <StockBadge :stock="book.stock" />
              </div>
            </div>
            <span class="font-display text-ink font-semibold text-sm">¥{{ formatPrice(book.price) }}</span>
            <div class="flex gap-2">
              <button @click="editBook(book)" class="text-xs text-muted hover:text-accent-muted">编辑</button>
              <button @click="removeBook(book.id)" class="text-xs text-muted hover:text-accent-muted">删除</button>
            </div>
          </div>
        </div>
      </div>

      <!-- 库存预警：只列 stock 非 null 且 <= 阈值；stock=null 单独计数不计入预警 -->
      <div v-if="tab === 'stock'" class="mt-8">
        <div class="flex flex-col sm:flex-row sm:items-end sm:justify-between gap-3 mb-5">
          <div class="min-w-0">
            <h2 class="font-display text-lg font-semibold">低库存预警</h2>
            <p class="text-xs text-muted mt-1 break-words">
              口径：已维护库存且 ≤ 预警阈值（默认 {{ stockAlerts?.threshold ?? 5 }}），0 为缺货单列；库存未知（空）不计入预警，也绝不编造库存。
            </p>
          </div>
          <div class="flex flex-wrap gap-2 text-xs shrink-0">
            <span class="rounded-full bg-camel/20 text-ink px-3 py-1">缺货 {{ stockAlerts?.outOfStockCount ?? 0 }}</span>
            <span class="rounded-full bg-accent-muted/10 text-accent-muted px-3 py-1">低库存 {{ stockAlerts?.lowStockCount ?? 0 }}</span>
            <span class="rounded-full bg-transparent border border-line text-muted px-3 py-1">库存未知 {{ stockAlerts?.unknownCount ?? 0 }}</span>
            <span class="rounded-full bg-canvas text-accent-muted px-3 py-1">阈值 ≤ {{ stockAlerts?.threshold ?? 5 }}</span>
          </div>
        </div>

        <div class="space-y-3">
          <div v-for="book in stockAlerts?.items ?? []" :key="book.id" class="card-surface p-4 flex flex-col sm:flex-row sm:items-center gap-4">
            <div class="w-12 h-16 rounded-lg overflow-hidden bg-accent-soft shrink-0">
              <img v-if="coverUrl(book.image)" :src="coverUrl(book.image)" :alt="book.name" class="w-full h-full object-cover" />
              <div v-else class="w-full h-full flex items-center justify-center font-display text-accent-muted text-sm">书</div>
            </div>
            <div class="flex-1 min-w-0">
              <div class="flex flex-wrap items-center gap-2">
                <p class="font-display font-semibold text-sm break-words">{{ book.name }}</p>
                <span class="rounded-full px-2.5 py-0.5 text-[11px] shrink-0"
                  :class="book.stock === 0 ? 'bg-camel/25 text-ink' : 'bg-accent-muted/10 text-accent-muted'">
                  {{ book.stock === 0 ? '缺货' : '低库存' }}
                </span>
              </div>
              <div class="flex flex-wrap items-center gap-2 mt-1.5">
                <span class="text-xs text-muted break-words">{{ book.author }} · {{ book.categoryName || '未分类' }}</span>
                <StockBadge :stock="book.stock" />
              </div>
            </div>
            <div class="flex flex-wrap items-center gap-2 shrink-0">
              <input v-model="restockQty[book.id]" type="number" min="1" max="9999" step="1"
                class="input-field !w-24 !py-1.5 text-sm" :aria-label="`《${book.name}》补货数量`" />
              <button type="button" @click="restockBook(book)" :disabled="restockingId === book.id"
                class="btn-primary !px-4 !py-2 text-xs whitespace-nowrap">
                {{ restockingId === book.id ? '补货中…' : '一键补货' }}
              </button>
            </div>
          </div>

          <p v-if="stockLoading && !stockAlerts" class="text-sm text-muted text-center py-10">正在加载库存预警…</p>
          <div v-else-if="!(stockAlerts?.items?.length)" class="card-surface px-6 py-12 text-center">
            <p class="text-3xl mb-3">✅</p>
            <h3 class="font-display text-lg font-semibold">当前没有低库存或缺货图书</h3>
            <p class="text-xs text-muted mt-2">
              已维护库存的图书均高于预警阈值{{ (stockAlerts?.unknownCount ?? 0) > 0 ? `（另有 ${stockAlerts?.unknownCount} 本库存未知不计入预警）` : '' }}。
            </p>
          </div>
        </div>
      </div>

      <!-- 分类管理 -->
      <div v-if="tab === 'categories'" class="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
        <form class="lg:col-span-4 card-surface p-6 space-y-4" @submit.prevent="saveCategory">
          <h2 class="font-display text-lg font-semibold">新增分类</h2>
          <div>
            <label class="label-text">分类名称 *</label>
            <input v-model="categoryForm.name" required class="input-field" />
          </div>
          <div>
            <label class="label-text">描述</label>
            <input v-model="categoryForm.description" class="input-field" />
          </div>
          <button type="submit" class="btn-primary w-full">添加分类</button>
        </form>
        <div class="lg:col-span-8 space-y-3">
          <div v-for="c in categories" :key="c.id" class="card-surface px-5 py-4 flex items-center justify-between gap-4">
            <div>
              <p class="font-display font-semibold text-sm">{{ c.name }}</p>
              <p class="text-xs text-muted mt-1">{{ c.description || '—' }}</p>
            </div>
            <span class="text-[10px] text-muted font-mono">{{ c.id }}</span>
          </div>
        </div>
      </div>

      <!-- 订单管理 -->
      <div v-if="tab === 'orders'" class="mt-8">
        <div class="flex flex-wrap items-center justify-between gap-3 mb-5">
          <div class="flex flex-wrap gap-2">
            <button v-for="f in orderTabs" :key="f.key"
              @click="orderFilter = f.key" class="pill whitespace-nowrap" :class="orderFilter === f.key ? 'pill-active' : ''">{{ f.label }}</button>
          </div>
          <button type="button" @click="exportOrders" :disabled="exportingOrders"
            class="btn-ghost !px-4 !py-2 text-xs whitespace-nowrap disabled:opacity-60">
            {{ exportingOrders ? '导出中…' : '导出 CSV' }}
          </button>
        </div>
        <div class="space-y-3">
          <div v-for="order in filteredOrders" :key="order.id" class="card-surface p-5 flex flex-col sm:flex-row sm:items-center gap-4">
            <div class="flex-1 min-w-0">
              <div class="flex flex-wrap items-center gap-3">
                <RouterLink :to="`/orders/${order.id}`" class="font-display font-semibold text-sm hover:text-accent-muted truncate">{{ order.id }}</RouterLink>
                <span class="rounded-full px-2.5 py-0.5 text-[11px] shrink-0" :class="orderBadgeClass(orderEffectiveStatus(order))">{{ orderStatusLabel(order) }}</span>
              </div>
              <p class="text-xs text-muted mt-2">{{ order.username }} · {{ new Date(order.ordertime).toLocaleString('zh-CN') }} · {{ order.items.length }} 种图书</p>
              <p class="text-xs text-muted mt-1 truncate">{{ order.items.map(i => `《${i.bookName}》×${i.quantity}`).join('、') }}</p>
              <p v-if="orderEffectiveStatus(order) === 'CANCELLED'" class="text-[11px] text-accent-muted mt-1.5">
                已取消订单（库存已回补），不能再发货<template v-if="order.cancelledAt"> · 取消时间 {{ new Date(order.cancelledAt).toLocaleString('zh-CN') }}</template>
              </p>
            </div>
            <div class="flex flex-wrap items-center gap-4">
              <span class="font-display text-lg font-semibold text-ink">¥{{ formatPrice(order.price) }}</span>
              <button v-if="orderEffectiveStatus(order) === 'PENDING'" @click="confirmOrder(order.id)" class="btn-primary !px-4 !py-2 text-xs">确认发货</button>
            </div>
          </div>
          <p v-if="!filteredOrders.length" class="text-sm text-muted text-center py-10">该状态下暂无订单</p>
        </div>
      </div>

      <!-- FAQ 管理（保存后立即生效于知识库检索与 AI 聊天窗） -->
      <div v-if="tab === 'faqs'" class="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
        <form class="lg:col-span-4 card-surface p-6 space-y-4" @submit.prevent="saveFaq">
          <h2 class="font-display text-lg font-semibold">{{ editingFaqId ? '编辑常见问题' : '新增常见问题' }}</h2>
          <div>
            <label class="label-text">问题 *</label>
            <input v-model="faqForm.question" required maxlength="200" class="input-field" placeholder="例如：怎么查看我的订单？" />
          </div>
          <div>
            <label class="label-text">回答 *</label>
            <textarea v-model="faqForm.answer" required rows="5" maxlength="2000" class="input-field resize-none" placeholder="填写客服回答，不会自动编造运费或退换规则"></textarea>
          </div>
          <div>
            <label class="label-text">关键词（逗号分隔）</label>
            <input v-model="faqForm.keywords" maxlength="500" class="input-field" placeholder="买书,下单,购物车" />
            <p class="text-[11px] text-muted mt-1">检索命中依据，支持中英文逗号分隔。</p>
          </div>
          <div class="grid grid-cols-2 gap-3 items-end">
            <div>
              <label class="label-text">排序值</label>
              <input v-model.number="faqForm.sortOrder" type="number" class="input-field" />
            </div>
            <label class="flex items-center gap-2 pb-3 text-sm cursor-pointer">
              <input v-model="faqForm.enabled" type="checkbox" class="accent-primary h-4 w-4" />
              <span>启用参与检索</span>
            </label>
          </div>
          <p class="text-[11px] text-muted">保存后，知识库检索与右下角 AI 聊天窗会立即读到最新内容。</p>
          <div class="flex gap-2">
            <button type="submit" :disabled="saving" class="btn-primary flex-1">{{ saving ? '保存中…' : (editingFaqId ? '保存修改' : '添加 FAQ') }}</button>
            <button v-if="editingFaqId" type="button" @click="resetFaqForm" class="btn-ghost">取消</button>
          </div>
        </form>

        <div class="lg:col-span-8 space-y-3">
          <div v-for="faq in faqs" :key="faq.id" class="card-surface p-5 flex flex-col sm:flex-row sm:items-start gap-4">
            <div class="flex-1 min-w-0">
              <div class="flex flex-wrap items-center gap-2">
                <p class="font-display font-semibold text-sm">{{ faq.question }}</p>
                <span class="rounded-full px-2.5 py-0.5 text-[11px]" :class="faq.enabled ? 'bg-accent-soft text-accent-muted border border-accent-muted/30' : 'bg-transparent border border-line text-muted'">{{ faq.enabled ? '启用中' : '已停用' }}</span>
                <span class="text-[10px] text-muted font-mono">#{{ faq.sortOrder }}</span>
              </div>
              <p class="text-xs text-muted mt-2 whitespace-pre-line">{{ faq.answer }}</p>
              <p v-if="faq.keywords" class="text-[11px] text-muted mt-2">关键词：{{ faq.keywords }}</p>
            </div>
            <div class="flex items-center gap-3 shrink-0">
              <button type="button" @click="toggleFaq(faq)" :aria-label="faq.enabled ? '停用此 FAQ' : '启用此 FAQ'"
                class="relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors"
                :class="faq.enabled ? 'bg-primary' : 'bg-camel/60'">
                <span class="inline-block h-4 w-4 transform rounded-full bg-on-primary transition"
                  :class="faq.enabled ? 'translate-x-6' : 'translate-x-1'"></span>
              </button>
              <button @click="editFaq(faq)" class="text-xs text-muted hover:text-accent-muted">编辑</button>
              <button @click="removeFaq(faq)" class="text-xs text-muted hover:text-accent-muted">删除</button>
            </div>
          </div>
          <p v-if="!faqs.length" class="text-sm text-muted text-center py-10">暂无常见问题，可在左侧新增</p>
        </div>
      </div>

      <!-- 操作审计（只读）：后台写操作自动留痕，按时间倒序，无删除/修改入口 -->
      <div v-if="tab === 'audit'" class="mt-8">
        <div class="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3 mb-5">
          <div>
            <h2 class="font-display text-lg font-semibold">操作审计</h2>
            <p class="text-xs text-muted mt-1">后台写操作自动留痕，按时间倒序；仅可查询，不提供删除或修改。</p>
          </div>
          <select v-model="auditAction" @change="applyAuditFilter"
            class="input-field !w-full sm:!w-auto !py-2 text-sm" aria-label="按动作筛选审计记录">
            <option value="">全部动作</option>
            <option v-for="opt in AUDIT_ACTION_OPTIONS" :key="opt.value" :value="opt.value">{{ opt.label }}</option>
          </select>
        </div>

        <div class="card-surface overflow-x-auto">
          <table v-if="auditLogs.length" class="w-full min-w-[720px] text-left text-sm">
            <thead class="border-b border-line text-[11px] uppercase tracking-wider text-muted">
              <tr>
                <th class="px-4 py-3 font-medium">时间</th>
                <th class="px-4 py-3 font-medium">管理员</th>
                <th class="px-4 py-3 font-medium">动作</th>
                <th class="px-4 py-3 font-medium">对象</th>
                <th class="px-4 py-3 font-medium">摘要</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="log in auditLogs" :key="log.id"
                class="border-b border-line/70 last:border-0 transition hover:bg-accent-soft/40">
                <td class="px-4 py-3 text-xs text-muted whitespace-nowrap">{{ formatAuditTime(log.createdAt) }}</td>
                <td class="px-4 py-3 text-xs">{{ log.adminUsername }}</td>
                <td class="px-4 py-3">
                  <span class="rounded-full bg-canvas text-accent-muted px-2.5 py-0.5 text-[11px]">{{ auditActionLabel(log.action) }}</span>
                </td>
                <td class="px-4 py-3 text-[11px] text-muted font-mono whitespace-nowrap" :title="log.targetId || ''">{{ auditTargetLabel(log.targetType, log.targetId) }}</td>
                <td class="px-4 py-3 text-xs text-ink">{{ log.summary }}</td>
              </tr>
            </tbody>
          </table>
          <div v-else-if="!auditLoading" class="px-6 py-14 text-center">
            <p class="text-3xl mb-3">📝</p>
            <h3 class="font-display text-lg font-semibold">还没有后台操作记录</h3>
            <p class="text-xs text-muted mt-2">完成一次后台操作（如新增图书、确认发货）后，记录会自动出现在这里。</p>
          </div>
          <p v-else class="text-sm text-muted text-center py-14">正在加载操作记录…</p>
        </div>

        <div class="flex flex-col sm:flex-row items-center justify-between gap-3 mt-5">
          <p class="text-xs text-muted">共 {{ auditTotalElements }} 条 · 第 {{ auditPage }} / {{ Math.max(1, auditTotalPages) }} 页</p>
          <div class="flex gap-2">
            <button type="button" class="btn-ghost !px-4 !py-2 text-xs" :disabled="auditLoading || auditPage <= 1"
              @click="changeAuditPage(-1)">上一页</button>
            <button type="button" class="btn-ghost !px-4 !py-2 text-xs"
              :disabled="auditLoading || auditPage >= auditTotalPages" @click="changeAuditPage(1)">下一页</button>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>
