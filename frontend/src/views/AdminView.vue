<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  AUDIT_ACTION_OPTIONS,
  ORDER_STATUS_LABELS,
  api,
  auditActionLabel,
  auditTargetLabel,
  coverUrl,
  formatCount,
  formatCurrency,
  formatDateTime,
  formatPrice,
  orderBadgeClass,
  orderEffectiveStatus,
  orderStatusLabel,
} from '@/api/client'
import type { AdminAuditLog, AdminOverview, AdminPreviewChapter, Book, BookImportResult, BookImportRow, Category, CoverCheckResult, CoverIssue, Faq, KbSearchResult, KnowledgeOverview, Order, OrderConfirmBatchResult, OrderStatus, StockAlert, ZeroResultKeyword } from '@/api/types'
import PaginationBar from '@/components/PaginationBar.vue'
import StockBadge from '@/components/StockBadge.vue'
import { useAuthStore } from '@/stores/auth'
import { usePreviewStore } from '@/stores/preview'
import { useToastStore } from '@/stores/toast'

type Tab = 'books' | 'stock' | 'categories' | 'orders' | 'faqs' | 'knowledge' | 'audit'
const tabGroups: { label: string; items: { key: Tab; label: string }[] }[] = [
  { label: '商品', items: [
    { key: 'books', label: '图书管理' },
    { key: 'stock', label: '库存预警' },
    { key: 'categories', label: '分类管理' },
  ] },
  { label: '交易', items: [{ key: 'orders', label: '订单管理' }] },
  { label: '内容', items: [
    { key: 'faqs', label: 'FAQ 管理' },
    { key: 'knowledge', label: '知识库' },
  ] },
  { label: '系统', items: [{ key: 'audit', label: '操作审计' }] },
]
const sidebarCollapsed = ref(false)
type OrderFilter = 'all' | OrderStatus
const orderTabs: { key: OrderFilter; label: string }[] = [
  { key: 'all', label: '全部' },
  { key: 'PENDING', label: '待发货' },
  { key: 'SHIPPED', label: '已发货' },
  { key: 'COMPLETED', label: '已完成' },
  { key: 'CANCELLED', label: '已取消' },
]
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()
const previewStore = usePreviewStore()
const tab = ref<Tab>('books')
const ADMIN_BOOK_PAGE_SIZE = 20
/** books 只保存当前页数据，不再承担全量书目缓存职责 */
const books = ref<Book[]>([])
const booksLoading = ref(false)
const bookLoadedOnce = ref(false)
/** 图书列表常驻加载错误：失败不伪装空库（与购物车第九轮同口径），无数据显错误块、有旧数据明示上次内容 */
const bookLoadError = ref('')
const bookPage = ref(1)
const bookTotalElements = ref(0)
const bookTotalPages = ref(0)
const bookCategoryId = ref('')
/** 关键词输入草稿：仅回车/搜索按钮/切换其它筛选时提交，不逐字发请求 */
const bookKeywordInput = ref('')
const bookAppliedKeyword = ref('')
const bookLowStockOnly = ref(false)
let bookListSeq = 0
const categories = ref<Category[]>([])
const categoriesLoadedOnce = ref(false)
const categoryLoadError = ref('')
let categoryListSeq = 0
const deletingCategoryId = ref<string | null>(null)
/** 删书/删 FAQ/FAQ 启停/单笔发货进行中标记：禁用对应按钮防连点重复请求（与删空分类/补货同口径） */
const deletingBookId = ref<string | null>(null)
const deletingFaqId = ref<string | null>(null)
const togglingFaqId = ref<string | null>(null)
const confirmingOrderId = ref<string | null>(null)
const editingCategoryId = ref<string | null>(null)
const categorySaving = ref(false)
const categoryEditForm = reactive({ name: '', description: '' })
/** 分类合并：mergingCategoryId 标记当前展开合并区的分类（同一时间至多一个），categoryMerging 为提交中防重标记 */
const mergingCategoryId = ref<string | null>(null)
const mergeTargetId = ref('')
const categoryMerging = ref(false)
/** 分类顺序调整中：非空表示正在移动的分类 id（请求期间禁用全部上移/下移按钮防重复点击） */
const movingCategoryId = ref<string | null>(null)
const mergeTargetOptions = computed(() => categories.value.filter(c => c.id !== mergingCategoryId.value))
const emptyCategoryCount = computed(() => categories.value.filter(c => c.bookCount === 0).length)
const ADMIN_ORDER_PAGE_SIZE = 10
/** orders 只保存运营台订单当前页数据；总数以服务端 totalElements 为准，概览统计走 /admin/overview 全量聚合不受分页影响 */
const orders = ref<Order[]>([])
const orderPage = ref(1)
const orderTotalElements = ref(0)
const orderTotalPages = ref(0)
const orderLoading = ref(false)
const orderLoadedOnce = ref(false)
const orderLoadError = ref('')
/** 订单关键词输入草稿：仅回车/搜索按钮提交，不逐字发请求；orderAppliedQ 为已生效关键词（导出亦用它） */
const orderKeywordInput = ref('')
const orderAppliedQ = ref('')
let orderListSeq = 0
const faqs = ref<Faq[]>([])
const FAQ_PAGE_SIZE = 10
const faqPage = ref(1)
const faqTotalElements = ref(0)
const faqTotalPages = ref(0)
const faqLoading = ref(false)
const faqLoadedOnce = ref(false)
const faqLoadError = ref('')
/** FAQ 关键词输入草稿：仅回车/搜索按钮提交；faqAppliedQ 为已生效关键词 */
const faqKeywordInput = ref('')
const faqAppliedQ = ref('')
/** 启停筛选：'' 全部（含停用）/ 'true' 启用中 / 'false' 已停用 */
const faqEnabledFilter = ref<'' | 'true' | 'false'>('')
let faqListSeq = 0
const hasFaqFilter = computed(() => faqAppliedQ.value !== '' || faqEnabledFilter.value !== '')
const stockAlerts = ref<StockAlert | null>(null)
const STOCK_PAGE_SIZE = 10
const stockPage = ref(1)
const stockLoading = ref(false)
const stockLoadedOnce = ref(false)
const stockLoadError = ref('')
/** 库存预警关键词输入草稿：仅回车/搜索按钮提交；stockAppliedQ 为已生效关键词 */
const stockKeywordInput = ref('')
const stockAppliedQ = ref('')
let stockListSeq = 0
const restockingId = ref<string | null>(null)
/** 每本预警书各自的补货数量输入，默认 10，提交前校验 1~9999 整数 */
const restockQty = reactive<Record<string, string>>({})
const lowStockCount = computed(() => stockAlerts.value?.total ?? 0)

// 后台数据概览：独立加载与错误态，概览接口失败只在概览区提示，绝不影响图书/订单等现有管理区。
const overview = ref<AdminOverview | null>(null)
const overviewLoading = ref(false)
const overviewError = ref('')
const chartMetric = ref<'orderCount' | 'revenue'>('orderCount')
const overviewStatuses: OrderStatus[] = ['PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED']
const statusBarClasses: Record<OrderStatus, string> = {
  PENDING: 'bg-accent-muted',
  SHIPPED: 'bg-accent-muted/60',
  COMPLETED: 'bg-brand',
  CANCELLED: 'bg-mist',
}

const overviewCards = computed(() => [
  { label: '今日订单', value: formatCount(overview.value?.todayOrderCount ?? 0), hint: '含已取消订单' },
  { label: '今日营收', value: formatCurrency(overview.value?.todayRevenue ?? 0), hint: '仅未取消订单' },
  { label: '累计订单', value: formatCount(overview.value?.totalOrderCount ?? 0), hint: '含已取消订单' },
  { label: '累计营收', value: formatCurrency(overview.value?.totalRevenue ?? 0), hint: '仅未取消订单' },
  { label: '图书数', value: formatCount(overview.value?.totalBookCount ?? 0), hint: '图书表总数' },
  { label: '用户数', value: formatCount(overview.value?.totalUserCount ?? 0), hint: '注册用户总数' },
])

const statusDistribution = computed(() => {
  const total = overview.value?.totalOrderCount ?? 0
  return overviewStatuses.map((s) => {
    const count = overview.value?.statusCounts?.[s] ?? 0
    const percent = total > 0 ? (count / total) * 100 : 0
    return { status: s, label: ORDER_STATUS_LABELS[s], count, percent }
  })
})

const chartMax = computed(() => (overview.value?.last7Days ?? []).reduce(
  (max, day) => Math.max(max, Number(day[chartMetric.value]) || 0), 0))
const hasChartData = computed(() => chartMax.value > 0)

function barHeightPercent(value: number): number {
  if (chartMax.value <= 0 || value <= 0) return 0
  return Math.max((value / chartMax.value) * 100, 5)
}

function chartBarLabel(value: number): string {
  return chartMetric.value === 'orderCount' ? formatCount(value) : formatCurrency(value)
}

let overviewSeq = 0
async function loadOverview() {
  // 请求序号：手动刷新与写操作后 loadAll 并发时只认最新，旧响应不覆盖新数据/新错误
  const seq = ++overviewSeq
  overviewLoading.value = true
  overviewError.value = ''
  try {
    const data = await api.getAdminOverview()
    if (seq !== overviewSeq) return
    overview.value = data
  } catch (e) {
    if (seq !== overviewSeq) return
    overviewError.value = e instanceof Error ? e.message : '数据概览暂时加载失败，请稍后重试'
  } finally {
    if (seq === overviewSeq) overviewLoading.value = false
  }
}

// 零结果搜索词报表：独立 loading / error / 空态，接口失败只在本区提示，绝不影响概览与下方管理功能。
const zeroResultDays = ref<7 | 30 | 90>(30)
const zeroResultDaysOptions: (7 | 30 | 90)[] = [7, 30, 90]
const zeroResultItems = ref<ZeroResultKeyword[]>([])
const zeroResultLoading = ref(false)
const zeroResultError = ref('')
let zeroResultSeq = 0

async function loadZeroResultKeywords() {
  const seq = ++zeroResultSeq
  zeroResultLoading.value = true
  zeroResultError.value = ''
  try {
    const list = await api.adminSearchZeroResults(zeroResultDays.value)
    if (seq !== zeroResultSeq) return
    zeroResultItems.value = Array.isArray(list) ? list : []
  } catch (e) {
    if (seq !== zeroResultSeq) return
    zeroResultItems.value = []
    zeroResultError.value = e instanceof Error ? e.message : '零结果搜索词暂时加载失败，请稍后重试'
  } finally {
    if (seq === zeroResultSeq) zeroResultLoading.value = false
  }
}

function selectZeroResultDays(days: 7 | 30 | 90) {
  if (zeroResultDays.value === days && !zeroResultError.value && !zeroResultLoading.value) return
  zeroResultDays.value = days
  loadZeroResultKeywords()
}

async function goToStockSection() {
  tab.value = 'stock'
  await nextTick()
  document.getElementById('admin-tabs-bar')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

const orderFilter = ref<OrderFilter>('all')
const exportingOrders = ref(false)
const editingBookId = ref<string | null>(null)
const editingFaqId = ref<string | null>(null)
// 图书保存与 FAQ 保存各用独立标记：此前共用 saving，存图书时 FAQ 钮也显示「保存中…」，
// 并发时先完成者的 finally 还会误清后者标记、放行重复提交。
const bookSaving = ref(false)
const faqSaving = ref(false)
const uploadingCover = ref(false)

// 操作审计（只读）：不提供删除/修改入口，动作枚举映射为人话中文标签，未知动作原样显示。
const auditLogs = ref<AdminAuditLog[]>([])
const auditPage = ref(1)
const auditPageSize = 10
const auditTotalElements = ref(0)
const auditTotalPages = ref(0)
const auditAction = ref('')
const auditKeywordInput = ref('')
const auditAppliedQ = ref('')
const auditLoadedOnce = ref(false)
const auditLoadError = ref('')
const auditLoading = ref(false)
let auditRequestSeq = 0

/** 审计搜索/动作/页码同步 URL query（auditQ/auditAction/auditPage），刷新可恢复、非法页码回退 1。 */
function parseAuditQuery() {
  const q = typeof route.query.auditQ === 'string' ? route.query.auditQ.trim() : ''
  const action = typeof route.query.auditAction === 'string' ? route.query.auditAction.trim() : ''
  const rawPage = typeof route.query.auditPage === 'string'
    ? Number.parseInt(route.query.auditPage, 10)
    : NaN
  return { q, action, page: Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1 }
}

function applyAuditQueryToState() {
  const parsed = parseAuditQuery()
  auditAppliedQ.value = parsed.q
  auditKeywordInput.value = parsed.q
  auditAction.value = parsed.action
  auditPage.value = parsed.page
}

function syncAuditQuery() {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (key !== 'auditQ' && key !== 'auditAction' && key !== 'auditPage' && typeof value === 'string') query[key] = value
  }
  if (auditAppliedQ.value) query.auditQ = auditAppliedQ.value
  if (auditAction.value) query.auditAction = auditAction.value
  if (auditPage.value > 1) query.auditPage = String(auditPage.value)
  void router.replace({ path: route.path, query })
}

const hasAuditFilter = computed(() => auditAppliedQ.value !== '' || auditAction.value !== '')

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

// ---- 后台表单字段级错误（第十轮）：校验与服务端字段错误贴字段下方胶囊，不只弹 toast ----
type FieldErrors = Record<string, string>
const bookErrors = reactive<FieldErrors>({})
const categoryErrors = reactive<FieldErrors>({})
const categoryEditErrors = reactive<FieldErrors>({})
const faqErrors = reactive<FieldErrors>({})
const previewErrors = reactive<FieldErrors>({})
/** 低库存补货数量错误按图书 id 存，每行独立贴行内 */
const restockErrors = reactive<FieldErrors>({})
/** 分类新增提交中标记：此前只有编辑态有守卫，连点可重复提交 */
const categoryCreating = ref(false)

function clearFieldErrors(errors: FieldErrors) {
  for (const k of Object.keys(errors)) delete errors[k]
}
function clearFieldError(errors: FieldErrors, field: string) {
  delete errors[field]
}
function focusField(id: string) {
  void nextTick(() => document.getElementById(id)?.focus())
}
/** 把本轮校验结果写入 errors 并聚焦第一个错误字段；无错误返回 true。 */
function applyFieldErrors(errors: FieldErrors, next: FieldErrors, focusIds: Record<string, string>): boolean {
  clearFieldErrors(errors)
  Object.assign(errors, next)
  const first = Object.keys(next)[0]
  if (!first) return true
  if (focusIds[first]) focusField(focusIds[first])
  return false
}
/**
 * 服务端错误按文案关键词归属到字段（规则 [关键词, 字段, 聚焦 id]，顺序即优先级）：
 * 归属成功贴字段并聚焦返回 true；无法归属（网络/5xx/权限）返回 false 由调用方 toast，不双报。
 */
function applyServerFieldError(errors: FieldErrors, e: unknown, rules: [string, string, string][]): boolean {
  const msg = e instanceof Error ? e.message : ''
  for (const [keyword, field, focusId] of rules) {
    if (msg.includes(keyword)) {
      clearFieldErrors(errors)
      errors[field] = msg
      focusField(focusId)
      return true
    }
  }
  return false
}

/** 分类列表独立加载：失败记常驻错误（分类页/导入提示区分加载失败与真空），保留旧列表不伪装「共 0 个分类」。 */
async function loadCategories() {
  const seq = ++categoryListSeq
  categoryLoadError.value = ''
  try {
    const c = await api.adminCategories()
    if (seq !== categoryListSeq) return
    categories.value = c
    categoriesLoadedOnce.value = true
    if (!bookForm.categoryId && c.length) bookForm.categoryId = c[0].id
  } catch (e) {
    if (seq !== categoryListSeq) return
    categoryLoadError.value = e instanceof Error ? e.message : '分类列表加载失败，请稍后重试'
  }
}

async function loadAll() {
  // 图书列表走独立分页/筛选加载（保留当前页与已生效筛选，内部自 catch）；概览与零结果词亦自 catch。
  const overviewPromise = loadOverview()
  const zeroResultPromise = loadZeroResultKeywords()
  const booksPromise = loadBooks()
  // 订单列表走独立分页加载（保留当前页/筛选/关键词，内部自 catch 保留旧列表），不与其它数据绑死
  const ordersPromise = loadOrders()
  // FAQ 列表走独立分页加载（保留当前页/搜索/启停筛选，内部自 catch 保留旧列表）
  const faqsPromise = loadFaqs()
  // 库存预警走独立分页加载（保留当前页/搜索，内部自 catch 保留旧列表，补货后页空自动回退）
  const stockPromise = loadLowStock()
  const categoriesPromise = loadCategories()
  await categoriesPromise
  await stockPromise
  await booksPromise
  await ordersPromise
  await faqsPromise
  await overviewPromise
  await zeroResultPromise
}

/** FAQ 搜索/启停/页码同步 URL query（faqQ/faqEnabled/faqPage），刷新可恢复、非法值回退。 */
function applyFaqQueryToState() {
  faqAppliedQ.value = typeof route.query.faqQ === 'string' ? route.query.faqQ.trim() : ''
  faqKeywordInput.value = faqAppliedQ.value
  const enabled = typeof route.query.faqEnabled === 'string' ? route.query.faqEnabled.trim() : ''
  faqEnabledFilter.value = enabled === 'true' || enabled === 'false' ? enabled : ''
  const rawPage = typeof route.query.faqPage === 'string'
    ? Number.parseInt(route.query.faqPage, 10)
    : NaN
  faqPage.value = Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1
}

function syncFaqQuery() {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (key !== 'faqQ' && key !== 'faqEnabled' && key !== 'faqPage' && typeof value === 'string') query[key] = value
  }
  if (faqAppliedQ.value) query.faqQ = faqAppliedQ.value
  if (faqEnabledFilter.value) query.faqEnabled = faqEnabledFilter.value
  if (faqPage.value > 1) query.faqPage = String(faqPage.value)
  void router.replace({ path: route.path, query })
}

/**
 * 后台 FAQ 分页加载：关键词 + 启停筛选 + 页码全走服务端，faqs 只存当前页。
 * 失败保留旧列表/旧总数只 toast；当前页变空且超出总页数时自动退到最后一页重拉。
 */
async function loadFaqs(targetPage: number = faqPage.value) {
  const seq = ++faqListSeq
  faqLoading.value = true
  faqLoadError.value = ''
  try {
    const res = await api.adminFaqs({
      page: targetPage,
      size: FAQ_PAGE_SIZE,
      q: faqAppliedQ.value,
      enabled: faqEnabledFilter.value === '' ? undefined : faqEnabledFilter.value === 'true',
    })
    if (seq !== faqListSeq) return
    if (res.items.length === 0 && targetPage > 1 && targetPage > res.totalPages) {
      await loadFaqs(Math.max(1, res.totalPages))
      return
    }
    faqs.value = res.items
    faqPage.value = res.page
    faqTotalElements.value = res.totalElements
    faqTotalPages.value = res.totalPages
    faqLoadedOnce.value = true
    syncFaqQuery()
  } catch (e) {
    if (seq !== faqListSeq) return
    faqLoadError.value = e instanceof Error ? e.message : '常见问题列表加载失败，请稍后重试'
  } finally {
    if (seq === faqListSeq) faqLoading.value = false
  }
}

function goFaqPage(target: number) {
  if (faqLoading.value || target < 1 || target > faqTotalPages.value || target === faqPage.value) return
  void loadFaqs(target)
}

function submitFaqSearch() {
  if (faqLoading.value) return
  faqAppliedQ.value = faqKeywordInput.value.trim()
  void loadFaqs(1)
}

function clearFaqSearch() {
  if (faqLoading.value) return
  faqKeywordInput.value = ''
  if (!faqAppliedQ.value) return
  faqAppliedQ.value = ''
  void loadFaqs(1)
}

function selectFaqEnabled(value: '' | 'true' | 'false') {
  if (faqLoading.value || faqEnabledFilter.value === value) return
  faqEnabledFilter.value = value
  void loadFaqs(1)
}

function clearFaqFilters() {
  if (faqLoading.value) return
  faqKeywordInput.value = ''
  faqAppliedQ.value = ''
  faqEnabledFilter.value = ''
  void loadFaqs(1)
}

/**
 * 运营台订单分页加载：状态筛选 + 关键词 + 页码全走服务端，orders 只存当前页、总数用真实 totalElements。
 * 失败保留旧列表/旧页码/旧总数只 toast 人话；当前页因发货等操作变空且 page>1 时自动退到最后一页重拉。
 */
