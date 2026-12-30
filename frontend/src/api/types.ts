export interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
  timestamp: string
  /** 请求追踪标识，与响应头 X-Request-Id 同值；报障时提供此值可定位服务端日志 */
  requestId?: string | null
}

export interface Category {
  id: string
  name: string
  description: string | null
  /** 分类下真实图书本数（后端恒返回 long，无书为 0；未分类图书不计入任何分类） */
  bookCount: number
  /** 展示排序值：后端已按 sortOrder 升序、同值按名称升序返回，前端直接按接口顺序渲染 */
  sortOrder: number
}

/** POST /api/admin/categories/{id}/merge 响应 data：源分类已删除，targetCategory.bookCount 为合并后真实本数。 */
export interface CategoryMergeResult {
  sourceName: string
  targetCategory: Category
  movedCount: number
}

export interface Book {
  id: string
  name: string
  author: string
  price: number
  image: string | null
  description: string | null
  categoryId: string | null
  categoryName: string | null
  /** NULL=未维护/未知, 0=缺货, >0=在售库存 */
  stock: number | null
  /** 真实平均分（保留一位小数）；无评价时 null（不是编造的 0 分），与详情页评价区口径一致 */
  averageRating: number | null
  /** 真实评价条数；无评价时 0 */
  reviewCount: number
}

/** 相关推荐理由：同作者 / 同分类 / 热门补齐（补齐项如实标注，不冒充同分类）。 */
export type RelatedBookReason = 'SAME_AUTHOR' | 'SAME_CATEGORY' | 'POPULAR'

/** GET /api/books/{id}/related 单项：Book 现有字段 + reason。 */
export interface RelatedBook extends Book {
  reason: RelatedBookReason
}

/** 搜索联想命中类型：书名命中（含前缀/子串）为 TITLE，仅作者命中为 AUTHOR。 */
export type BookSuggestMatchType = 'TITLE' | 'AUTHOR'

/** GET /api/books/suggest 精简联想项：不携带评分或库存。 */
export interface BookSuggestion {
  id: string
  name: string
  author: string
  categoryName: string | null
  price: number
  imageUrl: string | null
  matchType: BookSuggestMatchType
}

/** GET /api/books/hot-keywords 单项：规范化关键词与近 7 天真实搜索次数（无数据时接口返回 []）。 */
export interface HotKeyword {
  keyword: string
  count: number
}