async function loadOrders(targetPage: number = orderPage.value) {
  const seq = ++orderListSeq
  orderLoading.value = true
  orderLoadError.value = ''
  try {
    const res = await api.adminOrders({
      page: targetPage,
      size: ADMIN_ORDER_PAGE_SIZE,
      status: orderFilter.value === 'all' ? '' : orderFilter.value,
      q: orderAppliedQ.value,
    })
    if (seq !== orderListSeq) return
    if (res.items.length === 0 && targetPage > 1 && targetPage > res.totalPages) {
      await loadOrders(Math.max(1, res.totalPages))
      return
    }
    orders.value = res.items
    orderPage.value = res.page
    orderTotalElements.value = res.totalElements
    orderTotalPages.value = res.totalPages
    orderLoadedOnce.value = true
  } catch (e) {
    if (seq !== orderListSeq) return
    orderLoadError.value = e instanceof Error ? e.message : '订单列表加载失败，请稍后重试'
  } finally {
    if (seq === orderListSeq) orderLoading.value = false
  }
}

const hasOrderFilter = computed(() => orderFilter.value !== 'all' || orderAppliedQ.value !== '')

/** 切换状态胶囊：回第 1 页并清空已选（避免隐藏在其他筛选下的勾选单被误提交）。 */
function selectOrderFilter(filter: OrderFilter) {
  if (orderLoading.value || orderFilter.value === filter) return
  orderFilter.value = filter
  selectedOrderIds.value = []
  void loadOrders(1)
}

/** 显式触发搜索（回车/按钮）：回第 1 页并清空已选。 */
function submitOrderSearch() {
  if (orderLoading.value) return
  orderAppliedQ.value = orderKeywordInput.value.trim()
  selectedOrderIds.value = []
  void loadOrders(1)
}

function clearOrderSearch() {
  if (orderLoading.value) return
  orderKeywordInput.value = ''
  if (!orderAppliedQ.value) return
  orderAppliedQ.value = ''
  selectedOrderIds.value = []
  void loadOrders(1)
}

function clearOrderFilters() {
  if (orderLoading.value) return
  orderFilter.value = 'all'
  orderKeywordInput.value = ''
  orderAppliedQ.value = ''
  selectedOrderIds.value = []
  void loadOrders(1)
}

/** 翻页：清空已选（批量发货只作用于当前页），页码只在加载成功后更新，失败保留旧页。 */
function goOrderPage(target: number) {
  if (orderLoading.value || target < 1 || target > orderTotalPages.value || target === orderPage.value) return
  selectedOrderIds.value = []
  void loadOrders(target)
}

async function loadBooks(targetPage: number = bookPage.value) {
  const seq = ++bookListSeq
  booksLoading.value = true
  bookLoadError.value = ''
  try {
    const res = await api.adminBooks(
      targetPage,
      ADMIN_BOOK_PAGE_SIZE,
      bookCategoryId.value,
      bookAppliedKeyword.value,
      bookLowStockOnly.value,
    )
    if (seq !== bookListSeq) return
    books.value = res.items
    bookLoadedOnce.value = true
    bookPage.value = res.page
    bookTotalElements.value = res.totalElements
    bookTotalPages.value = res.totalPages
  } catch (e) {
    // 失败记常驻错误，不清空 books / 页码 / 分页计数，旧列表与旧页码原样保留不白屏、不伪装空库。
    if (seq !== bookListSeq) return
    bookLoadError.value = e instanceof Error ? e.message : '图书列表加载失败，请稍后重试'
  } finally {
    if (seq === bookListSeq) booksLoading.value = false
  }
}

function applyBookSearch() {
  if (booksLoading.value) return
  bookAppliedKeyword.value = bookKeywordInput.value.trim()
  void loadBooks(1)
}

function onBookCategoryChange(event: Event) {
  if (booksLoading.value) return
  bookCategoryId.value = (event.target as HTMLSelectElement).value
  bookAppliedKeyword.value = bookKeywordInput.value.trim()
  void loadBooks(1)
}

function onBookLowStockChange(event: Event) {
  if (booksLoading.value) return
  bookLowStockOnly.value = (event.target as HTMLInputElement).checked
  bookAppliedKeyword.value = bookKeywordInput.value.trim()
  void loadBooks(1)
}

function changeBookPage(delta: number) {
  if (booksLoading.value) return
  const next = bookPage.value + delta
  const maxPage = Math.max(1, bookTotalPages.value)
  if (next < 1 || next > maxPage || next === bookPage.value) return
  void loadBooks(next)
}

const bookEmptyState = computed(() => {
  const keywordOrLow = Boolean(bookAppliedKeyword.value) || bookLowStockOnly.value
  if (bookCategoryId.value && !keywordOrLow) {
    const name = categories.value.find(c => c.id === bookCategoryId.value)?.name
    return {
      title: '该分类暂无图书',
      hint: name ? `分类「${name}」下还没有图书，可切换「全部」查看其它分类。` : '可切换「全部」查看其它分类。',
    }
  }
  if (bookCategoryId.value || keywordOrLow) {
    return { title: '没有符合条件的图书', hint: '可更换关键词、切换分类或关闭「仅看低库存」后再试。' }
  }
  return { title: '书库暂无图书', hint: '可在左侧「添加新书」表单录入第一本图书。' }
})

// 初始批量数据每个组件实例只自动加载一次，防 watch / ensureSession 重复触发重复请求。
let initialLoadStarted = false

async function ensureAdminDataLoaded() {
  if (!auth.sessionReady || !auth.isAdmin || initialLoadStarted) return
  initialLoadStarted = true
  await loadAll()
}

onMounted(async () => {
  applyAuditQueryToState()
  applyFaqQueryToState()
  applyStockQueryToState()
  if (route.query.auditQ || route.query.auditAction || route.query.auditPage) tab.value = 'audit'
  else if (route.query.faqQ || route.query.faqEnabled || route.query.faqPage) tab.value = 'faqs'
  else if (route.query.lsQ || route.query.lsPage) tab.value = 'stock'
  await auth.ensureSession()
  await ensureAdminDataLoaded()
  if (tab.value === 'audit' && auth.isAdmin) void loadAuditLogs()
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
  const seq = ++auditRequestSeq
  auditLoading.value = true
  auditLoadError.value = ''
  try {
    const res = await api.adminAuditLogs({
      page: auditPage.value,
      size: auditPageSize,
      action: auditAction.value || undefined,
      q: auditAppliedQ.value || undefined,
    })
    if (seq !== auditRequestSeq) return
    // 页码超出总页数（如筛选后总数变少）：回退到最后一页重拉，不停在空页
    if (res.totalElements > 0 && res.items.length === 0 && auditPage.value > res.totalPages) {
      auditPage.value = Math.max(1, res.totalPages)
      syncAuditQuery()
      await loadAuditLogs()
      return
    }
    auditLogs.value = res.items
    auditTotalElements.value = res.totalElements
    auditTotalPages.value = res.totalPages
    auditLoadedOnce.value = true
  } catch (e) {
    if (seq !== auditRequestSeq) return
    // 失败保留旧列表/旧总数并记常驻错误，不白屏、不伪装「还没有操作记录」
    auditLoadError.value = e instanceof Error ? e.message : '操作审计加载失败，请稍后重试'
  } finally {
    if (seq === auditRequestSeq) auditLoading.value = false
  }
}

function goAuditPage(target: number) {
  if (auditLoading.value || target < 1 || target > auditTotalPages.value || target === auditPage.value) return
  auditPage.value = target
  syncAuditQuery()
  void loadAuditLogs()
}

function applyAuditFilter() {
  auditPage.value = 1
  syncAuditQuery()
  void loadAuditLogs()
}

/** 显式触发搜索（回车/点按钮，不逐键请求）：应用 q 并回第 1 页，可与动作筛选叠加。 */
function submitAuditSearch() {
  if (auditLoading.value) return
  auditAppliedQ.value = auditKeywordInput.value.trim()
  auditPage.value = 1
  syncAuditQuery()
  void loadAuditLogs()
}

function clearAuditSearch() {
  if (auditLoading.value) return
  auditKeywordInput.value = ''
  if (!auditAppliedQ.value) return
  auditAppliedQ.value = ''
  auditPage.value = 1
  syncAuditQuery()
  void loadAuditLogs()
}

function clearAuditFilters() {
  if (auditLoading.value) return
  auditKeywordInput.value = ''
  auditAppliedQ.value = ''
  auditAction.value = ''
  auditPage.value = 1
  syncAuditQuery()
  void loadAuditLogs()
}

function formatAuditTime(value: string): string {
  return formatDateTime(value)
}

// 切到「操作审计」/「库存预警」/「知识库」标签时拉取最新数据（含刚完成的后台操作/补货/试读维护）。
watch(tab, (value) => {
  if (value === 'audit') loadAuditLogs()
  if (value === 'stock') loadLowStock()
  if (value === 'knowledge') {
    void loadKnowledgeOverview()
    void initKnowledgePreviewBooks()
  }
})

/** 库存预警搜索/页码同步 URL query（lsQ/lsPage，与 faq/audit 参数互不覆盖），刷新可恢复、非法值回退。 */
function applyStockQueryToState() {
  stockAppliedQ.value = typeof route.query.lsQ === 'string' ? route.query.lsQ.trim() : ''
  stockKeywordInput.value = stockAppliedQ.value
  const rawPage = typeof route.query.lsPage === 'string'
    ? Number.parseInt(route.query.lsPage, 10)
    : NaN
  stockPage.value = Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1
}

function syncStockQuery() {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (key !== 'lsQ' && key !== 'lsPage' && typeof value === 'string') query[key] = value
  }
  if (stockAppliedQ.value) query.lsQ = stockAppliedQ.value
  if (stockPage.value > 1) query.lsPage = String(stockPage.value)
  void router.replace({ path: route.path, query })
}

/**
 * 后台低库存预警分页加载：关键词 + 页码全走服务端，stockAlerts.items 只存当前页，
 * 统计字段为服务端全量口径（不受 q/分页影响）。失败保留旧列表/旧统计只 toast；
 * 当前页因补货/编辑变空且超出总页数时自动退到最后一页重拉。
 */
async function loadLowStock(targetPage: number = stockPage.value) {
  const seq = ++stockListSeq
  stockLoading.value = true
  stockLoadError.value = ''
  try {
    const res = await api.lowStockAlerts({
      page: targetPage,
      size: STOCK_PAGE_SIZE,
      q: stockAppliedQ.value,
    })
    if (seq !== stockListSeq) return
    if (res.items.length === 0 && targetPage > 1 && targetPage > res.totalPages) {
      await loadLowStock(Math.max(1, res.totalPages))
      return
    }
    stockAlerts.value = res
    stockPage.value = res.page
    stockLoadedOnce.value = true
    for (const book of res.items) {
      if (restockQty[book.id] === undefined) restockQty[book.id] = '10'
    }
    syncStockQuery()
  } catch (e) {
    if (seq !== stockListSeq) return
    stockLoadError.value = e instanceof Error ? e.message : '低库存预警加载失败，请稍后重试'
  } finally {
    if (seq === stockListSeq) stockLoading.value = false
  }
}

function goStockPage(target: number) {
  const totalPages = stockAlerts.value?.totalPages ?? 0
  if (stockLoading.value || target < 1 || target > totalPages || target === stockPage.value) return
  void loadLowStock(target)
}

function submitStockSearch() {
  if (stockLoading.value) return
  stockAppliedQ.value = stockKeywordInput.value.trim()
  void loadLowStock(1)
}

function clearStockSearch() {
  if (stockLoading.value) return
  stockKeywordInput.value = ''
  if (!stockAppliedQ.value) return
  stockAppliedQ.value = ''
  void loadLowStock(1)
}

async function restockBook(book: Book) {
  if (restockingId.value !== null) return
  const raw = String(restockQty[book.id] ?? '10').trim()
  const quantity = Number(raw)
  if (!Number.isInteger(quantity) || quantity < 1 || quantity > 9999) {
    restockErrors[book.id] = '补货数量需填写 1 到 9999 之间的整数'
    focusField(`restock-qty-${book.id}`)
    return
  }
  delete restockErrors[book.id]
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
  clearFieldErrors(bookErrors)
  Object.assign(bookForm, { name: '', author: '', price: 0, stock: '', categoryId: categories.value[0]?.id || '', description: '', image: '' })
}

function editBook(book: Book) {
  editingBookId.value = book.id
  clearFieldErrors(bookErrors)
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

// ---- 封面健康检查（只读报告：不自动改数据、不自动生成/下载封面） ----
const coverCheckResult = ref<CoverCheckResult | null>(null)
const coverCheckLoading = ref(false)

async function runCoverCheck() {
  if (coverCheckLoading.value) return
  coverCheckLoading.value = true
  try {
    coverCheckResult.value = await api.coverCheck()
  } catch (e) {
    fail(e, '封面检查失败，请稍后重试')
  } finally {
    coverCheckLoading.value = false
  }
}

const editingIssueBookId = ref<string | null>(null)

/**
 * 封面检查覆盖全库图书：优先用当前页 books 直接载入；不在当前页时调用既有单本详情接口
 * 取回完整 Book 再进编辑表单，绝不为此把列表 size 拉回 100 绕过分页。
 */
async function editIssueBook(item: CoverIssue) {
  const local = books.value.find(b => b.id === item.bookId)
  if (local) {
    editBook(local)
    return
  }
  if (editingIssueBookId.value) return
  editingIssueBookId.value = item.bookId
  try {
    const book = await api.book(item.bookId)
    editBook(book)
  } catch (e) {
    fail(e, `《${item.bookName}》加载失败，可能已被删除，请稍后重试`)
  } finally {
    editingIssueBookId.value = null
  }
}

async function saveBook() {
  if (bookSaving.value || uploadingCover.value) return
  const name = bookForm.name.trim()
  const author = bookForm.author.trim()
  const price = Number(bookForm.price)
  const stockRaw = String(bookForm.stock).trim()
  const stock = stockRaw === '' ? null : Number(stockRaw)
  const next: FieldErrors = {}
  if (!name) next.name = '请输入书名'
  if (!author) next.author = '请输入作者'
  if (!Number.isFinite(price) || price <= 0) next.price = '价格必须大于 0'
  if (!bookForm.categoryId) next.categoryId = '请选择分类'
  if (stock !== null && (!Number.isInteger(stock) || stock < 0)) next.stock = '库存需填写非负整数，留空表示库存未知'
  if (!applyFieldErrors(bookErrors, next, {
    name: 'admin-book-name', author: 'admin-book-author', price: 'admin-book-price',
    categoryId: 'admin-book-category', stock: 'admin-book-stock',
  })) return
  bookSaving.value = true
  try {
    const payload = {
      name,
      author,
      price,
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
    if (!applyServerFieldError(bookErrors, e, [
      ['书名', 'name', 'admin-book-name'], ['作者', 'author', 'admin-book-author'],
      ['价格', 'price', 'admin-book-price'], ['分类', 'categoryId', 'admin-book-category'],
      ['库存', 'stock', 'admin-book-stock'], ['简介', 'description', 'admin-book-description'],
    ])) fail(e, '保存图书失败')
  } finally {
    bookSaving.value = false
  }
}

async function removeBook(id: string) {
  if (deletingBookId.value !== null) return
  if (!window.confirm('确定删除这本图书吗？已被订单引用的图书无法删除。')) return
  deletingBookId.value = id
  try {
    await api.deleteBook(id)
    toast.show('图书已删除')
    // 删掉当前页最后一本且不在第 1 页时回退一页，避免停在空页。
    if (books.value.length === 1 && bookPage.value > 1) bookPage.value -= 1
    await loadAll()
  } catch (e) {
    fail(e, '删除失败')
  } finally {
    deletingBookId.value = null
  }
}

async function uploadCover(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file || uploadingCover.value || bookSaving.value) return
  uploadingCover.value = true
  try {
    const res = await api.uploadCover(file)
    bookForm.image = res.filename
    toast.show('封面已上传，保存图书后生效')
  } catch (e) {
    fail(e, '封面上传失败')
  } finally {
    uploadingCover.value = false
    input.value = ''
  }
}

// ---- 后台图书批量导入（逐行校验 + dry-run 预检 + 部分成功报告） ----
const importCsv = ref('')
const importMode = ref<'dryRun' | 'import' | null>(null)
const importing = computed(() => importMode.value !== null)
const importResult = ref<BookImportResult | null>(null)
const importError = ref('')
const parseErrors = ref<string[]>([])
const downloadingImportTemplate = ref(false)
const downloadingImportTemplateExcel = ref(false)
const importFile = ref<File | null>(null)
const importFileInput = ref<HTMLInputElement | null>(null)
const dragOverImport = ref(false)
const importSource = ref<'file' | 'csv'>('csv')

const CSV_HEADERS = ['name', 'author', 'price', 'categoryName', 'stock', 'description', 'image']

/** 占位示例：明确标注为示例而非真实上架数据，分类名需店主替换为现有分类名后才可导入。 */
const EXAMPLE_CSV = [
  CSV_HEADERS.join(','),
  '示例占位书名A（非真实图书）,示例作者A,39.90,请替换为现有分类名,,这是一行示例简介可留空,',
  '"示例占位书名B（含,逗号）",示例作者B,59.00,请替换为现有分类名,10,"含英文逗号,的简介需用双引号包裹",',
].join('\n')

function fillImportExample() {
  importCsv.value = EXAMPLE_CSV
  importResult.value = null
  parseErrors.value = []
  importError.value = ''
}

function clearImportForm() {
  importCsv.value = ''
  importResult.value = null
  parseErrors.value = []
  importError.value = ''
}

interface CsvRecord {
  fields: string[]
  startLine: number
  raw: string
}

/**
 * CSV 词法解析（RFC 4180 子集）：
 * - 支持双引号包裹字段内含英文逗号、换行与 "" 转义双引号；
 * - 引号外空行（含纯空白行）自动跳过；
 * - 未闭合双引号记为解析错误（不静默截断）。
 */
function tokenizeCsv(text: string): { records: CsvRecord[]; errors: string[] } {
  const records: CsvRecord[] = []
  const errors: string[] = []
  let fields: string[] = []
  let field = ''
  let raw = ''
  let inQuotes = false
  let line = 1
  let recordStartLine = 1

  for (let i = 0; i < text.length; i++) {
    const ch = text.charAt(i)
    if (inQuotes) {
      raw += ch
      if (ch === '"') {
        if (text.charAt(i + 1) === '"') {
          field += '"'
          raw += '"'
          i++
        } else {
          inQuotes = false
        }
      } else {
        field += ch
        if (ch === '\n') line++
        else if (ch === '\r' && text.charAt(i + 1) !== '\n') line++
      }
      continue
    }

    if (ch === '"' && field.trim() === '') {
      inQuotes = true
      field = ''
      raw += ch
    } else if (ch === ',') {
      fields.push(field)
      field = ''
      raw += ch
    } else if (ch === '\r' || ch === '\n') {
      fields.push(field)
      if (raw.trim() !== '') records.push({ fields, startLine: recordStartLine, raw })
      if (ch === '\r' && text.charAt(i + 1) === '\n') i++
      fields = []
      field = ''
      raw = ''
      line++
      recordStartLine = line
    } else {
      field += ch
      raw += ch
    }
  }

  if (inQuotes) {
    errors.push(`CSV 第 ${recordStartLine} 行（含表头）起存在未闭合的双引号，请检查引号配对`)
  }
  fields.push(field)
  if (raw.trim() !== '') records.push({ fields, startLine: recordStartLine, raw })
  return { records, errors }
}

/** 可解析为有限数字则转 number（空串转 null），否则保留原始字符串交后端按行报错，避免 JSON NaN/Infinity 歧义。 */
function csvCellNumber(raw: string): number | string | null {
  const t = raw.trim()
  if (!t) return null
  const n = Number(t)
  return Number.isFinite(n) ? n : t
}

/**
 * 解析口径：表头大小写不敏感（去 BOM 与首尾空格）；数据行列数与表头不一致、引号未闭合或表头缺必需列
 * 都会列入 errors 并阻止提交（明确提示哪行解析失败，绝不静默丢行）。也可选带 categoryId 列。
 */
function parseBookImportCsv(text: string): { rows: BookImportRow[]; errors: string[] } {
  const { records, errors } = tokenizeCsv(text)
  const [headerRecord, ...dataRecords] = records
  if (!headerRecord) {
    return { rows: [], errors: ['CSV 内容为空，请粘贴包含表头的 CSV 文本'] }
  }
  const headers = headerRecord.fields.map((h, idx) => {
    // 0xfeff 为 UTF-8 BOM 首字符编码：显式判断去除，兼容带 BOM 的 Excel/编辑器粘贴文本
    const clean = idx === 0 && h.charCodeAt(0) === 0xfeff ? h.slice(1) : h
    return clean.trim().toLowerCase()
  })
  const colIndex = (key: string) => headers.indexOf(key)
  const missingRequired = ['name', 'author', 'price'].filter(k => colIndex(k) < 0)
  if (colIndex('categoryname') < 0 && colIndex('categoryid') < 0) missingRequired.push('categoryName')
  if (missingRequired.length) {
    errors.push(`表头缺少必需列：${missingRequired.join('、')}（标准表头：${CSV_HEADERS.join(',')}，大小写不敏感）`)
    return { rows: [], errors }
  }

  const expectedCols = headers.length
  const rows: BookImportRow[] = []
  for (const rec of dataRecords) {
    if (rec.fields.length !== expectedCols) {
      errors.push(`CSV 第 ${rec.startLine} 行（含表头）列数不对：期望 ${expectedCols} 列，实际 ${rec.fields.length} 列；若字段含英文逗号请用双引号包裹`)
      continue
    }
    const cell = (key: string): string => {
      const idx = colIndex(key)
      return idx >= 0 ? (rec.fields[idx] ?? '') : ''
    }
    rows.push({
      name: cell('name').trim(),
      author: cell('author').trim(),
      price: csvCellNumber(cell('price')),
      categoryName: cell('categoryname').trim() || null,
      categoryId: cell('categoryid').trim() || null,
      stock: csvCellNumber(cell('stock')),
      description: cell('description').trim() || null,
      image: cell('image').trim() || null,
    })
  }
  return { rows, errors }
}

async function runImport(dryRun: boolean) {
  if (importing.value) return
  importSource.value = 'csv'
  importError.value = ''
  parseErrors.value = []
  importResult.value = null

  const parsed = parseBookImportCsv(importCsv.value)
  if (parsed.errors.length) {
    parseErrors.value = parsed.errors
    toast.show('CSV 解析未通过，请按提示修正后重试（本次未提交）', 'error')
    return
  }
  if (!parsed.rows.length) {
    parseErrors.value = ['未解析到有效数据行（空行已跳过），请至少粘贴 1 行数据（单次 1~200 行）']
    toast.show('CSV 中没有可提交的数据行', 'error')
    return
  }
  if (parsed.rows.length > 200) {
    parseErrors.value = [`单次最多提交 200 行数据（当前解析出 ${parsed.rows.length} 行），请分批粘贴提交`]
    toast.show('超过单次 200 行上限，请分批提交', 'error')
    return
  }

  importMode.value = dryRun ? 'dryRun' : 'import'
  try {
    const res = await api.importBooks({ dryRun, books: parsed.rows })
    importResult.value = res
    toast.show(dryRun
      ? `预检完成：通过 ${res.successCount} 行、未通过 ${res.failureCount} 行（未落库）`
      : `导入完成：成功 ${res.successCount} 行、跳过 ${res.failureCount} 行`)
    if (!dryRun && res.successCount > 0) {
      // 复用现有 loadAll：同步刷新图书列表、概览、低库存与分类等。
      await loadAll()
    }
  } catch (e) {
    importError.value = e instanceof Error ? e.message : '批量导入请求失败，请稍后重试'
    fail(e, '批量导入请求失败，请稍后重试')
  } finally {
    importMode.value = null
  }
}

/** 选择/拖入导入文件：只收 .xlsx/.csv，.xls 人话提示另存；大小上限与后端 multipart 5MB 对齐。 */
function pickImportFile(file: File | null | undefined) {
  if (!file) return
  const lower = file.name.toLowerCase()
  if (lower.endsWith('.xls') && !lower.endsWith('.xlsx')) {
    toast.show('暂不支持老版 .xls：请另存为 .xlsx 后再导入', 'error')
    return
  }
  if (!lower.endsWith('.xlsx') && !lower.endsWith('.csv')) {
    toast.show('只支持 .xlsx 或 .csv 文件，请下载模板后按模板填写', 'error')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    toast.show('文件超过 5MB，请拆分后再导入', 'error')
    return
  }
  importFile.value = file
  importResult.value = null
  importError.value = ''
  parseErrors.value = []
}

function onImportFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  pickImportFile(input.files?.[0])
  input.value = ''
}

function onImportDrop(event: DragEvent) {
  dragOverImport.value = false
  pickImportFile(event.dataTransfer?.files?.[0])
}

function clearImportFile() {
  importFile.value = null
  importResult.value = null
  importError.value = ''
}

/** 文件一键导入入库：dryRun 预检不落库；报告行号为文件实际行号（含表头）。 */
async function runImportFile(dryRun: boolean) {
  if (importing.value) return
  if (!importFile.value) {
    toast.show('请先选择或拖入 .xlsx / .csv 文件', 'error')
    return
  }
  importSource.value = 'file'
  importError.value = ''
  parseErrors.value = []
  importResult.value = null
  importMode.value = dryRun ? 'dryRun' : 'import'
  try {
    const res = await api.importBooksFile(importFile.value, dryRun)
    importResult.value = res
    toast.show(dryRun
      ? `文件预检完成：通过 ${res.successCount} 行、未通过 ${res.failureCount} 行（未落库）`
      : `一键导入完成：成功 ${res.successCount} 行、跳过 ${res.failureCount} 行`)
    if (!dryRun && res.successCount > 0) {
      await loadAll()
    }
  } catch (e) {
    importError.value = e instanceof Error ? e.message : '文件导入请求失败，请稍后重试'
    fail(e, '文件导入请求失败，请稍后重试')
  } finally {
    importMode.value = null
  }
}

async function saveCategory() {
  if (categoryCreating.value) return
  const name = categoryForm.name.trim()
  const description = categoryForm.description.trim()
  if (!applyFieldErrors(categoryErrors, name ? {} : { name: '请输入分类名称' },
    { name: 'admin-category-name' })) return
  categoryCreating.value = true
  try {
    await api.createCategory(name, description)
    categoryForm.name = ''
    categoryForm.description = ''
    clearFieldErrors(categoryErrors)
    toast.show('分类已添加')
    await loadAll()
  } catch (e) {
    if (!applyServerFieldError(categoryErrors, e, [['分类', 'name', 'admin-category-name']])) {
      fail(e, '添加分类失败')
    }
  } finally {
    categoryCreating.value = false
  }
}

/**
 * 进入分类编辑态：同一时间只编辑一个分类（共用 editingCategoryId 与一份 categoryEditForm）。
 * 切换点击另一张卡片的「编辑」时，直接用该分类现值覆盖表单并改 editingCategoryId，
 * 因此前一个分类未保存的修改会被直接丢弃（明确采用「切换即丢弃未保存输入」口径）。
 */
function startEditCategory(category: Category) {
  if (categorySaving.value || categoryMerging.value) return
  mergingCategoryId.value = null
  mergeTargetId.value = ''
  editingCategoryId.value = category.id
  clearFieldErrors(categoryEditErrors)
  categoryEditForm.name = category.name
  categoryEditForm.description = category.description ?? ''
}

function cancelEditCategory() {
  if (categorySaving.value) return
  editingCategoryId.value = null
  clearFieldErrors(categoryEditErrors)
  categoryEditForm.name = ''
  categoryEditForm.description = ''
}

async function saveEditedCategory() {
  if (categorySaving.value || !editingCategoryId.value) return
  const name = categoryEditForm.name.trim()
  const description = categoryEditForm.description.trim()
  if (!applyFieldErrors(categoryEditErrors, name ? {} : { name: '请输入分类名称' },
    { name: `category-edit-name-${editingCategoryId.value}` })) return
  const id = editingCategoryId.value
  categorySaving.value = true
  try {
    await api.updateCategory(id, { name, description })
    toast.show(`分类「${name}」已更新`)
    editingCategoryId.value = null
    clearFieldErrors(categoryEditErrors)
    categoryEditForm.name = ''
    categoryEditForm.description = ''
    await loadAll()
  } catch (e) {
    // 失败不退出编辑态、不刷新覆盖表单：保留用户已填内容，字段错误贴名称、其余 toast 后端人话。
    if (!applyServerFieldError(categoryEditErrors, e,
      [['分类', 'name', `category-edit-name-${id}`]])) {
      fail(e, '保存分类失败，请稍后重试')
    }
  } finally {
    categorySaving.value = false
  }
}

/**
 * 进入分类合并态：同一时间只展开一个分类的合并区，与编辑态互斥（打开合并区即关闭编辑态，
 * 与编辑态切换「切换即丢弃未保存输入」口径一致）。再点一次当前卡片的「收起合并」可收起。
 */
function startMergeCategory(category: Category) {
  if (categoryMerging.value || categorySaving.value || deletingCategoryId.value !== null
      || categories.value.length <= 1) return
  if (mergingCategoryId.value === category.id) {
    cancelMergeCategory()
    return
  }
  editingCategoryId.value = null
  categoryEditForm.name = ''
  categoryEditForm.description = ''
  mergingCategoryId.value = category.id
  mergeTargetId.value = ''
}

function cancelMergeCategory() {
  if (categoryMerging.value) return
  mergingCategoryId.value = null
  mergeTargetId.value = ''
}

async function submitMergeCategory(source: Category) {
  if (categoryMerging.value || categorySaving.value) return
  if (categories.value.length <= 1) {
    toast.show('当前只有一个分类，无法合并到其他分类', 'error')
    return
  }
  const target = categories.value.find(c => c.id === mergeTargetId.value && c.id !== source.id)
  if (!target) {
    toast.show('请选择要合并到的目标分类', 'error')
    return
  }
  if (!window.confirm(`确定将源分类「${source.name}」（${source.bookCount} 本书）合并到目标分类「${target.name}」（当前 ${target.bookCount} 本书）吗？源分类下的全部图书将移到目标分类，源分类将被删除且不可恢复。`)) return

  categoryMerging.value = true
  try {
    const res = await api.mergeCategory(source.id, target.id)
    toast.show(`已将「${res.sourceName}」合并到「${res.targetCategory.name}」，迁移 ${res.movedCount} 本书`)
    mergingCategoryId.value = null
    mergeTargetId.value = ''
    await loadAll()
  } catch (e) {
    // 失败不退出合并态、不清空已选目标分类：toast 展示后端人话 message 供修改后重试。
    fail(e, '合并分类失败，请稍后重试')
  } finally {
    categoryMerging.value = false
  }
}

/** 仅空分类入口可达；后端仍会在同事务内复查本数，有书并发变更时返回 409 人话并原样拒绝。 */
async function removeEmptyCategory(category: Category) {
  if (category.bookCount > 0 || deletingCategoryId.value !== null || categoryMerging.value) return
  if (!window.confirm(`确定删除空分类「${category.name}」吗？该分类当前 0 本书，删除后不可恢复。`)) return
  deletingCategoryId.value = category.id
  try {
    await api.deleteCategory(category.id)
    toast.show(`空分类「${category.name}」已删除`)
    await loadAll()
  } catch (e) {
    fail(e, '删除空分类失败，请稍后重试')
  } finally {
    deletingCategoryId.value = null
  }
}

/**
 * 上移/下移分类：只请求移动接口后重新拉取一次共享的 categories（不另拉一份、不动其它列表）。
 * 图书表单分类下拉、图书筛选/导出下拉、合并目标下拉（mergeTargetOptions）均直接消费这同一个 categories，刷新后顺序自动一致。
 * 失败只 toast 后端人话 message，不修改 categories，旧列表原样保留不白屏。
 */
async function moveCategory(category: Category, direction: 'up' | 'down') {
  if (movingCategoryId.value !== null) return
  const index = categories.value.findIndex(c => c.id === category.id)
  if (index < 0) return
  if (direction === 'up' && index === 0) return
  if (direction === 'down' && index === categories.value.length - 1) return

  movingCategoryId.value = category.id
  try {
    await api.moveCategory(category.id, direction)
    categories.value = await api.adminCategories()
    toast.show(direction === 'up' ? `分类「${category.name}」已上移` : `分类「${category.name}」已下移`)
  } catch (e) {
    fail(e, '调整分类顺序失败，请稍后重试')
  } finally {
    movingCategoryId.value = null
  }
}

async function confirmOrder(id: string) {
  if (confirmingOrderId.value !== null || batchConfirming.value) return
  confirmingOrderId.value = id
  try {
    await api.confirmOrder(id)
    toast.show('已确认发货')
    await loadAll()
  } catch (e) {
    fail(e, '确认发货失败')
    await loadAll()
  } finally {
    confirmingOrderId.value = null
  }
}

/** 触发浏览器保存 Blob（订单导出与导入模板共用），1s 后回收 ObjectURL。 */
function saveBlobAsFile(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}

/** 下载 CSV 导入模板：复用 downloadCsv 带鉴权拉 Blob，失败走现有 fail/toast 人话提示。 */
async function downloadImportTemplate() {
  if (downloadingImportTemplate.value) return
  downloadingImportTemplate.value = true
  try {
    const res = await api.downloadBookImportTemplate()
    saveBlobAsFile(res.blob, res.filename || 'book-import-template.csv')
    toast.show('CSV 模板已下载，请把 categoryName 替换为现有分类名并修改示例后再导入')
  } catch (e) {
    fail(e, '模板下载失败，请稍后重试')
  } finally {
    downloadingImportTemplate.value = false
  }
}

/** 下载 Excel 导入模板（说明 sheet + 分类下拉 + 校验），失败走 fail/toast 人话。 */
async function downloadImportTemplateExcel() {
  if (downloadingImportTemplateExcel.value) return
  downloadingImportTemplateExcel.value = true
  try {
    const res = await api.downloadBookImportTemplateExcel()
    saveBlobAsFile(res.blob, res.filename || 'book-import-template.xlsx')
    toast.show('Excel 模板已下载：看「填写说明」，在「图书导入」表第 4 行起填写')
  } catch (e) {
    fail(e, 'Excel 模板下载失败，请稍后重试')
  } finally {
    downloadingImportTemplateExcel.value = false
  }
}

// ---- 图书 CSV 导出（按分类 + 可选关键词，与公开书目搜索同口径） ----
const exportBookCategoryId = ref('')
const exportBookKeyword = ref('')
const exportingBooks = ref(false)

/** 按所选分类与可选关键词导出图书 CSV：复用 saveBlobAsFile，导出中禁用防重，失败 toast 后端人话。 */
async function exportBooks() {
  if (exportingBooks.value) return
  exportingBooks.value = true
  const selectedCategory = categories.value.find(c => c.id === exportBookCategoryId.value)
  const categoryLabel = selectedCategory ? selectedCategory.name : '全部分类'
  const categoryId = exportBookCategoryId.value
  const q = exportBookKeyword.value.trim()
  try {
    const res = await api.exportAdminBooks({
      ...(categoryId ? { categoryId } : {}),
      ...(q ? { q } : {}),
    })
    saveBlobAsFile(res.blob, res.filename || 'books.csv')
    if (res.truncated) {
      toast.show(`「${categoryLabel}」图书 CSV 已导出（仅导出前 5000 本，请缩小筛选范围）`)
    } else {
      toast.show(`「${categoryLabel}」图书 CSV 导出完成`)
    }
  } catch (e) {
    fail(e, '图书导出失败，请稍后重试')
  } finally {
    exportingBooks.value = false
  }
}

/** 按当前订单筛选导出 CSV：带 Bearer fetch Blob 后触发浏览器下载，防重复点击、失败不白屏。 */
async function exportOrders() {
  if (exportingOrders.value) return
  exportingOrders.value = true
  try {
    const current = orderFilter.value
    // 导出按当前已生效筛选 + 关键词（不分页），与列表同一口径
    const res = await api.exportAdminOrders({
      ...(current === 'all' ? {} : { status: current }),
      ...(orderAppliedQ.value ? { q: orderAppliedQ.value } : {}),
    })
    saveBlobAsFile(res.blob, res.filename || 'orders.csv')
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
  clearFieldErrors(faqErrors)
  Object.assign(faqForm, { question: '', answer: '', keywords: '', sortOrder: 0, enabled: true })
}

function editFaq(faq: Faq) {
  editingFaqId.value = faq.id
  clearFieldErrors(faqErrors)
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
  if (faqSaving.value) return
  const question = faqForm.question.trim()
  const answer = faqForm.answer.trim()
  const next: FieldErrors = {}
  if (!question) next.question = '请输入常见问题的问题'
  else if (question.length > 200) next.question = '问题不能超过 200 个字'
  if (!answer) next.answer = '请输入常见问题的回答'
  else if (answer.length > 2000) next.answer = '回答不能超过 2000 个字'
  if (!applyFieldErrors(faqErrors, next,
    { question: 'admin-faq-question', answer: 'admin-faq-answer' })) return
  faqSaving.value = true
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
    if (!applyServerFieldError(faqErrors, e, [
      ['问题', 'question', 'admin-faq-question'], ['回答', 'answer', 'admin-faq-answer'],
      ['关键词', 'keywords', 'admin-faq-keywords'],
    ])) fail(e, '保存常见问题失败')
  } finally {
    faqSaving.value = false
  }
}

async function toggleFaq(faq: Faq) {
  if (togglingFaqId.value !== null || deletingFaqId.value !== null) return
  togglingFaqId.value = faq.id
  try {
    await api.setFaqEnabled(faq.id, !faq.enabled)
    toast.show(faq.enabled ? '常见问题已停用' : '常见问题已启用')
    await loadAll()
  } catch (e) {
    fail(e, '更新启用状态失败')
  } finally {
    togglingFaqId.value = null
  }
}

async function removeFaq(faq: Faq) {
  if (deletingFaqId.value !== null || togglingFaqId.value !== null) return
  if (!window.confirm(`确定删除「${faq.question}」吗？删除后 AI 聊天与知识库检索将不再显示它。`)) return
  deletingFaqId.value = faq.id
  try {
    await api.deleteFaq(faq.id)
    if (editingFaqId.value === faq.id) resetFaqForm()
    toast.show('常见问题已删除')
    await loadAll()
  } catch (e) {
    fail(e, '删除失败')
  } finally {
    deletingFaqId.value = null
  }
}

// ---- 知识库维护：概览统计 + 检索测试 + FAQ 入口 + 试读章节 CRUD（全部走 @RequireAdmin 后端接口） ----
const kbOverview = ref<KnowledgeOverview | null>(null)
const kbOverviewLoading = ref(false)
const kbOverviewError = ref('')
let kbOverviewSeq = 0

async function loadKnowledgeOverview() {
  const seq = ++kbOverviewSeq
  kbOverviewLoading.value = true
  kbOverviewError.value = ''
  try {
    const data = await api.adminKnowledgeOverview()
    if (seq !== kbOverviewSeq) return
    kbOverview.value = data
  } catch (e) {
    if (seq !== kbOverviewSeq) return
    kbOverviewError.value = e instanceof Error ? e.message : '知识库概览加载失败，请稍后重试'
  } finally {
    if (seq === kbOverviewSeq) kbOverviewLoading.value = false
  }
}

const kbTestQuery = ref('')
const kbTestLoading = ref(false)
const kbTestResult = ref<KbSearchResult | null>(null)
const kbTestError = ref('')
let kbTestSeq = 0

async function runKnowledgeSearch(preset?: string) {
  const q = (preset ?? kbTestQuery.value).trim()
  if (!q) {
    toast.show('请输入要测试的检索关键词', 'error')
    return
  }
  if (preset !== undefined) kbTestQuery.value = q
  const seq = ++kbTestSeq
  kbTestLoading.value = true
  kbTestError.value = ''
  try {
    const res = await api.kbSearch(q, 10)
    if (seq !== kbTestSeq) return
    kbTestResult.value = res
  } catch (e) {
    if (seq !== kbTestSeq) return
    kbTestResult.value = null
    kbTestError.value = e instanceof Error ? e.message : '知识库检索测试失败，请稍后重试'
  } finally {
    if (seq === kbTestSeq) kbTestLoading.value = false
  }
}

const previewBookOptions = ref<Book[]>([])
const previewBookKeyword = ref('')
const previewBookId = ref('')
const previewBookLoading = ref(false)
const previewChapters = ref<AdminPreviewChapter[]>([])
const previewChaptersLoading = ref(false)
const previewChaptersError = ref('')
const previewSaving = ref(false)
const previewDeletingId = ref<string | null>(null)
const editingPreviewId = ref<string | null>(null)
const previewForm = reactive({ chapterNo: 1, title: '', content: '' })
let previewBookSeq = 0
let previewListSeq = 0

const previewBookTitle = computed(() =>
  previewBookOptions.value.find(b => b.id === previewBookId.value)?.name || '')

const suggestedNextChapterNo = computed(() =>
  previewChapters.value.reduce((max, row) => Math.max(max, row.chapterNo), 0) + 1)

function resetPreviewForm() {
  editingPreviewId.value = null
  clearFieldErrors(previewErrors)
  previewForm.chapterNo = suggestedNextChapterNo.value
  previewForm.title = ''
  previewForm.content = ''
}

async function loadPreviewChapters() {
  const bookId = previewBookId.value
  const seq = ++previewListSeq
  if (!bookId) {
    previewChapters.value = []
    previewChaptersError.value = ''
    previewChaptersLoading.value = false
    return
  }
  previewChaptersLoading.value = true
  previewChaptersError.value = ''
  try {
    const rows = await api.adminPreviewChapters(bookId)
    if (seq !== previewListSeq) return
    previewChapters.value = rows
  } catch (e) {
    if (seq !== previewListSeq) return
    previewChapters.value = []
    previewChaptersError.value = e instanceof Error ? e.message : '试读章节加载失败，请稍后重试'
  } finally {
    if (seq === previewListSeq) previewChaptersLoading.value = false
  }
}