export interface PageResponse<T> {
  items: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

/** GET /api/books?sort= 的 5 个合法值；name = 综合（默认，书名升序）。 */
export type BookSort = 'name' | 'priceAsc' | 'priceDesc' | 'ratingDesc' | 'reviewCountDesc'

/** 列表排序/筛选状态（与 URL query 一一对应，刷新或分享链接可恢复）。 */
export interface CatalogFilters {
  sort: BookSort
  inStockOnly: boolean
  minPrice?: number
  maxPrice?: number
}

/** api.books 的全部可选参数：不传新参数时后端行为与旧版完全一致。 */
export interface BookListParams {
  page?: number
  size?: number
  categoryId?: string
  q?: string
  sort?: BookSort
  inStockOnly?: boolean
  minPrice?: number
  maxPrice?: number
}

export interface User {
  id: string
  username: string
  phone: string
  cellphone: string
  email: string
  address: string
  admin: boolean
}

export interface AuthResult {
  token: string
  refreshToken?: string | null
  expiresIn?: number
  tokenType?: string
  user: User
}

export interface CartItem {
  bookId: string
  name: string
  author: string
  unitPrice: number
  image: string | null
  quantity: number
  subtotal: number
  stock: number | null
}

export interface Cart {
  cartToken: string
  items: CartItem[]
  totalQuantity: number
  totalPrice: number
  warnings?: string[]
}

export interface OrderItem {
  id: string
  bookId: string | null
  bookName: string
  author: string
  image: string | null
  unitPrice: number
  quantity: number
  subtotal: number
}

/** 订单状态机四态：与后端 orders.status 一致；旧 state 布尔列同步（SHIPPED/COMPLETED=true）。 */
export type OrderStatus = 'PENDING' | 'SHIPPED' | 'COMPLETED' | 'CANCELLED'

export interface Order {
  id: string
  ordertime: string
  price: number
  state: boolean
  stateLabel: string
  userId: string
  username: string
  items: OrderItem[]
  /** 下单时的收货快照；历史订单为 null，前端显示「历史订单未记录收货信息」，不编造 */
  receiverName: string | null
  receiverPhone: string | null
  shippingAddress: string | null
  status: OrderStatus
  statusLabel: string
  shippedAt: string | null
  completedAt: string | null
  cancelledAt: string | null
  /** 买家下单备注（选填，最多 200 字）；未填与历史订单为 null */
  buyerRemark: string | null
  /** 实际优惠金额（历史订单/未用券为 0） */
  discountAmount: number
  couponId: string | null
  couponName: string | null
  /** NORMAL=普通下单，SECKILL=秒杀异步落单 */
  source: 'NORMAL' | 'SECKILL' | string
  seckillRequestId: string | null
}

/** GET /api/orders（我的订单）可选参数：page 默认 1、size 默认 10（后端钳制 page≥1、size 1~50）；status 空=全部；q 为订单号/书名关键词。 */
export interface MyOrdersParams {
  page?: number
  size?: number
  status?: OrderStatus | ''
  q?: string
}

/**
 * GET /api/admin/orders（运营台订单）可选参数：page 默认 1、size 默认 10（后端钳制 page≥1、size 1~50）；
 * status 空=全部且优先于旧 state（false=只 PENDING、true=SHIPPED+COMPLETED，历史 status=null 按 state 推导）；
 * q 为订单号/书名/用户名关键词。响应 PageResponse<Order>，totalElements 为真实总数（概览统计走 /admin/overview 全量聚合）。
 */
export interface AdminOrdersParams {
  page?: number
  size?: number
  status?: OrderStatus | ''
  state?: boolean
  q?: string
}

/** 批量确认发货逐单结果类型：SHIPPED=本次真正流转，ALREADY_SHIPPED=此前已发货幂等跳过，FAILED=失败。 */
export type OrderConfirmBatchOutcome = 'SHIPPED' | 'ALREADY_SHIPPED' | 'FAILED'

export interface OrderConfirmBatchResultItem {
  orderId: string | null
  outcome: OrderConfirmBatchOutcome
  message: string
}

/** POST /api/admin/orders/confirm-batch 响应 data：逐单独立处理、部分失败不回滚其他已成功单。 */
export interface OrderConfirmBatchResult {
  total: number
  shippedCount: number
  alreadyShippedCount: number
  failedCount: number
  results: OrderConfirmBatchResultItem[]
}

/**
 * POST /api/orders/{id}/buy-again 单条合并明细：requestedQuantity 为合并同书多行后的请求数量，
 * addedQuantity 为本次实际加入数量；全量加入 reason 为「已加入」，封顶/跳过均带人话原因。
 */
export interface BuyAgainItemResult {
  bookId: string | null
  bookName: string
  requestedQuantity: number
  addedQuantity: number
  reason: string
}

/**
 * POST /api/orders/{id}/buy-again 响应 data：
 * - added：实际加入数量 > 0 的明细（含部分封顶加入，reason 注明封顶原因）；
 * - skipped：实际加入数量 = 0 的明细（完全跳过）；
 * - addedTotalQuantity：本次共加入件数；
 * - skippedCount：未全量加入的条数 = skipped.length + added 中部分封顶的条数。
 */
export interface BuyAgainResult {
  cart: Cart
  added: BuyAgainItemResult[]
  skipped: BuyAgainItemResult[]
  addedTotalQuantity: number
  skippedCount: number
}

/** 收货地址簿行：无 userId 字段，归属只由后端登录会话决定。 */
export interface Address {
  id: string
  receiver: string
  phone: string
  province: string
  city: string
  district: string
  detail: string
  label: string | null
  isDefault: boolean
  createdAt: string
  updatedAt: string
}

/** 新增/修改本人地址：不含 userId，伪造也无效；label 可空，isDefault 可选。 */
export interface AddressPayload {
  receiver: string
  phone: string
  province: string
  city: string
  district: string
  detail: string
  label?: string | null
  isDefault?: boolean
}

export interface KbBookHit {
  id: string
  name: string
  author: string
  price: number
  stock: number | null
  description: string
  score: number
}

export interface KbFaqHit {
  question: string
  answer: string
  score: number
}

/** 知识库检索中的试读命中：source 固定为 "preview"，snippet 只取公开 10% 上限内正文。 */
export interface KbPreviewHit {
  source: 'preview' | string
  bookId: string
  bookName: string
  chapterNo: number
  chapterTitle: string
  snippet: string
  previewPercent: number
  score: number
}

export interface KbSearchResult {
  query: string
  message: string
  books: KbBookHit[]
  faqs: KbFaqHit[]
  /** 公开 10% 上限内试读命中；旧后端或未启用时可能缺省，前端按 [] 处理。 */
  previews?: KbPreviewHit[]
}

export interface AiChatResult {
  answer: string
  mode: 'rag' | 'retrieval-fallback'
  query: string
  books: KbBookHit[]
  faqs: KbFaqHit[]
  /** 仅知识库零命中时返回的真实图书推荐（不混入 books 冒充命中）；库里无书时为空数组。 */
  recommendations?: KbBookHit[]
  previews?: KbPreviewHit[]
}

/** GET /api/books/{id}/preview 中的单章：charCount 为整章完整字数，content 只含上限内安全正文。 */
export interface BookPreviewChapter {
  chapterNo: number
  title: string
  content: string
  charCount: number
  readable: boolean
  truncated: boolean
}

/** GET /api/books/{id}/preview 公开试读响应。 */
export interface BookPreview {
  bookId: string
  totalChapters: number
  totalChars: number
  previewLimitChars: number
  previewPercent: number
  chapters: BookPreviewChapter[]
  hasPreview: boolean
}

/** 后台试读章节 CRUD 行（管理端可见完整正文）。 */
export interface AdminPreviewChapter {
  id: string
  bookId: string
  chapterNo: number
  title: string
  content: string
  charCount: number
  createdAt: string | null
  updatedAt: string | null
}

export interface PreviewChapterPayload {
  chapterNo: number
  title: string
  content: string
}

/** GET /api/admin/knowledge/overview：后台知识库维护概览真实聚合。 */
export interface KnowledgeOverview {
  bookCount: number
  categoryCount: number
  faqCount: number
  enabledFaqCount: number
  previewChapterCount: number
  previewCoveredBookCount: number
  zeroResultWindowDays: number
  zeroResultKeywordCount: number
  zeroResultKeywords: ZeroResultKeyword[]
}

export interface RegisterPayload {
  username: string
  password: string
  phone: string
  cellphone: string
  email: string
  address: string
}

/** 登录态自助资料修改：仅含 user 表已有字段，不含 userId / username / admin。 */
export interface ProfilePayload {
  phone: string
  cellphone: string
  email: string
  address: string
}

export interface ChangePasswordPayload {
  currentPassword: string
  newPassword: string
}

export interface BookPayload {
  name: string
  author: string
  price: number
  image?: string | null
  description?: string | null
  categoryId: string
  /** 可空：留空=库存未知，0=缺货，>0=在售库存 */
  stock?: number | null
}

/** 后台图书批量导入单行（对应后端 BookImportRow）：price/stock 允许传字符串以便后端按行报错而不整批 400。 */
export interface BookImportRow {
  name: string | null
  author: string | null
  price: number | string | null
  categoryId?: string | null
  categoryName?: string | null
  /** 可空（库存未知）；0=缺货，>=0 整数 */
  stock?: number | string | null
  description?: string | null
  image?: string | null
}

export interface BookImportResultItem {
  /** 1 起数据行行号（对应 books 数组下标 + 1，顺序与输入一致） */
  index: number
  name: string | null
  success: boolean
  /** 成功且非 dryRun 时有值 */
  bookId: string | null
  message: string
}

/** POST /api/admin/books/import 响应 data：部分成功允许，好行入库、坏行跳过并给出人话原因。 */
export interface BookImportResult {
  dryRun: boolean
  total: number
  successCount: number
  failureCount: number
  results: BookImportResultItem[]
}

export interface Faq {
  id: string
  question: string
  answer: string
  /** 逗号分隔的关键词 */
  keywords: string
  sortOrder: number
  enabled: boolean
  createdAt: string | null
  updatedAt: string | null
}

export interface FaqPayload {
  question: string
  answer: string
  keywords?: string
  sortOrder?: number
  enabled?: boolean
}

/** 收藏项：完整图书信息（复用 Book，含真实 stock）+ 收藏时间（ISO-8601，无时区）。 */
export interface Favorite {
  book: Book
  favoritedAt: string
}

/** 公开评价行：不含 userId 等内部标识，username 是发表时的展示名快照。 */
export interface BookReview {
  id: string
  username: string
  rating: number
  content: string
  /** 已购评价：作者在本店有该书未取消订单时为 true；未购不禁止发表、只是无此标。旧接口无此字段时按未购处理。 */
  verifiedPurchase?: boolean
  createdAt: string
  updatedAt: string
}

/**
 * 公开评价汇总 + 服务端分页：averageRating / reviewCount / ratingDistribution 为全量真实口径
 * （不受星级筛选与分页影响，无评价时 averageRating 为 null、不是编造的 0 分）；
 * reviews 只含当前页，totalElements 为筛选后条数；mine 为登录且本人已评价时的本人评价
 * （不含 userId），未登录/未评价为 null；ratingDistribution 键 "1"~"5" 为各星级真实条数。
 */
export interface BookReviewSummary {
  averageRating: number | null
  reviewCount: number
  reviews: BookReview[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  mine: BookReview | null
  ratingDistribution: Record<string, number>
}

/** GET /api/books/{bookId}/reviews 可选参数：page 默认 1、size 默认 10（后端钳制 page≥1、size 1~50）；rating 空=全部星级。 */
export interface ReviewsParams {
  page?: number
  size?: number
  rating?: number | null
}

/** 「我的评价」列表行：实时书名/作者/封面 + 本人评分/内容/时间，不含 userId。 */
export interface MyReview {
  id: string
  bookId: string
  bookName: string
  author: string
  image: string | null
  rating: number
  content: string
  createdAt: string
  updatedAt: string
}

/** 发表/修改本人评价：只有评分与内容，绝不传 userId / username。 */
export interface ReviewPayload {
  rating: number
  content: string
}

/** 站内通知类型：与后端 user_notification.type 一致；STOCK_ARRIVED 为缺货到货提醒，PRICE_DROP 为收藏降价提醒。 */
export type NotificationType =
  | 'ORDER_CREATED'
  | 'ORDER_SHIPPED'
  | 'ORDER_COMPLETED'
  | 'ORDER_CANCELLED'
  | 'STOCK_ARRIVED'
  | 'PRICE_DROP'

/** 本人通知行：不含 userId（归属只由后端登录会话决定）；relatedOrderId 可空；link 为可空站内跳转路径（到货/降价通知跳图书详情）。 */
export interface Notification {
  id: string
  type: NotificationType | string
  title: string
  content: string
  relatedOrderId: string | null
  isRead: boolean
  createdAt: string
  readAt: string | null
  link?: string | null
}

/** 到货提醒订阅状态：GET /api/books/{id}/stock-alert 与 DELETE 同路径响应（匿名 subscribed=false）。 */
export interface StockAlertStatus {
  bookId: string
  subscribed: boolean
  notified: boolean
  notifiedAt: string | null
  createdAt: string | null
}

/** 到货提醒订阅项（POST 响应与 GET /api/profile/stock-alerts 分页 items 行）：不含 userId，库存/书名实时查库。 */
export interface StockAlertSubscription {
  id: string
  bookId: string
  bookName: string
  image: string | null
  stock: number | null
  subscribed: boolean
  createdAt: string
  notifiedAt: string | null
  notified: boolean
}

/** 后台操作审计日志（只读）：targetId 可空，如封面上传无对象 id。 */
export interface AdminAuditLog {
  id: string
  adminUsername: string
  action: string
  targetType: string
  targetId: string | null
  summary: string
  createdAt: string
}

/** 后台低库存预警分页：仅 stock 非 null 且 <= threshold 计入；stock=null 只统计 unknownCount，不编造。
 * total/outOfStockCount/lowStockCount/unknownCount 为全量统计（不受 q/分页影响），
 * filteredTotal 为 q 命中总数（分页条用），items 只含当前页。 */
export interface StockAlert {
  threshold: number
  total: number
  outOfStockCount: number
  lowStockCount: number
  unknownCount: number
  filteredTotal: number
  page: number
  size: number
  totalPages: number
  /** 当前页明细按 stock 升序、同库存按书名/id 升序；每项为完整 Book（含真实 stock 与评分汇总） */
  items: Book[]
}

/** 封面检查问题类型：未设置封面 / 文件名或扩展名不合法 / 封面文件不存在。 */
export type CoverIssueType = 'MISSING_IMAGE' | 'INVALID_FILENAME' | 'FILE_NOT_FOUND'

/** GET /api/admin/books/cover-check 的 issues 单项：image 为数据库原值（可能为 null）。 */
export interface CoverIssue {
  bookId: string
  bookName: string
  image: string | null
  issue: CoverIssueType
  message: string
}

/** 后台图书封面健康检查报告（只读，不自动补图或修改数据）。 */
export interface CoverCheckResult {
  totalBooks: number
  okCount: number
  missingCount: number
  fileMissingCount: number
  invalidCount: number
  issues: CoverIssue[]
}

/** GET /api/admin/overview：近 7 日单日汇总（订单数含已取消，营收只算未取消）。 */
export interface AdminOverviewDaily {
  date: string
  orderCount: number
  revenue: number
}

/** 热销 Top5 项：只统计未取消订单的 quantity 与明细小计。 */
export interface AdminOverviewTopBook {
  bookId: string
  bookName: string
  quantitySold: number
  revenue: number
}

/**
 * 后台数据概览（真实聚合，无订单时全为 0 / 空数组）。
 * 口径：订单数含全部状态（含 CANCELLED）；营收与热销只统计未取消订单；今天按 Asia/Shanghai。
 */
export interface AdminOverview {
  todayOrderCount: number
  todayRevenue: number
  totalOrderCount: number
  totalRevenue: number
  totalBookCount: number
  totalUserCount: number
  statusCounts: Record<OrderStatus, number>
  last7Days: AdminOverviewDaily[]
  topBooks: AdminOverviewTopBook[]
  stock: {
    outOfStockCount: number
    lowStockCount: number
    unknownStockCount: number
  }
}

/**
 * GET /api/admin/search-zero-results 单项：只聚合 search_log 中 result_count=0 的行。
 * count 为窗口内零结果次数（同词混合 >0 结果时只数 0 的那几次），lastSearchedAt 为上海墙钟裸 LocalDateTime 字符串。
 */
export interface ZeroResultKeyword {
  keyword: string
  count: number
  lastSearchedAt: string
}

/** 秒杀活动列表项：stockLeft/status 为服务端实时叠加后的结果。 */
export interface SeckillActivityView {
  id: string
  title: string
  description: string | null
  bookId: string
  bookName: string
  author: string
  image: string | null
  originalPrice: number
  seckillPrice: number
  totalStock: number
  stockLeft: number
  soldCount: number
  perUserLimit: number
  startsAt: string
  endsAt: string
  status: 'UPCOMING' | 'ONGOING' | 'SOLD_OUT' | 'ENDED' | 'INACTIVE' | string
  statusLabel: string
  createdAt: string
}

export interface SeckillList {
  items: SeckillActivityView[]
  serverTime: string
  /** 实际承接通道：redis/db + rabbitmq/local（运营排障用） */
  channel: string
  cacheBackend: string
}

export interface SeckillPurchaseView {
  requestId: string
  activityId: string
  status: 'QUEUED' | 'SUCCESS' | 'FAILED' | string
  statusLabel: string
  orderId: string | null
  message: string | null
  channel: string
}

export interface SeckillCreatePayload {
  bookId: string
  title: string
  description?: string
  seckillPrice: number
  totalStock: number
  perUserLimit: number
  startsAt: string
  endsAt: string
}

export interface CouponView {
  id: string
  name: string
  description: string | null
  type: 'FIXED' | 'PERCENT' | string
  thresholdAmount: number
  value: number
  totalCount: number
  issuedCount: number
  remainingCount: number
  perUserLimit: number
  validFrom: string
  validUntil: string
  status: string
  phase: 'CLAIMABLE' | 'UPCOMING' | 'SOLD_OUT' | 'ENDED' | 'INACTIVE' | string
  phaseLabel: string
  createdAt: string
}

export interface UserCouponView {
  id: string
  couponId: string
  name: string
  description: string | null
  type: 'FIXED' | 'PERCENT' | string
  thresholdAmount: number
  value: number
  status: 'UNUSED' | 'USED' | 'EXPIRED' | string
  statusLabel: string
  receivedAt: string
  usedAt: string | null
  orderId: string | null
  expiresAt: string
  usable: boolean
}

export interface CouponCreatePayload {
  name: string
  description?: string
  type: 'FIXED' | 'PERCENT'
  thresholdAmount: number
  value: number
  totalCount: number
  perUserLimit: number
  validFrom: string
  validUntil: string
}

/** AI 助手消息来源元数据（与后端 AiConversationDtos.MessageMeta 对应）。 */
export interface AiMessageMeta {
  query?: string | null
  books?: KbBookHit[]
  faqs?: KbFaqHit[]
  recommendations?: KbBookHit[]
  previews?: KbPreviewHit[]
}

export interface AiConversationSummary {
  id: string
  title: string
  createdAt: string
  updatedAt: string
}

export interface AiMessageView {
  id: string
  role: 'user' | 'assistant'
  content: string
  mode: 'rag' | 'retrieval-fallback' | string | null
  createdAt: string
  meta: AiMessageMeta | null
}

export interface AiConversationDetail {
  conversation: AiConversationSummary
  messages: AiMessageView[]
}

export interface AiStreamRequestPayload {
  message: string
  conversationId?: string | null
  guestId?: string | null
}

/** SSE done 事件载荷。 */
export interface AiStreamDone {
  conversationId: string
  messageId: string
  answer: string
  mode: 'rag' | 'retrieval-fallback' | string
  query: string
  books: KbBookHit[]
  faqs: KbFaqHit[]
  recommendations?: KbBookHit[]
  previews?: KbPreviewHit[]
  createdAt?: string
}

export interface AiStreamMeta {
  conversationId: string
  title: string
  createdAt?: string
}

export interface AiStreamHandlers {
  onMeta?: (meta: AiStreamMeta) => void
  onDelta?: (text: string) => void
  onDone?: (done: AiStreamDone) => void
}