async function searchPreviewBookOptions(keepSelection = false) {
  const seq = ++previewBookSeq
  previewBookLoading.value = true
  try {
    const kw = previewBookKeyword.value.trim()
    const res = await api.books({ page: 1, size: 50, ...(kw ? { q: kw } : {}) })
    if (seq !== previewBookSeq) return
    previewBookOptions.value = res.items
    const stillPresent = keepSelection && res.items.some(b => b.id === previewBookId.value)
    if (!stillPresent) {
      previewBookId.value = res.items[0]?.id || ''
      await loadPreviewChapters()
      resetPreviewForm()
    }
  } catch (e) {
    if (seq === previewBookSeq) fail(e, '候选图书加载失败，请稍后重试')
  } finally {
    if (seq === previewBookSeq) previewBookLoading.value = false
  }
}

async function initKnowledgePreviewBooks() {
  if (!previewBookOptions.value.length) {
    await searchPreviewBookOptions(false)
  } else {
    await loadPreviewChapters()
  }
}

async function onPreviewBookSelect() {
  await loadPreviewChapters()
  resetPreviewForm()
}

function editPreviewChapter(row: AdminPreviewChapter) {
  editingPreviewId.value = row.id
  clearFieldErrors(previewErrors)
  previewForm.chapterNo = row.chapterNo
  previewForm.title = row.title
  previewForm.content = row.content
}

async function savePreviewChapter() {
  if (previewSaving.value) return
  const bookId = previewBookId.value
  const chapterNo = Number(previewForm.chapterNo)
  const title = previewForm.title.trim()
  const content = previewForm.content.trim()
  const next: FieldErrors = {}
  if (!bookId) next.bookId = '请先选择要维护试读的图书'
  if (!Number.isInteger(chapterNo) || chapterNo < 1) next.chapterNo = '章序必须为不小于 1 的整数'
  if (!title) next.title = '请输入章节标题'
  else if (title.length > 200) next.title = '章节标题不能超过 200 个字'
  if (!content) next.content = '请输入章节试读正文'
  else if (content.length > 20000) next.content = '章节试读正文不能超过 20000 个字'
  if (!applyFieldErrors(previewErrors, next, {
    bookId: 'preview-book-select', chapterNo: 'admin-preview-chapter-no',
    title: 'admin-preview-title', content: 'admin-preview-content',
  })) return
  previewSaving.value = true
  try {
    const payload = { chapterNo, title, content }
    if (editingPreviewId.value) {
      await api.updatePreviewChapter(bookId, editingPreviewId.value, payload)
      toast.show(`《${previewBookTitle.value || '该书'}》试读章节已更新`)
    } else {
      await api.createPreviewChapter(bookId, payload)
      toast.show(`《${previewBookTitle.value || '该书'}》试读章节已新增`)
    }
    await loadPreviewChapters()
    resetPreviewForm()
    await Promise.all([loadKnowledgeOverview(), previewStore.refresh()])
  } catch (e) {
    if (!applyServerFieldError(previewErrors, e, [
      ['章序', 'chapterNo', 'admin-preview-chapter-no'], ['正文', 'content', 'admin-preview-content'],
      ['标题', 'title', 'admin-preview-title'], ['图书', 'bookId', 'preview-book-select'],
    ])) fail(e, '保存试读章节失败')
  } finally {
    previewSaving.value = false
  }
}

async function removePreviewChapter(row: AdminPreviewChapter) {
  if (previewDeletingId.value) return
  if (!window.confirm(`确定删除第 ${row.chapterNo} 章「${row.title}」吗？删除后前台试读与知识库检索会立即停止展示该章节。`)) return
  previewDeletingId.value = row.id
  try {
    await api.deletePreviewChapter(row.bookId, row.id)
    if (editingPreviewId.value === row.id) resetPreviewForm()
    toast.show(`第 ${row.chapterNo} 章试读已删除`)
    await loadPreviewChapters()
    resetPreviewForm()
    await Promise.all([loadKnowledgeOverview(), previewStore.refresh()])
  } catch (e) {
    fail(e, '删除试读章节失败')
  } finally {
    previewDeletingId.value = null
  }
}

// orders 已是服务端按状态+关键词筛好的当前页，不再前端二次过滤；概览统计不依赖本列表
const filteredOrders = computed(() => orders.value)

// ---- 后台订单批量确认发货（仅 PENDING 可勾选；部分失败逐单持久展示） ----
const selectedOrderIds = ref<string[]>([])
const batchConfirming = ref(false)
const batchResult = ref<OrderConfirmBatchResult | null>(null)
const pagePendingOrders = computed(() =>
  orders.value.filter(o => orderEffectiveStatus(o) === 'PENDING'))
const failedBatchItems = computed(() =>
  (batchResult.value?.results ?? []).filter(item => item.outcome === 'FAILED'))

/** 列表刷新（如单笔发货或他人并发流转）后同步剔除已不再处于 PENDING 的已选 id。 */
watch(orders, (list) => {
  const pendingIds = new Set(list.filter(o => orderEffectiveStatus(o) === 'PENDING').map(o => o.id))
  selectedOrderIds.value = selectedOrderIds.value.filter(id => pendingIds.has(id))
})

/** 全选只作用于当前页的 PENDING 订单，不混入其他状态、也不跨页。 */
function selectCurrentPending() {
  if (batchConfirming.value) return
  const merged = new Set(selectedOrderIds.value)
  for (const order of pagePendingOrders.value) merged.add(order.id)
  selectedOrderIds.value = Array.from(merged)
}

async function confirmOrdersBatch() {
  if (batchConfirming.value) return
  // 提交前再过滤一次：只提交当前仍是 PENDING 的 id，去重避免重复
  const pendingIds = new Set(orders.value.filter(o => orderEffectiveStatus(o) === 'PENDING').map(o => o.id))
  const orderIds = Array.from(new Set(selectedOrderIds.value.filter(id => pendingIds.has(id))))
  if (!orderIds.length) {
    selectedOrderIds.value = []
    toast.show('请先勾选至少一笔待发货订单', 'error')
    return
  }
  if (!window.confirm(`确定对已勾选的 ${orderIds.length} 笔待发货订单批量确认发货吗？`)) return

  batchConfirming.value = true
  batchResult.value = null
  try {
    const res = await api.confirmOrdersBatch(orderIds)
    batchResult.value = res
    toast.show(`批量发货完成：成功 ${res.shippedCount}、已发货跳过 ${res.alreadyShippedCount}、失败 ${res.failedCount}`)
    // 清空已选并刷新：仍处 PENDING 的失败单可由用户重新勾选
    selectedOrderIds.value = []
    await loadAll()
  } catch (e) {
    fail(e, '批量确认发货失败')
    await loadAll()
  } finally {
    batchConfirming.value = false
  }
}
</script>

<template>
  <div>
    <div class="flex flex-wrap items-start justify-between gap-4">
      <div>
        <h1 class="text-xl font-semibold mt-1">后台运营台</h1>
        <p class="text-sm text-muted mt-2">管理书目、分类、订单发货状态与 AI 知识库 FAQ（仅管理员可访问）</p>
      </div>
      <RouterLink to="/admin/marketing" class="btn-ghost !px-4 !py-2 text-xs shrink-0">营销中心 · 秒杀与优惠券</RouterLink>
    </div>

    <div v-if="!auth.sessionReady" class="mt-8" aria-busy="true" aria-live="polite">
      <div class="card-surface px-6 py-9 text-center">
        <h2 class="font-display text-lg font-semibold">正在恢复登录状态…</h2>
        <p class="text-xs text-muted mt-2">正在校验登录会话并准备后台数据，请稍候。</p>
      </div>
    </div>

    <div v-else-if="!auth.isAdmin" class="mt-8">
      <div class="card-surface px-6 py-9 text-center">
        <svg class="mx-auto mb-3 h-8 w-8 text-muted" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/><circle cx="12" cy="16" r="1.4" fill="currentColor" stroke="none"/></svg>
        <h2 class="font-display text-lg font-semibold">需要管理员权限</h2>
        <p class="text-xs text-muted mt-2">请使用配置在 BOOKSTORE_ADMIN_USERS 中的管理员账号登录。</p>
        <RouterLink to="/login" class="btn-primary mt-6">去登录</RouterLink>
      </div>
    </div>

    <template v-else>
      <!-- 后台数据概览（真实聚合）：独立失败降级，不影响下方任何现有管理功能 -->
      <section class="mt-8 space-y-4" aria-label="后台数据概览">
        <div class="flex flex-col sm:flex-row sm:items-end sm:justify-between gap-3">
          <div class="min-w-0">
            <h2 class="font-display text-xl font-semibold">数据概览</h2>
            <p class="text-xs text-muted mt-1 break-words">
              订单数含已取消；营收与热销只算未取消订单。
            </p>
          </div>
          <button type="button" class="btn-ghost !px-4 !py-2 text-xs self-start sm:self-auto shrink-0"
            :disabled="overviewLoading" @click="loadOverview">
            {{ overviewLoading ? '刷新中…' : '刷新概览' }}
          </button>
        </div>

        <div v-if="overviewError" class="card-surface px-5 py-4 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3 border-l-2 border-l-accent-muted">
          <p class="text-sm text-ink break-words">数据概览加载失败：{{ overviewError }}（不影响下方管理功能）</p>
          <button type="button" class="btn-primary !px-4 !py-2 text-xs shrink-0 self-start sm:self-auto"
            :disabled="overviewLoading" @click="loadOverview">重试</button>
        </div>

        <div v-if="overviewLoading && !overview" class="card-surface px-6 py-7 text-center text-sm text-muted" aria-busy="true">
          正在汇总真实订单与库存数据…
        </div>

        <template v-else-if="overview">
          <!-- 6 张核心指标卡 -->
          <div class="grid grid-cols-2 sm:grid-cols-3 xl:grid-cols-6 gap-x-8 gap-y-5 py-2">
            <div v-for="card in overviewCards" :key="card.label" class="min-w-0">
              <p class="text-xs text-muted">{{ card.label }}</p>
              <p class="text-2xl font-semibold text-ink mt-1.5 break-words tabular-nums">{{ card.value }}</p>
              <p class="text-xs text-muted mt-1">{{ card.hint }}</p>
            </div>
          </div>

          <div class="grid grid-cols-1 lg:grid-cols-2 gap-4 items-start">
            <!-- 订单状态分布 -->
            <div class="card-surface p-5 min-w-0">
              <div class="flex items-center justify-between gap-2 mb-4">
                <h3 class="font-display font-semibold text-base">订单状态分布</h3>
                <span class="text-xs text-muted tabular-nums">共 {{ formatCount(overview.totalOrderCount) }} 单</span>
              </div>
              <div class="space-y-3.5">
                <div v-for="item in statusDistribution" :key="item.status">
                  <div class="flex items-center justify-between text-xs mb-1.5">
                    <span class="text-ink">{{ item.label }}</span>
                    <span class="text-muted shrink-0 tabular-nums">{{ formatCount(item.count) }} 单 · {{ item.percent.toFixed(1) }}%</span>
                  </div>
                  <div class="h-2 rounded-full bg-mist/40 overflow-hidden" aria-hidden="true">
                    <div v-if="item.percent > 0" class="h-full rounded-full transition-all"
                      :class="statusBarClasses[item.status]" :style="{ width: `${item.percent}%` }"></div>
                  </div>
                </div>
              </div>
              <p v-if="overview.totalOrderCount === 0" class="text-xs text-muted mt-4">暂无订单数据，四态均为 0。</p>
            </div>

            <!-- 近 7 日订单 / 营收纯 CSS 柱状图 -->
            <div class="card-surface p-5 min-w-0">
              <div class="flex flex-wrap items-center justify-between gap-2 mb-4">
                <h3 class="font-display font-semibold text-base">近 7 日走势</h3>
                <div class="flex gap-1.5">
                  <button type="button" class="pill !px-3 !py-1 text-xs" :class="chartMetric === 'orderCount' ? 'pill-active' : ''"
                    :aria-pressed="chartMetric === 'orderCount'"
                    @click="chartMetric = 'orderCount'">订单数</button>
                  <button type="button" class="pill !px-3 !py-1 text-xs" :class="chartMetric === 'revenue' ? 'pill-active' : ''"
                    :aria-pressed="chartMetric === 'revenue'"
                    @click="chartMetric = 'revenue'">营收</button>
                </div>
              </div>
              <div v-if="hasChartData" class="overflow-x-auto pb-1">
                <div class="grid grid-cols-7 gap-2 min-w-[500px] sm:min-w-0">
                  <div v-for="day in overview.last7Days" :key="day.date"
                    class="flex flex-col items-center min-w-0"
                    :title="`${day.date}：${formatCount(day.orderCount)} 单 · 未取消营收 ${formatCurrency(day.revenue)}`">
                    <span class="sr-only">{{ day.date }}：{{ formatCount(day.orderCount) }} 单，未取消营收 {{ formatCurrency(day.revenue) }}</span>
                    <span class="text-xs text-muted mb-1.5 whitespace-nowrap tabular-nums">{{ chartBarLabel(day[chartMetric]) }}</span>
                    <div class="h-24 sm:h-28 w-full flex items-end justify-center border-b border-line/60" aria-hidden="true">
                      <div class="w-full max-w-[36px] rounded-t transition-all"
                        :class="day[chartMetric] > 0 ? 'bg-accent-muted/80 hover:bg-brand' : 'bg-mist/60'"
                        :style="{ height: day[chartMetric] > 0 ? `${barHeightPercent(day[chartMetric])}%` : '2px' }"></div>
                    </div>
                    <span class="text-xs text-muted mt-2 tabular-nums">{{ day.date.slice(5) }}</span>
                    <span class="text-xs text-muted mt-0.5 tabular-nums">{{ formatCount(day.orderCount) }} 单</span>
                  </div>
                </div>
                
              </div>
              <div v-else class="h-40 flex flex-col items-center justify-center text-center">
                <p class="text-sm text-muted">暂无订单数据</p>
                <p class="text-xs text-muted mt-1.5">
                  {{ chartMetric === 'orderCount' ? '近 7 日各状态下单数均为 0' : '近 7 日未取消订单营收合计为 0，未做除零缩放' }}
                </p>
              </div>
            </div>

            <!-- 热销 Top5 -->
            <div class="card-surface p-5 min-w-0">
              <div class="flex items-center justify-between gap-2 mb-4">
                <h3 class="font-display font-semibold text-base">热销图书 Top 5</h3>
                <span class="text-xs text-muted">按未取消订单销量</span>
              </div>
              <ol v-if="overview.topBooks.length" class="space-y-2.5">
                <li v-for="(book, idx) in overview.topBooks" :key="book.bookId"
                  class="flex items-center gap-3 py-2 border-b border-line/60 last:border-0">
                  <span class="w-5 text-sm font-semibold text-muted shrink-0 tabular-nums">{{ idx + 1 }}</span>
                  <div class="flex-1 min-w-0">
                    <RouterLink :to="`/books/${book.bookId}`" class="text-sm font-medium text-ink hover:text-accent-muted truncate block rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                      {{ book.bookName }}
                    </RouterLink>
                    <p class="text-xs text-muted mt-0.5 tabular-nums">销量 {{ formatCount(book.quantitySold) }} 本</p>
                  </div>
                  <span class="font-display text-sm font-semibold text-ink shrink-0 tabular-nums">{{ formatCurrency(book.revenue) }}</span>
                </li>
              </ol>
              <p v-else class="text-sm text-muted text-center py-8">暂无热销数据（产生未取消订单后按真实销量统计）。</p>
            </div>

            <!-- 库存提醒 -->
            <div class="card-surface p-5 min-w-0">
              <div class="flex items-center justify-between gap-2 mb-4">
                <h3 class="font-display font-semibold text-base">库存提醒</h3>
                <span class="text-xs text-muted">点击前往「库存预警」</span>
              </div>
              <div class="grid grid-cols-3 gap-2 sm:gap-3">
                <button type="button" @click="goToStockSection"
                  class="py-2 text-left min-w-0 group rounded-md outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                  <p class="text-xs text-muted">缺货</p>
                  <p class="font-display text-xl sm:text-2xl font-semibold text-ink mt-1.5 tabular-nums">{{ formatCount(overview.stock.outOfStockCount) }}</p>
                  <p class="text-xs text-muted mt-1 group-hover:text-ink">去补货 →</p>
                </button>
                <button type="button" @click="goToStockSection"
                  class="py-2 text-left min-w-0 group rounded-md outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                  <p class="text-xs text-muted">低库存</p>
                  <p class="font-display text-xl sm:text-2xl font-semibold text-ink mt-1.5 tabular-nums">{{ formatCount(overview.stock.lowStockCount) }}</p>
                  <p class="text-xs text-muted mt-1 group-hover:text-ink">去补货 →</p>
                </button>
                <button type="button" @click="goToStockSection"
                  class="py-2 text-left min-w-0 group rounded-md outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">
                  <p class="text-xs text-muted">库存未知</p>
                  <p class="font-display text-xl sm:text-2xl font-semibold text-ink mt-1.5 tabular-nums">{{ formatCount(overview.stock.unknownStockCount) }}</p>
                  <p class="text-xs text-muted mt-1">未维护库存</p>
                </button>
              </div>
              <p class="text-xs text-muted mt-4 break-words">
                库存未知不计入预警，可在「图书管理」补录。
              </p>
            </div>
          </div>
        </template>
      </section>

      <!-- 零结果搜索词：只聚合 result_count=0 的真实日志，独立加载/错误/空态，不影响其它管理区 -->
      <section class="mt-8 space-y-4" aria-label="零结果搜索词">
        <div class="flex flex-col sm:flex-row sm:items-end sm:justify-between gap-3">
          <div class="min-w-0">
            <h2 class="font-display text-xl font-semibold">零结果搜索词</h2>
            <p class="text-xs text-muted mt-1 break-words">
              有人搜却没搜到的词，可作补货参考。
            </p>
          </div>
          <div class="flex flex-wrap items-center gap-2 shrink-0">
            <div class="flex flex-wrap gap-1.5">
              <button
                v-for="d in zeroResultDaysOptions"
                :key="d"
                type="button"
                class="pill !px-3 !py-1 text-xs"
                :class="zeroResultDays === d ? 'pill-active' : ''"
                :aria-pressed="zeroResultDays === d"
                @click="selectZeroResultDays(d)"
              >近 {{ d }} 天</button>
            </div>
            <button
              type="button"
              class="btn-ghost !px-3.5 !py-1.5 text-xs"
              :disabled="zeroResultLoading"
              @click="loadZeroResultKeywords"
            >{{ zeroResultLoading ? '刷新中…' : '刷新' }}</button>
          </div>
        </div>

        <div class="card-surface min-w-0 overflow-hidden">
          <div v-if="zeroResultLoading" class="px-6 py-7 text-center text-sm text-muted" aria-busy="true">
            正在汇总真实零结果搜索日志…
          </div>
          <div v-else-if="zeroResultError" class="px-5 py-4 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3 border-l-2 border-l-accent-muted">
            <p class="text-sm text-ink break-words">零结果搜索词加载失败：{{ zeroResultError }}（不影响其它管理功能）</p>
            <button type="button" class="btn-primary !px-4 !py-2 text-xs shrink-0 self-start sm:self-auto"
              @click="loadZeroResultKeywords">重试</button>
          </div>
          <div v-else-if="zeroResultItems.length" class="overflow-x-auto">
            <table class="w-full min-w-[480px] text-left text-sm">
              <thead>
                <tr class="border-b border-line/60 text-xs text-muted">
                  <th scope="col" class="px-5 py-3 font-medium">关键词</th>
                  <th scope="col" class="px-5 py-3 font-medium w-28">搜索次数</th>
                  <th scope="col" class="px-5 py-3 font-medium w-48">最近一次</th>
                </tr>
              </thead>
              <tbody class="divide-y divide-line/60">
                <tr v-for="row in zeroResultItems" :key="row.keyword">
                  <td class="px-5 py-3 font-medium text-ink break-words max-w-xs">{{ row.keyword }}</td>
                  <td class="px-5 py-3 text-ink tabular-nums">{{ formatCount(row.count) }}</td>
                  <td class="px-5 py-3 text-muted text-xs whitespace-nowrap">{{ formatDateTime(row.lastSearchedAt) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="px-6 py-7 text-center text-sm text-muted">这段时间没有零结果搜索</p>
        </div>
      </section>

      <div class="mt-7 lg:flex lg:gap-8 lg:items-start">
      <aside id="admin-tabs-bar" class="lg:sticky lg:top-20 shrink-0 transition-all" :class="sidebarCollapsed ? 'lg:w-14' : 'lg:w-52'" aria-label="后台导航">
        <div class="liquid-glass flex lg:flex-col gap-4 lg:gap-6 overflow-x-auto lg:overflow-visible p-3 lg:p-4">
          <div v-for="group in tabGroups" :key="group.label" class="shrink-0">
            <p v-if="!sidebarCollapsed" class="hidden lg:block text-xs text-muted mb-1.5 px-3">{{ group.label }}</p>
            <div class="flex lg:flex-col gap-1">
              <button v-for="t in group.items" :key="t.key" type="button" @click="tab = t.key"
                class="nav-motion nav-motion--link h-9 px-3 text-sm text-left whitespace-nowrap transition rounded-full outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
                :class="tab === t.key ? 'bg-brand-soft/80 text-ink font-semibold' : 'text-muted hover:text-ink'"
                :aria-current="tab === t.key ? 'page' : undefined"
                :aria-label="t.key === 'stock' && lowStockCount > 0 ? `${t.label}，${lowStockCount} 本低库存待补货` : t.label"
                :data-tip="sidebarCollapsed ? t.label : undefined">
                <span :class="sidebarCollapsed ? 'lg:hidden' : ''">{{ t.label }}</span>
                <span v-if="sidebarCollapsed" class="hidden lg:inline">{{ t.label.slice(0, 1) }}</span>
                <span v-if="t.key === 'stock' && lowStockCount > 0"
                  class="ml-1.5 text-xs font-medium text-brand-text tabular-nums">{{ lowStockCount }}</span>
              </button>
            </div>
          </div>
          <button type="button" class="hidden lg:block w-full border-t border-line/60 pt-3 px-3 text-left text-xs text-muted hover:text-ink outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50 rounded-md"
            :aria-expanded="!sidebarCollapsed" :aria-label="sidebarCollapsed ? '展开后台导航' : '折叠后台导航'"
            @click="sidebarCollapsed = !sidebarCollapsed">
            {{ sidebarCollapsed ? '展开 ›' : '‹ 折叠' }}
          </button>
        </div>
      </aside>
      <div class="flex-1 min-w-0 lg:[&>*]:mt-0">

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

        <!-- 封面健康检查（只读）：只出报告，不自动改 image、不生成/下载封面；沿用墨石冷灰体系 -->
        <section class="lg:col-span-12 card-surface px-5 py-4 min-w-0" aria-label="图书封面健康检查">
          <div class="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
            <div class="min-w-0">
              <h2 class="font-display font-semibold text-sm">封面健康检查</h2>
              <p class="text-xs text-muted mt-1 break-words">
                只读检查未设置封面、文件名/格式不合法、服务器封面文件缺失；不会自动修改数据或补图。
              </p>
            </div>
            <div class="flex flex-wrap items-center gap-2 shrink-0">
              <button v-if="coverCheckResult" type="button" class="btn-ghost !px-3 !py-1.5 text-xs"
                @click="coverCheckResult = null">关闭报告</button>
              <button type="button" class="btn-ghost !px-4 !py-2 text-xs disabled:opacity-60"
                :disabled="coverCheckLoading" @click="runCoverCheck">
                {{ coverCheckLoading ? '检查中…' : (coverCheckResult ? '重新检查' : '封面检查') }}
              </button>
            </div>
          </div>

          <p v-if="!coverCheckResult && !coverCheckLoading" class="text-xs text-muted mt-3">尚未检查，点击「封面检查」生成报告。</p>
          <p v-else-if="coverCheckLoading && !coverCheckResult" class="text-xs text-muted mt-3" aria-busy="true">正在逐本检查封面…</p>

          <div v-if="coverCheckResult" class="mt-4 pt-4 border-t border-line/60 min-w-0">
            <p class="text-xs text-ink font-medium break-words tabular-nums">
              共 {{ coverCheckResult.totalBooks }} 本 · 正常 {{ coverCheckResult.okCount }} · 未设置 {{ coverCheckResult.missingCount }} · 文件缺失 {{ coverCheckResult.fileMissingCount }} · 文件名不合法 {{ coverCheckResult.invalidCount }}
            </p>
            <p v-if="coverCheckResult.issues.length === 0" class="text-sm text-ink mt-3">全部图书封面正常</p>
            <ul v-else class="mt-3 space-y-2">
              <li v-for="item in coverCheckResult.issues" :key="item.bookId"
                class="rounded-lg border border-line/60 px-4 py-3 flex flex-col sm:flex-row sm:items-center gap-2 sm:gap-4 min-w-0">
                <div class="flex-1 min-w-0">
                  <p class="text-xs font-semibold text-ink break-words">《{{ item.bookName }}》</p>
                  <p class="text-xs text-muted mt-1 break-words">{{ item.message }}</p>
                  <p class="text-xs text-muted mt-1 break-all">
                    当前 image：{{ item.image && item.image.trim() ? item.image : '（空）' }}
                  </p>
                </div>
                <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs shrink-0 self-start sm:self-center disabled:opacity-60"
                  :disabled="editingIssueBookId === item.bookId" @click="editIssueBook(item)">
                  {{ editingIssueBookId === item.bookId ? '加载中…' : '编辑补图' }}
                </button>
              </li>
            </ul>
          </div>
        </section>

        <form class="lg:col-span-4 card-surface p-6" novalidate :aria-busy="bookSaving || uploadingCover" @submit.prevent="saveBook">
          <fieldset class="space-y-4 min-w-0" :disabled="bookSaving">
          <h2 class="font-display text-lg font-semibold">{{ editingBookId ? '编辑图书' : '添加新书' }}</h2>
          <div>
            <label class="label-text" for="admin-book-name">书名 *</label>
            <input id="admin-book-name" name="bookName" v-model="bookForm.name" required aria-required="true" maxlength="100" class="input-field"
              :aria-invalid="bookErrors.name ? 'true' : undefined" :aria-describedby="bookErrors.name ? 'admin-book-name-error' : undefined"
              @input="clearFieldError(bookErrors, 'name')" />
            <p v-if="bookErrors.name" id="admin-book-name-error" class="field-error" role="alert">{{ bookErrors.name }}</p>
          </div>
          <div>
            <label class="label-text" for="admin-book-author">作者 *</label>
            <input id="admin-book-author" name="bookAuthor" v-model="bookForm.author" required aria-required="true" maxlength="100" class="input-field"
              :aria-invalid="bookErrors.author ? 'true' : undefined" :aria-describedby="bookErrors.author ? 'admin-book-author-error' : undefined"
              @input="clearFieldError(bookErrors, 'author')" />
            <p v-if="bookErrors.author" id="admin-book-author-error" class="field-error" role="alert">{{ bookErrors.author }}</p>
          </div>
          <div class="grid grid-cols-2 gap-3">
            <div>
              <label class="label-text" for="admin-book-price">价格 *</label>
              <input id="admin-book-price" name="bookPrice" v-model.number="bookForm.price" type="number" inputmode="decimal" step="0.01" min="0.01" required aria-required="true" class="input-field tabular-nums"
                :aria-invalid="bookErrors.price ? 'true' : undefined" :aria-describedby="bookErrors.price ? 'admin-book-price-error' : undefined"
                @input="clearFieldError(bookErrors, 'price')" />
              <p v-if="bookErrors.price" id="admin-book-price-error" class="field-error" role="alert">{{ bookErrors.price }}</p>
            </div>
            <div>
              <label class="label-text" for="admin-book-category">分类 *</label>
              <select id="admin-book-category" name="bookCategory" v-model="bookForm.categoryId" required aria-required="true" class="input-field"
                :aria-invalid="bookErrors.categoryId ? 'true' : undefined" :aria-describedby="bookErrors.categoryId ? 'admin-book-category-error' : undefined"
                @change="clearFieldError(bookErrors, 'categoryId')">
                <option disabled value="">选择分类</option>
                <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
              </select>
              <p v-if="bookErrors.categoryId" id="admin-book-category-error" class="field-error" role="alert">{{ bookErrors.categoryId }}</p>
            </div>
          </div>
          <div>
            <label class="label-text" for="admin-book-stock">库存（留空 = 未知）</label>
            <input id="admin-book-stock" name="bookStock" v-model="bookForm.stock" type="text" inputmode="numeric" placeholder="留空表示库存未知；0 表示缺货" class="input-field tabular-nums"
              :aria-invalid="bookErrors.stock ? 'true' : undefined"
              :aria-describedby="bookErrors.stock ? 'admin-book-stock-hint admin-book-stock-error' : 'admin-book-stock-hint'"
              @input="clearFieldError(bookErrors, 'stock')" />
            <p v-if="bookErrors.stock" id="admin-book-stock-error" class="field-error" role="alert">{{ bookErrors.stock }}</p>
            <p id="admin-book-stock-hint" class="text-xs text-muted mt-1">不填为「库存未知」，0 为「缺货」，正整数为在售库存。</p>
          </div>
          <div>
            <label class="label-text" for="admin-book-description">简介（{{ bookForm.description.length }}/255）</label>
            <textarea id="admin-book-description" name="bookDescription" v-model="bookForm.description" rows="3" maxlength="255" class="input-field resize-none"
              :aria-invalid="bookErrors.description ? 'true' : undefined" :aria-describedby="bookErrors.description ? 'admin-book-description-error' : undefined"
              @input="clearFieldError(bookErrors, 'description')"></textarea>
            <p v-if="bookErrors.description" id="admin-book-description-error" class="field-error" role="alert">{{ bookErrors.description }}</p>
          </div>
          <div>
            <label class="label-text" for="admin-book-cover">封面文件（可选）</label>
            <input id="admin-book-cover" name="bookCover" type="file" :disabled="uploadingCover" :aria-describedby="bookForm.image ? 'admin-book-cover-current' : undefined" accept=".png,.jpg,.jpeg,.webp,.gif" class="text-xs text-muted disabled:opacity-50 file:mr-3 file:rounded-md file:border file:border-line/60 file:bg-accent-soft file:px-3 file:py-1.5 file:text-accent-muted" @change="uploadCover" />
            <p v-if="uploadingCover" class="text-xs text-muted mt-1" role="status">封面上传中，上传完成后再保存图书…</p>
            <p v-else-if="bookForm.image" id="admin-book-cover-current" class="text-xs text-muted mt-1">当前封面：{{ bookForm.image }}</p>
          </div>
          <div class="flex gap-2">
            <button type="submit" :disabled="bookSaving || uploadingCover" class="btn-primary flex-1">{{ bookSaving ? '保存中…' : uploadingCover ? '封面上传中…' : (editingBookId ? '保存修改' : '添加图书') }}</button>
            <button v-if="editingBookId" type="button" @click="resetBookForm" class="btn-ghost">取消</button>
          </div>
          </fieldset>
        </form>

        <div class="lg:col-span-8 space-y-3 min-w-0">
          <!-- 导出图书 CSV：放在图书列表上方，沿用墨石冷灰卡片与表单控件，移动端单列不横向溢出 -->
          <section class="card-surface p-5 min-w-0" aria-label="导出图书 CSV">
            <div class="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
              <h2 class="font-display text-base font-semibold">导出图书 CSV</h2>
              <span class="text-xs text-muted">最多导出 5000 本</span>
            </div>
            <p class="text-xs text-muted mt-1 break-words">
              按分类与可选关键词导出，筛选口径与书目搜索一致；库存未知与无评分留空，适合盘点、备份或迁移。
            </p>
            <div class="mt-4 grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div class="min-w-0">
                <label for="book-export-category" class="label-text">分类</label>
                <select id="book-export-category" name="exportCategory" v-model="exportBookCategoryId"
                  class="input-field w-full" :disabled="exportingBooks">
                  <option value="">全部分类</option>
                  <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}（{{ c.bookCount }} 本）</option>
                </select>
              </div>
              <div class="min-w-0">
                <label for="book-export-q" class="label-text">关键词（可选）</label>
                <input id="book-export-q" name="exportKeyword" v-model="exportBookKeyword" type="text"
                  class="input-field w-full" :disabled="exportingBooks"
                  placeholder="可选：按书名/作者/简介筛选" @keyup.enter="exportBooks" />
              </div>
            </div>
            <div class="mt-4 flex flex-wrap items-center gap-3">
              <button type="button" class="btn-ghost !px-4 !py-2 text-xs disabled:opacity-60"
                :disabled="exportingBooks" @click="exportBooks">
                {{ exportingBooks ? '导出中…' : '导出图书 CSV' }}
              </button>
            </div>
          </section>

          <!-- 图书列表筛选：分类/低库存切换自动回第 1 页；关键词回车或按钮触发；沿用墨石冷灰控件 -->
          <section class="card-surface p-5 min-w-0" aria-label="图书列表筛选">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <h2 class="font-display text-base font-semibold">图书列表</h2>
              <span class="text-xs text-muted">每页 {{ ADMIN_BOOK_PAGE_SIZE }} 本</span>
            </div>
            <form class="mt-4 grid grid-cols-1 sm:grid-cols-2 gap-3" @submit.prevent="applyBookSearch">
              <div class="min-w-0">
                <label for="admin-book-filter-category" class="label-text">分类</label>
                <select id="admin-book-filter-category" name="bookFilterCategory" :value="bookCategoryId" class="input-field w-full"
                  :disabled="booksLoading" @change="onBookCategoryChange">
                  <option value="">全部</option>
                  <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}（{{ c.bookCount }} 本）</option>
                </select>
              </div>
              <div class="min-w-0">
                <label for="admin-book-q" class="label-text">关键词（书名 / 作者 / 简介）</label>
                <div class="flex gap-2">
                  <input id="admin-book-q" name="bookKeyword" v-model="bookKeywordInput" type="text" class="input-field flex-1 min-w-0"
                    :disabled="booksLoading" placeholder="回车或点「搜索」查询" />
                  <button type="submit" class="btn-primary !px-4 !py-2 text-xs shrink-0 disabled:opacity-60"
                    :disabled="booksLoading">{{ booksLoading ? '加载中…' : '搜索' }}</button>
                </div>
              </div>
            </form>
            <div class="mt-3 flex flex-wrap items-center justify-between gap-3">
              <label class="flex items-center gap-2 text-xs text-ink cursor-pointer">
                <input :checked="bookLowStockOnly" type="checkbox" class="accent-accent-muted h-4 w-4 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/60"
                  :disabled="booksLoading" @change="onBookLowStockChange" />
                <span>仅看低库存（≤5）</span>
              </label>
              <span class="text-xs text-muted">库存未知不计入低库存</span>
            </div>
          </section>

          <p v-if="books.length && bookLoadError" role="status" class="text-xs text-muted leading-relaxed">
            图书列表刷新失败（{{ bookLoadError }}），以下为上次加载的内容。
            <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="booksLoading" @click="loadBooks()">重新加载</button>
          </p>
          <div v-if="books.length" class="space-y-3" :aria-busy="booksLoading">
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
                <button type="button" @click="editBook(book)" :aria-label="`编辑《${book.name}》`" class="text-xs text-muted hover:text-accent-muted rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">编辑</button>
                <button type="button" @click="removeBook(book.id)" :disabled="deletingBookId !== null" :aria-busy="deletingBookId === book.id" :aria-label="`删除《${book.name}》`" class="text-xs text-muted hover:text-accent-muted rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50 disabled:opacity-50">{{ deletingBookId === book.id ? '删除中…' : '删除' }}</button>
              </div>
            </div>
          </div>
          <div v-else-if="booksLoading" class="card-surface px-6 py-8 text-center text-sm text-muted" aria-busy="true">
            正在加载图书列表…
          </div>
          <div v-else-if="bookLoadError" class="card-surface px-6 py-8 text-center" role="alert">
            <h3 class="font-display text-base font-semibold text-ink">图书列表加载失败</h3>
            <p class="text-xs text-muted mt-2 break-words">{{ bookLoadError }}</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" :disabled="booksLoading" @click="loadBooks()">重新加载</button>
          </div>
          <div v-else-if="bookLoadedOnce" class="card-surface px-6 py-8 text-center" aria-live="polite">
            <h3 class="font-display text-base font-semibold text-ink">{{ bookEmptyState.title }}</h3>
            <p class="text-xs text-muted mt-2 break-words">{{ bookEmptyState.hint }}</p>
          </div>
          <div v-else class="card-surface px-6 py-8 text-center text-sm text-muted" aria-busy="true">
            正在加载图书列表…
          </div>

          <!-- 分页栏：复用操作审计上一页/下一页 + 页码/总本数样式，加载中禁用防重复请求 -->
          <div class="flex flex-col sm:flex-row items-center justify-between gap-3 pt-1">
            <p class="text-xs text-muted">
              <template v-if="bookLoadError && !bookLoadedOnce">图书总数暂时无法确认</template>
              <template v-else>第 {{ bookPage }} / {{ Math.max(1, bookTotalPages) }} 页 · 共 {{ bookTotalElements }} 本</template>
            </p>
            <div class="flex gap-2">
              <button type="button" class="btn-ghost !px-4 !py-2 text-xs disabled:opacity-60"
                :disabled="booksLoading || bookPage <= 1" @click="changeBookPage(-1)">上一页</button>
              <button type="button" class="btn-ghost !px-4 !py-2 text-xs disabled:opacity-60"
                :disabled="booksLoading || bookTotalPages === 0 || bookPage >= bookTotalPages"
                @click="changeBookPage(1)">下一页</button>
            </div>
          </div>
        </div>

        <!-- 图书批量导入（CSV 逐行校验 + dry-run + 部分成功）：沿用墨石冷灰卡片/按钮变量，移动端不横向溢出 -->
        <section class="lg:col-span-12 card-surface p-5 sm:p-6 min-w-0" aria-label="图书批量导入">
          <div class="flex flex-col sm:flex-row sm:items-start sm:justify-between gap-3">
            <div class="min-w-0">
              <h2 class="font-display text-lg font-semibold">批量导入图书（Excel / CSV）</h2>
              <p class="text-xs text-muted mt-1.5 break-words">
                单次 1~200 行数据；先校验只预检不落库，确认导入时好行入库、坏行跳过并逐行给出原因（每行只报第一个错误）。
              </p>
            </div>
            <div class="flex flex-wrap gap-2 min-w-0 sm:shrink-0">
              <button type="button" class="btn-primary !px-3 !py-1.5 text-xs disabled:opacity-60" :disabled="importing || downloadingImportTemplateExcel"
                @click="downloadImportTemplateExcel">{{ downloadingImportTemplateExcel ? '下载中…' : '下载 Excel 模板' }}</button>
              <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs disabled:opacity-60" :disabled="importing || downloadingImportTemplate"
                @click="downloadImportTemplate">{{ downloadingImportTemplate ? '下载中…' : '下载 CSV 模板' }}</button>
              <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="importing"
                @click="fillImportExample">填入示例格式</button>
              <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="importing"
                @click="clearImportForm">清空</button>
            </div>
          </div>

          <div class="mt-4 rounded-lg border border-line/60 bg-canvas/60 p-3.5 space-y-2 text-xs text-muted">
            <p class="text-ink font-medium">表头（大小写不敏感，可复制第一行）：</p>
            <p class="font-mono text-xs text-ink break-all select-all">{{ CSV_HEADERS.join(',') }}</p>
            <ul class="list-disc pl-4 space-y-1 break-words">
              <li><span class="text-ink">categoryName</span> 填下方现有分类名（精确匹配，不会自动新建分类；找不到或重名多条算该行失败）。接口也支持 categoryId 列且 categoryId 优先。</li>
              <li><span class="text-ink">stock</span> 可留空（= 库存未知 null，0 = 缺货，须为非负整数）；<span class="text-ink">description（≤255 字）、image（≤100 字）可留空</span>；name/author 非空且 ≤100 字、price 须为 &gt;0 数字。</li>
              <li>字段含英文逗号、双引号或换行时用双引号包裹（字段内双引号写成两个 <span class="font-mono">""</span>）；纯空行自动跳过。</li>
              <li><span class="text-ink">解析失败处理口径</span>：列数不对、引号未闭合或表头缺列时，下方明确列出「CSV 第几行（含表头）」并<span class="text-ink">阻止提交</span>，绝不静默丢行。提交成功后返回结果的「第 N 行」为数据行行号（不含表头，从 1 起）。</li>
            </ul>
            <p class="text-xs break-words">
              <template v-if="categories.length">现有分类：{{ categories.map(c => c.name).join('、') }}，categoryName 请填其中之一</template>
              <template v-else-if="categoryLoadError">分类列表加载失败（{{ categoryLoadError }}），现有分类暂时无法确认，可到「分类管理」标签重新加载后再导入</template>
              <template v-else>当前还没有现有分类，请先在上方「分类管理」标签中新建分类，再把分类名填入 categoryName</template>
            </p>
          </div>

          <!-- Excel/CSV 文件拖拽一键导入：液态玻璃拖放区，墨黑钢蓝灰无红 -->
          <div class="mt-4 rounded-3xl border border-dashed p-5 text-center transition-colors"
            :class="dragOverImport ? 'border-ink bg-mist/70' : 'border-line/60 bg-canvas/50'"
            @dragover.prevent="dragOverImport = true" @dragleave="dragOverImport = false"
            @drop.prevent="onImportDrop">
            <p class="text-sm font-medium text-ink">把 Excel（.xlsx）或 CSV 文件拖到这里</p>
            <p class="text-xs text-muted mt-1">表头支持中文（书名/作者/价格/分类…）或英文；单次 1~200 行，文件 ≤5MB；老版 .xls 请另存为 .xlsx</p>
            <div class="mt-3 flex flex-wrap items-center justify-center gap-2">
              <button type="button" class="btn-ghost !px-4 !py-2 text-xs" :disabled="importing"
                @click="importFileInput?.click()">选择文件</button>
              <input ref="importFileInput" type="file" accept=".xlsx,.csv" class="hidden" @change="onImportFileChange" />
              <template v-if="importFile">
                <span class="text-xs text-ink break-all">{{ importFile.name }}（{{ (importFile.size / 1024).toFixed(1) }} KB）</span>
                <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="importing" @click="clearImportFile">移除</button>
              </template>
            </div>
            <div class="mt-4 flex flex-wrap items-center justify-center gap-3">
              <button type="button" class="btn-ghost !px-4 !py-2 text-xs disabled:opacity-60" :disabled="importing || !importFile"
                @click="runImportFile(true)">{{ importMode === 'dryRun' && importSource === 'file' ? '校验中…' : '先校验文件（不导入）' }}</button>
              <button type="button" class="btn-primary !px-4 !py-2 text-xs disabled:opacity-60" :disabled="importing || !importFile"
                @click="runImportFile(false)">{{ importMode === 'import' && importSource === 'file' ? '导入中…' : '一键导入入库' }}</button>
            </div>
          </div>

          <label for="book-import-csv" class="label-text mt-5">或粘贴 CSV 文本（示例书名均为占位示例，请替换为真实图书后再导入）</label>
          <textarea id="book-import-csv" name="importCsv" v-model="importCsv" rows="8" class="input-field w-full font-mono text-xs resize-y mt-1"
            :disabled="importing" placeholder="name,author,price,categoryName,stock,description,image" />

          <div class="mt-4 flex flex-wrap items-center gap-3">
            <button type="button" class="btn-ghost !px-4 !py-2 text-xs disabled:opacity-60" :disabled="importing"
              @click="runImport(true)">
              {{ importMode === 'dryRun' ? '校验中…' : '先校验（不导入）' }}
            </button>
            <button type="button" class="btn-primary !px-4 !py-2 text-xs disabled:opacity-60" :disabled="importing"
              @click="runImport(false)">
              {{ importMode === 'import' ? '导入中…' : '确认导入' }}
            </button>
          </div>

          <!-- 本地 CSV 解析错误：明确提示哪行失败并阻止提交 -->
          <div v-if="parseErrors.length" class="mt-4 rounded-lg border border-line/60 border-l-2 border-l-accent-muted p-4">
            <p class="text-xs font-semibold text-ink">CSV 解析未通过，本次未提交（请修正后重新点击按钮）</p>
            <ul class="mt-2 list-disc pl-5 space-y-1 text-xs text-muted">
              <li v-for="(err, idx) in parseErrors" :key="idx" class="break-words">{{ err }}</li>
            </ul>
          </div>

          <!-- 请求级错误（如后端 400：books 空/超 200 等） -->
          <div v-if="importError" class="mt-4 rounded-lg border border-line/60 border-l-2 border-l-accent-muted p-4">
            <p class="text-xs font-semibold text-ink">批量导入请求未执行：{{ importError }}</p>
          </div>

          <!-- 后端逐行结果报告 -->
          <div v-if="importResult" class="mt-5 pt-5 border-t border-line/60 min-w-0">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex flex-wrap items-center gap-2">
                <span class="rounded-full px-2.5 py-0.5 text-xs"
                  :class="importResult.dryRun ? 'bg-mist text-secondary' : 'bg-brand text-on-brand'">
                  {{ importResult.dryRun ? '预检报告（未落库）' : '正式导入报告' }}
                </span>
                <span class="text-xs text-ink font-medium tabular-nums">
                  共 {{ importResult.total }} 行 · 成功 {{ importResult.successCount }} 行 · 失败/跳过 {{ importResult.failureCount }} 行
                </span>
              </div>
              <p class="text-xs text-muted">{{ importSource === 'file' ? '行号为文件实际行号（含表头）' : '行号不含 CSV 表头，从 1 起' }}</p>
            </div>

            <ul class="mt-4 space-y-2">
              <li v-for="item in importResult.results" :key="item.index"
                class="rounded-lg border border-line/60 px-4 py-3 flex flex-col sm:flex-row sm:items-start gap-2 sm:gap-3 min-w-0">
                <div class="flex items-center gap-2 shrink-0">
                  <span class="text-xs font-mono text-muted">第 {{ item.index }} 行</span>
                  <span class="rounded-full px-2.5 py-0.5 text-xs"
                    :class="item.success ? 'bg-brand text-on-brand' : 'bg-mist text-secondary'">
                    {{ item.success ? (importResult.dryRun ? '通过' : '已导入') : '跳过' }}
                  </span>
                </div>
                <div class="min-w-0 flex-1">
                  <p class="text-xs font-medium text-ink break-words">{{ item.name || '（未填写书名）' }}</p>
                  <p class="text-xs text-muted mt-1 break-words">{{ item.message }}</p>
                </div>
              </li>
            </ul>
          </div>
        </section>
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
            <span class="text-ink font-medium">缺货 {{ stockAlerts?.outOfStockCount ?? '—' }}</span>
            <span class="text-ink font-medium">低库存 {{ stockAlerts?.lowStockCount ?? '—' }}</span>
            <span class="text-muted">库存未知 {{ stockAlerts?.unknownCount ?? '—' }}</span>
            <span class="text-muted">阈值 ≤ {{ stockAlerts?.threshold ?? 5 }}</span>
          </div>
        </div>

        <form class="flex gap-2 mb-4 sm:justify-end" role="search" aria-label="搜索低库存图书" @submit.prevent="submitStockSearch">
          <input v-model="stockKeywordInput" type="search" maxlength="100"
            class="input-field !w-full sm:!w-64 !py-2 text-sm"
            placeholder="搜书名 / 作者 / 分类" aria-label="搜索低库存图书" />
          <button type="submit" class="btn-primary !px-4 !py-2 text-xs shrink-0" :disabled="stockLoading">搜索</button>
          <button v-if="stockKeywordInput || stockAppliedQ" type="button"
            class="btn-ghost !px-3 !py-2 text-xs shrink-0" :disabled="stockLoading"
            @click="clearStockSearch">清除</button>
        </form>

        <p v-if="(stockAlerts?.items?.length) && stockLoadError" role="status" class="text-xs text-muted leading-relaxed mb-3">
          库存预警刷新失败（{{ stockLoadError }}），以下为上次加载的内容。
          <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="stockLoading" @click="loadLowStock()">重新加载</button>
        </p>
        <div class="space-y-3">
          <div v-for="book in stockAlerts?.items ?? []" :key="book.id" class="card-surface p-4 flex flex-col sm:flex-row sm:items-center gap-4">
            <div class="w-12 h-16 rounded-lg overflow-hidden bg-accent-soft shrink-0">
              <img v-if="coverUrl(book.image)" :src="coverUrl(book.image)" :alt="book.name" class="w-full h-full object-cover" />
              <div v-else class="w-full h-full flex items-center justify-center font-display text-accent-muted text-sm">书</div>
            </div>
            <div class="flex-1 min-w-0">
              <div class="flex flex-wrap items-center gap-2">
                <p class="font-display font-semibold text-sm break-words">{{ book.name }}</p>
                <span class="rounded-full px-2.5 py-0.5 text-xs shrink-0"
                  :class="book.stock === 0 ? 'bg-mist text-ink' : 'bg-accent-muted/10 text-accent-muted'">
                  {{ book.stock === 0 ? '缺货' : '低库存' }}
                </span>
              </div>
              <div class="flex flex-wrap items-center gap-2 mt-1.5">
                <span class="text-xs text-muted break-words">{{ book.author }} · {{ book.categoryName || '未分类' }}</span>
                <StockBadge :stock="book.stock" />
              </div>
            </div>
            <div class="flex flex-col items-end gap-1 shrink-0">
              <div class="flex flex-wrap items-center gap-2">
                <input :id="`restock-qty-${book.id}`" v-model="restockQty[book.id]" type="number" min="1" max="9999" step="1" :disabled="restockingId !== null"
                  class="input-field !w-24 !py-1.5 text-sm tabular-nums" :aria-label="`《${book.name}》补货数量`"
                  :aria-invalid="restockErrors[book.id] ? 'true' : undefined"
                  :aria-describedby="restockErrors[book.id] ? `restock-qty-error-${book.id}` : undefined"
                  @input="delete restockErrors[book.id]" />
                <button type="button" @click="restockBook(book)" :disabled="restockingId !== null" :aria-busy="restockingId === book.id"
                  class="btn-primary !px-4 !py-2 text-xs whitespace-nowrap">
                  {{ restockingId === book.id ? '补货中…' : '一键补货' }}
                </button>
              </div>
              <p v-if="restockErrors[book.id]" :id="`restock-qty-error-${book.id}`" class="field-error" role="alert">{{ restockErrors[book.id] }}</p>
            </div>
          </div>

          <p v-if="stockLoading && !stockAlerts" class="text-sm text-muted text-center py-10">正在加载库存预警…</p>
          <div v-else-if="stockLoadError && !(stockAlerts?.items?.length)" class="px-1 py-8" role="alert">
            <h3 class="font-display text-base font-semibold">低库存预警加载失败</h3>
            <p class="text-xs text-muted mt-2 break-words">{{ stockLoadError }}</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" :disabled="stockLoading" @click="loadLowStock()">重新加载</button>
          </div>
          <div v-else-if="stockLoadedOnce && !(stockAlerts?.items?.length) && stockAppliedQ" class="px-1 py-8">
            <h3 class="font-display text-base font-semibold">没有匹配的低库存图书</h3>
            <p class="text-xs text-muted mt-2">换个关键词试试，或清除搜索查看全部预警图书（统计数字仍为全量口径）。</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" :disabled="stockLoading" @click="clearStockSearch">清除搜索</button>
          </div>
          <div v-else-if="stockLoadedOnce && !(stockAlerts?.items?.length)" class="px-1 py-8">
            <svg class="mb-3 h-7 w-7 text-accent-muted" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="m8.5 12.2 2.4 2.4 4.6-5"/></svg>
            <h3 class="font-display text-base font-semibold">暂无低库存图书</h3>
            <p class="text-xs text-muted mt-2">
              已维护库存的图书均高于预警阈值{{ (stockAlerts?.unknownCount ?? 0) > 0 ? `（另有 ${stockAlerts?.unknownCount} 本库存未知不计入预警）` : '' }}。
            </p>
          </div>
          <PaginationBar :page="stockPage" :total-pages="stockAlerts?.totalPages ?? 0"
            :total-elements="stockAlerts?.filteredTotal ?? 0" unit="本"
            :disabled="stockLoading" @change="goStockPage" />
        </div>
      </div>

      <!-- 分类管理 -->
      <div v-if="tab === 'categories'" class="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
        <form class="lg:col-span-4 card-surface p-6" novalidate :aria-busy="categoryCreating" @submit.prevent="saveCategory">
          <fieldset class="space-y-4 min-w-0" :disabled="categoryCreating">
          <h2 class="font-display text-lg font-semibold">新增分类</h2>
          <div>
            <label class="label-text" for="admin-category-name">分类名称 *</label>
            <input id="admin-category-name" name="categoryName" v-model="categoryForm.name" required aria-required="true" maxlength="100" class="input-field"
              :aria-invalid="categoryErrors.name ? 'true' : undefined" :aria-describedby="categoryErrors.name ? 'admin-category-name-error' : undefined"
              @input="clearFieldError(categoryErrors, 'name')" />
            <p v-if="categoryErrors.name" id="admin-category-name-error" class="field-error" role="alert">{{ categoryErrors.name }}</p>
          </div>
          <div>
            <label class="label-text" for="admin-category-description">描述</label>
            <input id="admin-category-description" name="categoryDescription" v-model="categoryForm.description" maxlength="255" class="input-field" />
          </div>
          <button type="submit" class="btn-primary w-full" :disabled="categoryCreating">{{ categoryCreating ? '添加中…' : '添加分类' }}</button>
          </fieldset>
        </form>
        <div class="lg:col-span-8 space-y-3 min-w-0">
          <p v-if="categories.length && categoryLoadError" role="status" class="text-xs text-muted leading-relaxed">
            分类列表刷新失败（{{ categoryLoadError }}），以下为上次加载的内容。
            <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" @click="loadCategories()">重新加载</button>
          </p>
          <div v-if="!categories.length && categoryLoadError" class="px-1 py-8" role="alert">
            <h3 class="font-display text-base font-semibold">分类列表加载失败</h3>
            <p class="text-xs text-muted mt-2 break-words">{{ categoryLoadError }}</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" @click="loadCategories()">重新加载</button>
          </div>
          <!-- 汇总行：空分类为 0 时也是正常统计文案，不使用告警色；加载失败且无旧数据时不报「共 0 个」伪装真空 -->
          <div v-if="categories.length || (categoriesLoadedOnce && !categoryLoadError)" class="px-1 pb-1">
            <p class="text-sm text-ink">共 {{ categories.length }} 个分类，其中 {{ emptyCategoryCount }} 个空分类</p>
            <p class="text-xs text-muted mt-1">列表顺序即前台与后台分类展示顺序，可点「上移 / 下移」调整；空分类可安全清理，有书分类可「合并到…」或先移走图书。</p>
          </div>
          <div v-for="(c, index) in categories" :key="c.id" class="card-surface px-5 py-4 min-w-0">
            <!-- 编辑态：名称/描述就地可改，保存/取消；保存中禁用防重复提交 -->
            <form v-if="editingCategoryId === c.id" class="space-y-3" novalidate @submit.prevent="saveEditedCategory">
              <div class="flex flex-wrap items-center justify-between gap-2">
                <p class="font-display font-semibold text-sm">编辑分类</p>
                <span class="text-xs text-muted font-mono break-all">{{ c.id }}</span>
              </div>
              <div>
                <label class="label-text" :for="`category-edit-name-${c.id}`">分类名称 *</label>
                <input :id="`category-edit-name-${c.id}`" v-model="categoryEditForm.name"
                  maxlength="100" class="input-field" :disabled="categorySaving" placeholder="请输入分类名称"
                  :aria-invalid="categoryEditErrors.name ? 'true' : undefined"
                  :aria-describedby="categoryEditErrors.name ? `category-edit-name-error-${c.id}` : undefined"
                  @input="clearFieldError(categoryEditErrors, 'name')" />
                <p v-if="categoryEditErrors.name" :id="`category-edit-name-error-${c.id}`" class="field-error" role="alert">{{ categoryEditErrors.name }}</p>
              </div>
              <div>
                <label class="label-text" :for="`category-edit-desc-${c.id}`">描述</label>
                <input :id="`category-edit-desc-${c.id}`" v-model="categoryEditForm.description"
                  maxlength="255" class="input-field" :disabled="categorySaving" placeholder="可留空" />
              </div>
              <div class="flex flex-wrap items-center gap-2">
                <button type="submit" class="btn-primary !px-4 !py-2 text-xs disabled:opacity-60"
                  :disabled="categorySaving">
                  {{ categorySaving ? '保存中…' : '保存' }}
                </button>
                <button type="button" class="btn-ghost !px-4 !py-2 text-xs"
                  :disabled="categorySaving" @click="cancelEditCategory">取消</button>
                <span class="text-xs text-muted">{{ c.bookCount }} 本书 · 改名不影响已关联图书与排序值，展示顺序可用「上移 / 下移」调整</span>
              </div>
            </form>
            <!-- 展示态：原有徽标、描述、id、编辑/删除入口不变，补「合并到…」与就地合并展开区 -->
            <div v-else class="space-y-4">
              <div class="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                <div class="min-w-0">
                  <div class="flex flex-wrap items-center gap-2">
                    <p class="font-display font-semibold text-sm break-words">{{ c.name }}</p>
                    <span class="rounded-full bg-mist text-secondary px-2.5 py-0.5 text-xs shrink-0">{{ c.bookCount }} 本书</span>
                    <span v-if="c.bookCount === 0"
                      class="rounded-full bg-accent-soft text-accent-muted border border-accent-muted/30 px-2.5 py-0.5 text-xs shrink-0">空分类</span>
                  </div>
                  <p class="text-xs text-muted mt-1 break-words">{{ c.description || '—' }}</p>
                  <p v-if="c.bookCount === 0" class="text-xs text-muted mt-1.5">当前没有图书，可安全删除或合并到其他分类。</p>
                </div>
                <div class="flex flex-wrap items-center justify-between sm:justify-end gap-3 shrink-0">
                  <span class="text-xs text-muted font-mono break-all">{{ c.id }}</span>
                  <!-- 展示顺序调整：首行禁用上移、末行禁用下移；请求中禁用全部移动按钮防重复点击 -->
                  <div class="flex items-center gap-2">
                    <button type="button"
                      class="btn-ghost !px-3 !py-1.5 text-xs whitespace-nowrap disabled:opacity-60"
                      :disabled="movingCategoryId !== null || index === 0"
                      :aria-label="`上移分类 ${c.name}`"
                      @click="moveCategory(c, 'up')">上移</button>
                    <button type="button"
                      class="btn-ghost !px-3 !py-1.5 text-xs whitespace-nowrap disabled:opacity-60"
                      :disabled="movingCategoryId !== null || index === categories.length - 1"
                      :aria-label="`下移分类 ${c.name}`"
                      @click="moveCategory(c, 'down')">下移</button>
                  </div>
                  <button type="button"
                    class="btn-ghost !px-3 !py-1.5 text-xs whitespace-nowrap disabled:opacity-60"
                    :disabled="categorySaving || categoryMerging || deletingCategoryId !== null"
                    :aria-label="`编辑分类 ${c.name}`"
                    @click="startEditCategory(c)">编辑</button>
                  <!-- 只有一个分类时不提供合并目标，显示弱化说明；有 ≥2 个分类时显示「合并到…」 -->
                  <button v-if="categories.length > 1" type="button"
                    class="btn-ghost !px-3 !py-1.5 text-xs whitespace-nowrap disabled:opacity-60"
                    :disabled="categoryMerging || categorySaving || deletingCategoryId !== null"
                    :aria-label="`合并分类 ${c.name}`"
                    @click="startMergeCategory(c)">
                    {{ mergingCategoryId === c.id ? '收起合并' : '合并到…' }}
                  </button>
                  <span v-else class="text-xs text-muted whitespace-nowrap">仅一个分类，不可合并</span>
                  <!-- 有书分类直接不显示删除按钮；删除中禁用全部删除按钮防重复提交 -->
                  <button v-if="c.bookCount === 0" type="button"
                    class="btn-ghost !px-3 !py-1.5 text-xs whitespace-nowrap disabled:opacity-60"
                    :disabled="deletingCategoryId !== null || categoryMerging"
                    :aria-label="`删除空分类 ${c.name}`"
                    @click="removeEmptyCategory(c)">
                    {{ deletingCategoryId === c.id ? '删除中…' : '删除空分类' }}
                  </button>
                </div>
              </div>
              <!-- 合并就地展开区：下拉只列其他分类（含本数），同一时间只展开一个，合并中禁用防重复提交 -->
              <form v-if="mergingCategoryId === c.id"
                class="rounded-lg border border-line/60 bg-canvas/60 p-4 space-y-3"
                @submit.prevent="submitMergeCategory(c)">
                <div class="flex flex-wrap items-center justify-between gap-2">
                  <p class="text-xs font-medium text-ink break-words">把「{{ c.name }}」合并到目标分类</p>
                  <span class="text-xs text-muted shrink-0">源分类 {{ c.bookCount }} 本书</span>
                </div>
                <div>
                  <label class="label-text" :for="`category-merge-target-${c.id}`">目标分类 *</label>
                  <select :id="`category-merge-target-${c.id}`" v-model="mergeTargetId"
                    class="input-field" :disabled="categoryMerging" required>
                    <option value="" disabled>请选择目标分类</option>
                    <option v-for="opt in mergeTargetOptions" :key="opt.id" :value="opt.id">{{ opt.name }}（{{ opt.bookCount }} 本书）</option>
                  </select>
                  <p class="text-xs text-muted mt-1.5 break-words">
                    源分类的 {{ c.bookCount }} 本书将全部移到目标分类，源分类将被删除；图书不会被删除，也不会被置为未分类。
                  </p>
                </div>
                <div class="flex flex-wrap items-center gap-2">
                  <button type="submit" class="btn-primary !px-4 !py-2 text-xs disabled:opacity-60"
                    :disabled="categoryMerging || !mergeTargetId">
                    {{ categoryMerging ? '合并中…' : '确认合并' }}
                  </button>
                  <button type="button" class="btn-ghost !px-4 !py-2 text-xs disabled:opacity-60"
                    :disabled="categoryMerging" @click="cancelMergeCategory">取消</button>
                </div>
              </form>
            </div>
          </div>
        </div>
      </div>

      <!-- 订单管理：状态胶囊 + 关键词搜索 + 服务端分页（每页 10 笔，共 N 笔用真实 total） -->
      <div v-if="tab === 'orders'" class="mt-8">
        <div class="flex flex-wrap items-center justify-between gap-3 mb-4">
          <div class="flex flex-wrap items-center gap-2">
            <button v-for="f in orderTabs" :key="f.key" type="button" :disabled="orderLoading"
              :aria-pressed="orderFilter === f.key"
              @click="selectOrderFilter(f.key)" class="pill whitespace-nowrap disabled:opacity-50 disabled:cursor-not-allowed" :class="orderFilter === f.key ? 'pill-active' : ''">{{ f.label }}</button>
            <span v-if="orderLoadedOnce" class="text-xs text-muted ml-1 tabular-nums" aria-live="polite">共 {{ orderTotalElements }} 笔</span>
          </div>
          <button type="button" @click="exportOrders" :disabled="exportingOrders"
            class="btn-ghost !px-4 !py-2 text-xs whitespace-nowrap disabled:opacity-60">
            {{ exportingOrders ? '导出中…' : '导出 CSV' }}
          </button>
        </div>
        <form class="flex flex-col sm:flex-row gap-2.5 max-w-lg mb-5" role="search" aria-label="搜索订单" @submit.prevent="submitOrderSearch">
          <label for="admin-order-search-input" class="sr-only">搜索订单号、书名或用户名</label>
          <input id="admin-order-search-input" name="orderKeyword" v-model="orderKeywordInput" type="search"
            placeholder="搜索订单号、书名或用户名…" class="input-field flex-1 min-w-0" />
          <button type="submit" :disabled="orderLoading" class="btn-primary !px-6 shrink-0">搜索</button>
          <button v-if="orderKeywordInput || orderAppliedQ" type="button" :disabled="orderLoading"
            class="btn-ghost shrink-0" @click="clearOrderSearch">清除</button>
        </form>

        <!-- 批量确认发货工具区：仅 PENDING 可勾选，全选只作用于当前页的待发货单 -->
        <div class="flex flex-wrap items-center gap-2.5 mb-4">
          <button type="button" class="btn-ghost !px-4 !py-2 text-xs whitespace-nowrap disabled:opacity-60"
            :disabled="batchConfirming || !pagePendingOrders.length" aria-label="全选本页待发货"
            @click="selectCurrentPending">全选本页待发货</button>
          <button v-if="selectedOrderIds.length" type="button"
            class="btn-ghost !px-4 !py-2 text-xs whitespace-nowrap disabled:opacity-60"
            :disabled="batchConfirming" @click="selectedOrderIds = []">清空已选</button>
          <button type="button" class="btn-primary !px-4 !py-2 text-xs whitespace-nowrap disabled:opacity-60"
            :disabled="selectedOrderIds.length === 0 || batchConfirming" aria-label="批量确认发货"
            @click="confirmOrdersBatch">批量确认发货（已选 {{ selectedOrderIds.length }} 笔）</button>
          <span class="text-xs text-muted">仅待发货订单可勾选；全选只作用于本页，切换筛选/搜索/页码会清空已选；单次最多 100 笔</span>
        </div>

        <!-- 批量结果提示区：不随 toast 消失，失败订单号与原因逐条列出，可手动关闭 -->
        <div v-if="batchResult" role="region" aria-label="批量确认发货结果" aria-live="polite"
          class="card-surface px-5 py-4 mb-4 border-l-2 border-l-accent-muted">
          <div class="flex items-start justify-between gap-3">
            <p class="text-sm text-ink break-words">
              批量发货结果：成功 {{ batchResult.shippedCount }} 笔、已发货跳过 {{ batchResult.alreadyShippedCount }} 笔、失败 {{ batchResult.failedCount }} 笔（共 {{ batchResult.total }} 项）。
            </p>
            <button type="button" class="btn-ghost !px-3 !py-1 text-xs shrink-0"
              aria-label="关闭批量发货结果" @click="batchResult = null">关闭</button>
          </div>
          <ul v-if="failedBatchItems.length" class="mt-3 space-y-1.5 text-xs text-secondary list-disc pl-5">
            <li v-for="(item, idx) in failedBatchItems" :key="idx" class="break-words">
              <span class="font-mono text-ink break-all">订单 {{ item.orderId || '（空订单号）' }}</span>：{{ item.message }}
            </li>
          </ul>
          <p v-else class="text-xs text-muted mt-2">本次没有失败订单；部分失败不回滚已成功的订单。</p>
        </div>

        <p v-if="filteredOrders.length && orderLoadError" role="status" class="text-xs text-muted leading-relaxed mb-3">
          订单列表刷新失败（{{ orderLoadError }}），以下为上次加载的内容。
          <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="orderLoading" @click="loadOrders()">重新加载</button>
        </p>
        <div class="bg-surface rounded-lg px-4">
          <div v-for="order in filteredOrders" :key="order.id" class="py-3 border-b border-line/60 last:border-0 flex flex-col sm:flex-row sm:items-center gap-3">
            <input v-if="orderEffectiveStatus(order) === 'PENDING'"
              v-model="selectedOrderIds" type="checkbox" :value="order.id" :disabled="batchConfirming"
              class="accent-accent-muted h-4 w-4 shrink-0 mt-1 sm:mt-0 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/60" :aria-label="`选择订单 ${order.id}`" />
            <div class="flex-1 min-w-0">
              <div class="flex flex-wrap items-center gap-3">
                <RouterLink :to="`/orders/${order.id}`" class="font-display font-semibold text-sm hover:text-accent-muted truncate rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">{{ order.id }}</RouterLink>
                <span class="rounded px-1.5 py-0.5 text-xs shrink-0" :class="orderBadgeClass(orderEffectiveStatus(order))">{{ orderStatusLabel(order) }}</span>
              </div>
              <p class="text-xs text-muted mt-2">{{ order.username }} · {{ formatDateTime(order.ordertime) }} · {{ order.items.length }} 种图书</p>
              <p class="text-xs text-muted mt-1 truncate">{{ order.items.map(i => `《${i.bookName}》×${i.quantity}`).join('、') }}</p>
              <p v-if="order.buyerRemark" class="text-xs text-ink mt-1.5 whitespace-pre-line break-words">
                <span class="text-muted">备注：</span>{{ order.buyerRemark }}
              </p>
              <p v-if="orderEffectiveStatus(order) === 'CANCELLED'" class="text-xs text-accent-muted mt-1.5">
                已取消订单（库存已回补），不能再发货<template v-if="order.cancelledAt"> · 取消时间 {{ formatDateTime(order.cancelledAt) }}</template>
              </p>
            </div>
            <div class="flex flex-wrap items-center gap-4">
              <span class="text-base font-semibold text-ink tabular-nums">¥{{ formatPrice(order.price) }}</span>
              <button v-if="orderEffectiveStatus(order) === 'PENDING'" type="button" @click="confirmOrder(order.id)"
                :disabled="confirmingOrderId !== null || batchConfirming" :aria-busy="confirmingOrderId === order.id"
                :aria-label="`确认发货，订单 ${order.id}`" class="btn-primary !px-4 !py-2 text-xs disabled:opacity-60">{{ confirmingOrderId === order.id ? '发货中…' : '确认发货' }}</button>
            </div>
          </div>
          <div v-if="orderLoading && !orderLoadedOnce" class="text-sm text-muted text-center py-10" aria-busy="true">订单加载中…</div>
          <div v-else-if="orderLoadError && !filteredOrders.length" class="text-center py-10" role="alert">
            <p class="text-sm text-muted break-words">订单列表加载失败：{{ orderLoadError }}</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" :disabled="orderLoading" @click="loadOrders()">重新加载</button>
          </div>
          <div v-else-if="orderLoadedOnce && !filteredOrders.length && hasOrderFilter" class="text-center py-10">
            <p class="text-sm text-muted">没有符合条件的订单</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" @click="clearOrderFilters">清除筛选</button>
          </div>
          <p v-else-if="orderLoadedOnce && !filteredOrders.length" class="text-sm text-muted text-center py-10">还没有订单</p>
        </div>
        <PaginationBar :page="orderPage" :total-pages="orderTotalPages" :total-elements="orderTotalElements"
          unit="笔" :disabled="orderLoading || batchConfirming" @change="goOrderPage" />
      </div>

      <!-- FAQ 管理（保存后立即生效于知识库检索与 AI 聊天窗） -->
      <div v-if="tab === 'faqs'" class="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
        <form class="lg:col-span-4 card-surface p-6" novalidate :aria-busy="faqSaving" @submit.prevent="saveFaq">
          <fieldset class="space-y-4 min-w-0" :disabled="faqSaving">
          <h2 class="font-display text-lg font-semibold">{{ editingFaqId ? '编辑常见问题' : '新增常见问题' }}</h2>
          <div>
            <label class="label-text" for="admin-faq-question">问题 *</label>
            <input id="admin-faq-question" name="faqQuestion" v-model="faqForm.question" required aria-required="true" maxlength="200" class="input-field" placeholder="例如：怎么查看我的订单？"
              :aria-invalid="faqErrors.question ? 'true' : undefined" :aria-describedby="faqErrors.question ? 'admin-faq-question-error' : undefined"
              @input="clearFieldError(faqErrors, 'question')" />
            <p v-if="faqErrors.question" id="admin-faq-question-error" class="field-error" role="alert">{{ faqErrors.question }}</p>
          </div>
          <div>
            <label class="label-text" for="admin-faq-answer">回答 *（{{ faqForm.answer.length }}/2000）</label>
            <textarea id="admin-faq-answer" name="faqAnswer" v-model="faqForm.answer" required aria-required="true" rows="5" maxlength="2000" class="input-field resize-none" placeholder="填写客服回答，不会自动编造运费或退换规则"
              :aria-invalid="faqErrors.answer ? 'true' : undefined" :aria-describedby="faqErrors.answer ? 'admin-faq-answer-error' : undefined"
              @input="clearFieldError(faqErrors, 'answer')"></textarea>
            <p v-if="faqErrors.answer" id="admin-faq-answer-error" class="field-error" role="alert">{{ faqErrors.answer }}</p>
          </div>
          <div>
            <label class="label-text" for="admin-faq-keywords">关键词（逗号分隔）</label>
            <input id="admin-faq-keywords" name="faqKeywords" v-model="faqForm.keywords" maxlength="500" class="input-field" placeholder="买书,下单,购物车"
              :aria-invalid="faqErrors.keywords ? 'true' : undefined"
              :aria-describedby="faqErrors.keywords ? 'admin-faq-keywords-hint admin-faq-keywords-error' : 'admin-faq-keywords-hint'"
              @input="clearFieldError(faqErrors, 'keywords')" />
            <p v-if="faqErrors.keywords" id="admin-faq-keywords-error" class="field-error" role="alert">{{ faqErrors.keywords }}</p>
            <p id="admin-faq-keywords-hint" class="text-xs text-muted mt-1">检索命中依据，支持中英文逗号分隔。</p>
          </div>
          <div class="grid grid-cols-2 gap-3 items-end">
            <div>
              <label class="label-text" for="admin-faq-sort-order">排序值</label>
              <input id="admin-faq-sort-order" name="faqSortOrder" v-model.number="faqForm.sortOrder" type="number" inputmode="numeric" class="input-field tabular-nums" />
            </div>
            <label class="flex items-center gap-2 pb-3 text-sm cursor-pointer">
              <input v-model="faqForm.enabled" type="checkbox" class="accent-accent-muted h-4 w-4 rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/60" />
              <span>启用参与检索</span>
            </label>
          </div>
          <p class="text-xs text-muted">保存后，知识库检索与右下角 AI 聊天窗会立即读到最新内容。</p>
          <div class="flex gap-2">
            <button type="submit" :disabled="faqSaving" class="btn-primary flex-1">{{ faqSaving ? '保存中…' : (editingFaqId ? '保存修改' : '添加 FAQ') }}</button>
            <button v-if="editingFaqId" type="button" @click="resetFaqForm" class="btn-ghost">取消</button>
          </div>
          </fieldset>
        </form>

        <div class="lg:col-span-8 space-y-3">
          <div class="flex flex-col sm:flex-row gap-2 sm:items-center sm:justify-between">
            <div class="flex gap-1.5" role="group" aria-label="按启用状态筛选常见问题">
              <button type="button" class="btn-ghost !px-3.5 !py-2 text-xs"
                :class="faqEnabledFilter === '' ? '!bg-brand !text-on-brand' : ''"
                :aria-pressed="faqEnabledFilter === ''"
                :disabled="faqLoading" @click="selectFaqEnabled('')">全部</button>
              <button type="button" class="btn-ghost !px-3.5 !py-2 text-xs"
                :class="faqEnabledFilter === 'true' ? '!bg-brand !text-on-brand' : ''"
                :aria-pressed="faqEnabledFilter === 'true'"
                :disabled="faqLoading" @click="selectFaqEnabled('true')">启用中</button>
              <button type="button" class="btn-ghost !px-3.5 !py-2 text-xs"
                :class="faqEnabledFilter === 'false' ? '!bg-brand !text-on-brand' : ''"
                :aria-pressed="faqEnabledFilter === 'false'"
                :disabled="faqLoading" @click="selectFaqEnabled('false')">已停用</button>
            </div>
            <form class="flex gap-2" role="search" aria-label="搜索常见问题" @submit.prevent="submitFaqSearch">
              <input v-model="faqKeywordInput" type="search" maxlength="100"
                class="input-field !w-full sm:!w-56 !py-2 text-sm"
                placeholder="搜问题 / 回答 / 关键词" aria-label="搜索常见问题" />
              <button type="submit" class="btn-primary !px-4 !py-2 text-xs shrink-0" :disabled="faqLoading">搜索</button>
              <button v-if="faqKeywordInput || faqAppliedQ" type="button"
                class="btn-ghost !px-3 !py-2 text-xs shrink-0" :disabled="faqLoading"
                @click="clearFaqSearch">清除</button>
            </form>
          </div>
          <p v-if="faqs.length && faqLoadError" role="status" class="text-xs text-muted leading-relaxed">
            常见问题列表刷新失败（{{ faqLoadError }}），以下为上次加载的内容。
            <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="faqLoading" @click="loadFaqs()">重新加载</button>
          </p>
          <div v-for="faq in faqs" :key="faq.id" class="card-surface p-5 flex flex-col sm:flex-row sm:items-start gap-4">
            <div class="flex-1 min-w-0">
              <div class="flex flex-wrap items-center gap-2">
                <p class="font-display font-semibold text-sm">{{ faq.question }}</p>
                <span class="rounded-full px-2.5 py-0.5 text-xs" :class="faq.enabled ? 'bg-accent-soft text-accent-muted border border-accent-muted/30' : 'bg-transparent border border-line/60 text-muted'">{{ faq.enabled ? '启用中' : '已停用' }}</span>
                <span class="text-xs text-muted font-mono">#{{ faq.sortOrder }}</span>
              </div>
              <p class="text-xs text-muted mt-2 whitespace-pre-line">{{ faq.answer }}</p>
              <p v-if="faq.keywords" class="text-xs text-muted mt-2">关键词：{{ faq.keywords }}</p>
            </div>
            <div class="flex items-center gap-3 shrink-0">
              <button type="button" role="switch" :aria-checked="faq.enabled" :disabled="togglingFaqId !== null || deletingFaqId !== null" :aria-busy="togglingFaqId === faq.id" @click="toggleFaq(faq)"
                :aria-label="faq.enabled ? `停用常见问题：${faq.question}` : `启用常见问题：${faq.question}`"
                class="relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50"
                :class="faq.enabled ? 'bg-brand' : 'bg-mist'">
                <span class="inline-block h-4 w-4 transform rounded-full transition" :class="faq.enabled ? 'bg-on-brand translate-x-6' : 'bg-surface translate-x-1'"></span>
              </button>
              <button type="button" @click="editFaq(faq)" :aria-label="`编辑常见问题：${faq.question}`" class="text-xs text-muted hover:text-accent-muted rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50">编辑</button>
              <button type="button" @click="removeFaq(faq)" :disabled="deletingFaqId !== null || togglingFaqId !== null" :aria-busy="deletingFaqId === faq.id" :aria-label="`删除常见问题：${faq.question}`" class="text-xs text-muted hover:text-accent-muted rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50 disabled:opacity-50">{{ deletingFaqId === faq.id ? '删除中…' : '删除' }}</button>
            </div>
          </div>
          <div v-if="!faqs.length && faqLoadedOnce && hasFaqFilter" class="text-center py-10">
            <p class="text-sm text-muted">没有匹配的常见问题</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" :disabled="faqLoading" @click="clearFaqFilters">清除筛选</button>
          </div>
          <p v-else-if="!faqs.length && faqLoadedOnce" class="text-sm text-muted text-center py-10">暂无常见问题，可在左侧新增</p>
          <div v-else-if="!faqs.length && faqLoadError" class="text-center py-10" role="alert">
            <p class="text-sm text-muted break-words">常见问题列表加载失败：{{ faqLoadError }}</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" :disabled="faqLoading" @click="loadFaqs()">重新加载</button>
          </div>
          <p v-else-if="!faqs.length" class="text-sm text-muted text-center py-10">正在加载常见问题…</p>
          <PaginationBar :page="faqPage" :total-pages="faqTotalPages" :total-elements="faqTotalElements"
            unit="条" :disabled="faqLoading" @change="goFaqPage" />
        </div>
      </div>

      <!-- 知识库维护：真实概览统计 + 公开检索测试 + FAQ 快捷入口 + 试读章节维护 -->
      <div v-if="tab === 'knowledge'" class="mt-8 space-y-6">
        <!-- 1. 概览统计 -->
        <section class="card-surface p-5 sm:p-6">
          <div class="flex flex-wrap items-center justify-between gap-3 mb-4">
            <div>
              <h2 class="text-lg font-bold text-ink">知识库概览</h2>
              <p class="text-xs text-muted mt-1">数据实时来自数据库聚合；AI 知识库默认无 Key 检索模式，只引用本店书目、FAQ 与公开 10% 上限内试读内容。</p>
            </div>
            <button type="button" class="btn-ghost !px-4 !py-2 text-xs" :disabled="kbOverviewLoading" @click="loadKnowledgeOverview">
              {{ kbOverviewLoading ? '刷新中…' : '刷新统计' }}
            </button>
          </div>

          <div v-if="kbOverviewError" class="rounded-lg border border-line/60 bg-canvas p-4 flex flex-wrap items-center justify-between gap-3">
            <p class="text-sm text-ink">知识库概览加载失败：{{ kbOverviewError }}</p>
            <button type="button" class="btn-primary !px-4 !py-2 text-xs" @click="loadKnowledgeOverview">重试</button>
          </div>
          <div v-else-if="kbOverviewLoading && !kbOverview" class="py-10 text-center text-sm text-muted">正在统计知识库数据…</div>
          <div v-else class="grid grid-cols-2 md:grid-cols-3 xl:grid-cols-6 gap-3">
            <div class="rounded-lg border border-line/60 bg-canvas p-3.5">
              <p class="text-xs text-muted">书目数</p>
              <p class="text-2xl font-bold text-ink mt-1.5 tabular-nums">{{ kbOverview?.bookCount ?? 0 }}</p>
              <p class="text-xs text-muted mt-1">本店在库图书</p>
            </div>
            <div class="rounded-lg border border-line/60 bg-canvas p-3.5">
              <p class="text-xs text-muted">分类数</p>
              <p class="text-2xl font-bold text-ink mt-1.5 tabular-nums">{{ kbOverview?.categoryCount ?? 0 }}</p>
              <p class="text-xs text-muted mt-1">全部图书分类</p>
            </div>
            <div class="rounded-lg border border-line/60 bg-canvas p-3.5">
              <p class="text-xs text-muted">FAQ 数</p>
              <p class="text-2xl font-bold text-ink mt-1.5 tabular-nums">{{ kbOverview?.faqCount ?? 0 }}</p>
              <p class="text-xs text-muted mt-1">启用中 {{ kbOverview?.enabledFaqCount ?? 0 }} 条</p>
            </div>
            <div class="rounded-lg border border-preview-teal/30 bg-preview-teal-soft/60 p-3.5">
              <p class="text-xs text-preview-teal-text font-medium">试读章节数</p>
              <p class="text-2xl font-bold text-preview-teal-text mt-1.5 tabular-nums">{{ kbOverview?.previewChapterCount ?? 0 }}</p>
              <p class="text-xs text-muted mt-1">覆盖 {{ kbOverview?.previewCoveredBookCount ?? 0 }} 本图书</p>
            </div>
            <div class="rounded-lg border border-line/60 bg-canvas p-3.5">
              <p class="text-xs text-muted">零结果词数</p>
              <p class="text-2xl font-bold text-ink mt-1.5 tabular-nums">{{ kbOverview?.zeroResultKeywordCount ?? 0 }}</p>
              <p class="text-xs text-muted mt-1">近 {{ kbOverview?.zeroResultWindowDays ?? 30 }} 天去重词数</p>
            </div>
            <div class="rounded-lg border border-line/60 bg-canvas p-3.5 flex flex-col justify-between">
              <p class="text-xs text-muted">试读公开口径</p>
              <p class="text-sm font-semibold text-ink mt-1.5">前 10% 字数截断</p>
              <p class="text-xs text-muted mt-1">超上限章节不返回正文</p>
            </div>
          </div>

          <div v-if="kbOverview?.zeroResultKeywords?.length" class="mt-4 pt-4 border-t border-line/60">
            <p class="text-xs font-medium text-ink mb-2">近期零结果搜索词（点击可直接测检索）：</p>
            <div class="flex flex-wrap gap-2">
              <button
                v-for="row in kbOverview.zeroResultKeywords"
                :key="row.keyword"
                type="button"
                class="rounded-full border border-line/60 bg-surface px-3 py-1 text-xs text-ink hover:border-brand/50 hover:text-brand-text transition"
                :title="`近 ${kbOverview.zeroResultWindowDays} 天零结果 ${row.count} 次`"
                @click="runKnowledgeSearch(row.keyword)"
              >{{ row.keyword }} <span class="text-muted">({{ row.count }})</span></button>
            </div>
          </div>
        </section>

        <!-- 2. 检索测试框 -->
        <section class="card-surface p-5 sm:p-6">
          <div class="flex flex-wrap items-center justify-between gap-2 mb-4">
            <h2 class="text-lg font-bold text-ink">检索测试</h2>
            <span class="text-xs text-muted">调用公开 GET /api/kb/search，与前台 AI 助手同一检索源</span>
          </div>
          <form class="flex flex-col sm:flex-row gap-2.5" @submit.prevent="runKnowledgeSearch()">
            <label for="kb-test-input" class="sr-only">检索测试关键词</label>
            <input id="kb-test-input" name="kbTestQuery" v-model="kbTestQuery" type="search" maxlength="100"
              placeholder="输入书名、作者、FAQ 关键词或试读章节标题关键词…" class="input-field flex-1 min-w-0" />
            <button type="submit" class="btn-primary !px-6 shrink-0" :disabled="kbTestLoading">
              {{ kbTestLoading ? '检索中…' : '检索测试' }}
            </button>
          </form>

          <p v-if="kbTestError" class="mt-4 text-sm text-brand-text">{{ kbTestError }}</p>
          <template v-if="kbTestResult && !kbTestLoading">
            <p class="mt-4 rounded-lg bg-canvas px-4 py-3 text-xs sm:text-sm text-ink">{{ kbTestResult.message }}</p>
            <div class="mt-4 grid grid-cols-1 lg:grid-cols-3 gap-4">
              <!-- 命中图书 -->
              <div class="rounded-lg border border-line/60 p-4 min-w-0">
                <h3 class="text-sm font-semibold text-ink mb-3">命中图书（{{ kbTestResult.books.length }}）</h3>
                <div v-if="kbTestResult.books.length" class="space-y-3">
                  <div v-for="b in kbTestResult.books" :key="b.id" class="border-b border-line/60 last:border-0 pb-3 last:pb-0">
                    <div class="flex items-center justify-between gap-2">
                      <RouterLink :to="`/books/${b.id}`" class="text-sm font-medium text-ink hover:text-brand-text truncate">《{{ b.name }}》</RouterLink>
                      <StockBadge :stock="b.stock" />
                    </div>
                    <p class="text-xs text-muted mt-1">{{ b.author }} · <span class="text-brand-text font-semibold">¥{{ formatPrice(b.price) }}</span></p>
                  </div>
                </div>
                <p v-else class="text-xs text-muted py-4">本次未命中图书</p>
              </div>

              <!-- 命中 FAQ -->
              <div class="rounded-lg border border-line/60 p-4 min-w-0">
                <h3 class="text-sm font-semibold text-ink mb-3">命中常见问题（{{ kbTestResult.faqs.length }}）</h3>
                <div v-if="kbTestResult.faqs.length" class="space-y-2.5">
                  <details v-for="(f, idx) in kbTestResult.faqs" :key="idx" class="rounded-lg border border-line/60 bg-canvas px-3 py-2 text-xs" open>
                    <summary class="cursor-pointer font-medium text-ink">{{ f.question }}</summary>
                    <p class="text-muted mt-2 leading-relaxed whitespace-pre-line">{{ f.answer }}</p>
                  </details>
                </div>
                <p v-else class="text-xs text-muted py-4">本次未命中常见问题</p>
              </div>

              <!-- 命中试读（只含公开 10% 上限内片段） -->
              <div class="rounded-lg border border-preview-teal/30 p-4 min-w-0">
                <h3 class="text-sm font-semibold text-ink mb-3">命中试读章节（{{ kbTestResult.previews?.length || 0 }}）</h3>
                <div v-if="kbTestResult.previews?.length" class="space-y-3">
                  <div v-for="(p, idx) in kbTestResult.previews" :key="`${p.bookId}-${p.chapterNo}-${idx}`" class="border-b border-line/60 last:border-0 pb-3 last:pb-0">
                    <div class="flex items-center justify-between gap-2">
                      <p class="text-xs font-medium text-ink truncate">《{{ p.bookName }}》</p>
                      <span class="shrink-0 rounded bg-preview-teal-soft px-1.5 py-0.5 text-xs font-medium text-preview-teal-text">来源 {{ p.source }} · 前{{ p.previewPercent }}%</span>
                    </div>
                    <p class="text-xs text-ink mt-1.5">第 {{ p.chapterNo }} 章 · {{ p.chapterTitle }}</p>
                    <p v-if="p.snippet" class="text-xs text-muted mt-1 leading-relaxed">{{ p.snippet }}</p>
                    <p v-else class="text-xs text-muted mt-1">仅标题命中（该章正文不在公开试读上限内，不返回正文）</p>
                    <RouterLink :to="`/books/${p.bookId}`" class="inline-block text-xs text-preview-teal-text hover:underline mt-1">查看该书详情 →</RouterLink>
                  </div>
                </div>
                <p v-else class="text-xs text-muted py-4">本次未命中试读章节</p>
              </div>
            </div>
          </template>
        </section>

        <!-- 3. FAQ 管理入口保留 -->
        <section class="card-surface px-5 py-4 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div>
            <h2 class="text-base font-semibold text-ink">FAQ 常见问题维护</h2>
            <p class="text-xs text-muted mt-1">现有 FAQ 新增、编辑、启停、删除功能完整保留在「FAQ 管理」页签，保存后实时作用于知识库检索。</p>
          </div>
          <button type="button" class="btn-ghost !px-4 !py-2 text-xs shrink-0 hover:!text-brand-text" @click="tab = 'faqs'">前往 FAQ 管理 →</button>
        </section>

        <!-- 4. 试读章节维护 -->
        <section class="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
          <!-- 左：选书 + 表单 -->
          <div class="lg:col-span-5 card-surface p-5 space-y-4 lg:sticky lg:top-20">
            <div>
              <h2 class="text-lg font-bold text-ink">试读章节维护</h2>
              <p class="text-xs text-muted mt-1 leading-relaxed">
                公开试读按该书全部试读章节总字数的 10% 严格截断，后台保存的是完整章节正文；超出上限部分不会公开返回。演示导读类内容请在标题或正文注明「演示试读」。
              </p>
            </div>

            <!-- 选书（关键词搜索 + 下拉选择） -->
            <form class="flex gap-2" role="search" aria-label="搜索要维护试读的图书" @submit.prevent="searchPreviewBookOptions(false)">
              <label for="preview-book-kw" class="sr-only">搜索要维护试读的图书</label>
              <input id="preview-book-kw" name="previewBookKeyword" v-model="previewBookKeyword" type="search" maxlength="60" placeholder="按书名/作者搜索图书…" class="input-field !py-2 text-xs flex-1 min-w-0" />
              <button type="submit" class="btn-ghost !px-3 !py-2 text-xs shrink-0" :disabled="previewBookLoading">
                {{ previewBookLoading ? '…' : '搜书' }}
              </button>
            </form>
            <div>
              <label for="preview-book-select" class="label-text">选择图书</label>
              <select id="preview-book-select" name="previewBook" v-model="previewBookId" class="input-field !py-2.5 text-sm"
                :aria-invalid="previewErrors.bookId ? 'true' : undefined" :aria-describedby="previewErrors.bookId ? 'preview-book-error' : undefined"
                @change="onPreviewBookSelect">
                <option value="" disabled>请选择图书（当前候选 {{ previewBookOptions.length }} 本）</option>
                <option v-for="b in previewBookOptions" :key="b.id" :value="b.id">{{ b.name }} · {{ b.author }}</option>
              </select>
              <p v-if="previewErrors.bookId" id="preview-book-error" class="field-error" role="alert">{{ previewErrors.bookId }}</p>
            </div>

            <form class="space-y-3.5 pt-3 border-t border-line/60" novalidate @submit.prevent="savePreviewChapter">
              <div class="flex items-center justify-between">
                <h3 class="text-sm font-semibold text-ink">{{ editingPreviewId ? '编辑试读章节' : '新增试读章节' }}</h3>
                <span v-if="previewBookTitle" class="text-xs text-muted truncate max-w-[180px]">{{ previewBookTitle }}</span>
              </div>
              <div>
                <label class="label-text" for="admin-preview-chapter-no">章序（整数，同书内唯一）*</label>
                <input id="admin-preview-chapter-no" name="previewChapterNo" v-model.number="previewForm.chapterNo" type="number" inputmode="numeric" min="1" step="1" required aria-required="true" class="input-field tabular-nums"
                  :aria-invalid="previewErrors.chapterNo ? 'true' : undefined" :aria-describedby="previewErrors.chapterNo ? 'admin-preview-chapter-no-error' : undefined"
                  @input="clearFieldError(previewErrors, 'chapterNo')" />
                <p v-if="previewErrors.chapterNo" id="admin-preview-chapter-no-error" class="field-error" role="alert">{{ previewErrors.chapterNo }}</p>
              </div>
              <div>
                <label class="label-text" for="admin-preview-title">章节标题 *（{{ previewForm.title.length }}/200）</label>
                <input id="admin-preview-title" name="previewTitle" v-model="previewForm.title" maxlength="200" required aria-required="true" placeholder="例如：演示试读 · 核心看点导读" class="input-field"
                  :aria-invalid="previewErrors.title ? 'true' : undefined" :aria-describedby="previewErrors.title ? 'admin-preview-title-error' : undefined"
                  @input="clearFieldError(previewErrors, 'title')" />
                <p v-if="previewErrors.title" id="admin-preview-title-error" class="field-error" role="alert">{{ previewErrors.title }}</p>
              </div>
              <div>
                <label class="label-text" for="admin-preview-content">章节正文 *（{{ previewForm.content.length }}/20000）</label>
                <textarea id="admin-preview-content" name="previewContent" v-model="previewForm.content" rows="6" maxlength="20000" required aria-required="true" placeholder="填写该章公开试读内容。注意：公开接口只按总字数 10% 返回，超出部分读者需购买后阅读。" class="input-field resize-y leading-relaxed"
                  :aria-invalid="previewErrors.content ? 'true' : undefined" :aria-describedby="previewErrors.content ? 'admin-preview-content-error' : undefined"
                  @input="clearFieldError(previewErrors, 'content')"></textarea>
                <p v-if="previewErrors.content" id="admin-preview-content-error" class="field-error" role="alert">{{ previewErrors.content }}</p>
              </div>
              <div class="flex gap-2">
                <button type="submit" class="btn-primary flex-1" :disabled="previewSaving || !previewBookId">
                  {{ previewSaving ? '保存中…' : (editingPreviewId ? '保存修改' : '新增章节') }}
                </button>
                <button v-if="editingPreviewId" type="button" class="btn-ghost" :disabled="previewSaving" @click="resetPreviewForm">取消编辑</button>
                <button v-else type="button" class="btn-ghost" :disabled="!previewChapters.length" @click="resetPreviewForm">下一章</button>
              </div>
            </form>
          </div>

          <!-- 右：章节列表 -->
          <div class="lg:col-span-7 space-y-3 min-w-0">
            <div class="flex flex-wrap items-center justify-between gap-2 px-1">
              <h3 class="text-sm font-semibold text-ink">
                {{ previewBookTitle ? `《${previewBookTitle}》试读章节` : '试读章节列表' }}（{{ previewChapters.length }}）
              </h3>
              <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="previewChaptersLoading || !previewBookId" @click="loadPreviewChapters">
                刷新列表
              </button>
            </div>

            <div v-if="previewChaptersLoading" class="card-surface py-12 text-center text-sm text-muted">正在加载该书试读章节…</div>
            <div v-else-if="previewChaptersError" class="card-surface px-5 py-4 flex flex-wrap items-center justify-between gap-3">
              <p class="text-sm text-ink">{{ previewChaptersError }}</p>
              <button type="button" class="btn-primary !px-4 !py-2 text-xs" @click="loadPreviewChapters">重试</button>
            </div>
            <template v-else>
              <div v-for="row in previewChapters" :key="row.id"
                class="card-surface p-4 sm:p-5"
                :class="editingPreviewId === row.id ? 'ring-1 ring-brand border-brand' : ''">
                <div class="flex items-start justify-between gap-4">
                  <div class="min-w-0 flex-1">
                    <div class="flex flex-wrap items-center gap-2">
                      <span class="rounded bg-preview-teal-soft px-2 py-0.5 text-xs font-semibold text-preview-teal-text">第 {{ row.chapterNo }} 章</span>
                      <p class="text-sm font-semibold text-ink break-words">{{ row.title }}</p>
                      <span class="text-xs text-muted">完整 {{ row.charCount }} 字</span>
                    </div>
                    <p class="text-xs text-muted mt-2 whitespace-pre-wrap leading-relaxed line-clamp-3 break-words">{{ row.content }}</p>
                    <p class="text-xs text-muted mt-2">更新时间：{{ row.updatedAt ? formatDateTime(row.updatedAt) : '—' }}</p>
                  </div>
                  <div class="flex items-center gap-2 shrink-0">
                    <button type="button" class="btn-ghost !px-3 !py-1.5 text-xs" :disabled="previewSaving" @click="editPreviewChapter(row)">编辑</button>
                    <button type="button" class="rounded-lg border border-line/60 bg-surface px-3 py-1.5 text-xs text-brand-text hover:bg-brand-soft transition disabled:opacity-60"
                      :disabled="previewDeletingId !== null" @click="removePreviewChapter(row)">
                      {{ previewDeletingId === row.id ? '删除中…' : '删除' }}
                    </button>
                  </div>
                </div>
              </div>
              <p v-if="!previewChapters.length" class="card-surface py-12 text-center text-sm text-muted">
                {{ previewBookId ? '该书还没有试读章节，可在左侧新增；未维护试读的图书前台会如实显示暂未开放试读。' : '请先搜索并选择一本图书。' }}
              </p>
            </template>
          </div>
        </section>
      </div>

      <!-- 操作审计（只读）：后台写操作自动留痕，按时间倒序，无删除/修改入口 -->
      <div v-if="tab === 'audit'" class="mt-8">
        <div class="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3 mb-5">
          <div>
            <h2 class="font-display text-lg font-semibold">操作审计</h2>
            <p class="text-xs text-muted mt-1">后台写操作自动留痕，按时间倒序；仅可查询，不提供删除或修改。</p>
          </div>
          <div class="flex flex-col sm:flex-row gap-2 sm:items-center">
            <form class="flex gap-2" role="search" aria-label="搜索审计记录" @submit.prevent="submitAuditSearch">
              <input v-model="auditKeywordInput" type="search" maxlength="100"
                class="input-field !w-full sm:!w-64 !py-2 text-sm"
                placeholder="搜管理员 / 动作 / 对象 / 摘要" aria-label="搜索审计记录" />
              <button type="submit" class="btn-primary !px-4 !py-2 text-xs shrink-0" :disabled="auditLoading">搜索</button>
              <button v-if="auditKeywordInput || auditAppliedQ" type="button"
                class="btn-ghost !px-3 !py-2 text-xs shrink-0" :disabled="auditLoading"
                @click="clearAuditSearch">清除</button>
            </form>
            <select v-model="auditAction" @change="applyAuditFilter"
              class="input-field !w-full sm:!w-auto !py-2 text-sm" aria-label="按动作筛选审计记录">
              <option value="">全部动作</option>
              <option v-for="opt in AUDIT_ACTION_OPTIONS" :key="opt.value" :value="opt.value">{{ opt.label }}</option>
            </select>
          </div>
        </div>

        <p v-if="auditLogs.length && auditLoadError" role="status" class="text-xs text-muted leading-relaxed mb-3">
          操作审计刷新失败（{{ auditLoadError }}），以下为上次加载的内容。
          <button type="button" class="text-accent-muted hover:underline rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-muted/50" :disabled="auditLoading" @click="loadAuditLogs()">重新加载</button>
        </p>
        <div class="card-surface overflow-x-auto">
          <table v-if="auditLogs.length" class="w-full min-w-[720px] text-left text-sm">
            <caption class="sr-only">后台操作审计记录，按时间倒序</caption>
            <thead class="border-b border-line/60 text-xs text-muted">
              <tr>
                <th scope="col" class="px-4 py-3 font-medium">时间</th>
                <th scope="col" class="px-4 py-3 font-medium">管理员</th>
                <th scope="col" class="px-4 py-3 font-medium">动作</th>
                <th scope="col" class="px-4 py-3 font-medium">对象</th>
                <th scope="col" class="px-4 py-3 font-medium">摘要</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="log in auditLogs" :key="log.id"
                class="border-b border-line/60 last:border-0 transition hover:bg-accent-soft/40">
                <td class="px-4 py-3 text-xs text-muted whitespace-nowrap">{{ formatAuditTime(log.createdAt) }}</td>
                <td class="px-4 py-3 text-xs">{{ log.adminUsername }}</td>
                <td class="px-4 py-3">
                  <span class="rounded-full bg-mist text-secondary px-2.5 py-0.5 text-xs">{{ auditActionLabel(log.action) }}</span>
                </td>
                <td class="px-4 py-3 text-xs text-muted font-mono whitespace-nowrap" :title="log.targetId || ''">{{ auditTargetLabel(log.targetType, log.targetId) }}</td>
                <td class="px-4 py-3 text-xs text-ink">{{ log.summary }}</td>
              </tr>
            </tbody>
          </table>
          <div v-else-if="!auditLoading && auditLoadedOnce && hasAuditFilter" class="px-6 py-9 text-center">
            <h3 class="font-display text-lg font-semibold">没有匹配的审计记录</h3>
            <p class="text-xs text-muted mt-2">换个关键词或动作再试，或清除筛选看全部记录。</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" @click="clearAuditFilters">清除筛选</button>
          </div>
          <div v-else-if="!auditLoading && auditLoadError" class="px-6 py-9 text-center" role="alert">
            <h3 class="font-display text-lg font-semibold">操作审计加载失败</h3>
            <p class="text-xs text-muted mt-2 break-words">{{ auditLoadError }}</p>
            <button type="button" class="btn-ghost !px-5 !py-2 text-xs mt-4" :disabled="auditLoading" @click="loadAuditLogs()">重新加载</button>
          </div>
          <div v-else-if="!auditLoading && auditLoadedOnce" class="px-6 py-9 text-center">
            <h3 class="font-display text-lg font-semibold">还没有后台操作记录</h3>
            <p class="text-xs text-muted mt-2">完成一次后台操作（如新增图书、确认发货）后，记录会自动出现在这里。</p>
          </div>
          <p v-else class="text-sm text-muted text-center py-14" aria-busy="true" role="status">正在加载操作记录…</p>
        </div>

        <p v-if="auditLoadedOnce && auditTotalPages <= 1" class="text-xs text-muted mt-5">共 {{ auditTotalElements }} 条</p>
        <PaginationBar :page="auditPage" :total-pages="auditTotalPages" :total-elements="auditTotalElements"
          unit="条" :disabled="auditLoading" @change="goAuditPage" />
      </div>
      </div>
      </div>
    </template>
  </div>
</template>
