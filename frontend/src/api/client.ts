import type {
  Address,
  AddressPayload,
  AiConversationDetail,
  AiConversationSummary,
  AiStreamDone,
  AiStreamHandlers,
  AiStreamMeta,
  AiStreamRequestPayload,
  AdminPreviewChapter,
  AiChatResult,
  AdminAuditLog,
  AdminOverview,
  BookPreview,
  KnowledgeOverview,
  MyOrdersParams,
  MyReview,
  AdminOrdersParams,
  PreviewChapterPayload,
  AuthResult,
  Book,
  BookImportResult,
  BookImportRow,
  BookListParams,
  BookPayload,
  BookReview,
  BookReviewSummary,
  BookSuggestion,
  BuyAgainResult,
  Cart,
  Category,
  CategoryMergeResult,
  CouponCreatePayload,
  CouponView,
  ChangePasswordPayload,
  CoverCheckResult,
  Faq,
  FaqPayload,
  Favorite,
  HotKeyword,
  KbSearchResult,
  Notification,
  Order,
  OrderConfirmBatchResult,
  OrderStatus,
  PageResponse,
  ProfilePayload,
  RelatedBook,
  RegisterPayload,
  ReviewPayload,
  ReviewsParams,
  SeckillActivityView,
  SeckillCreatePayload,
  SeckillList,
  SeckillPurchaseView,
  StockAlert,
  StockAlertStatus,
  StockAlertSubscription,
  User,
  UserCouponView,
  ZeroResultKeyword,
} from './types'

export const AUTH_TOKEN_KEY = 'bookstore_auth_token'
export const CART_TOKEN_KEY = 'bookstore_cart_token'
export const REFRESH_TOKEN_KEY = 'bookstore_refresh_token'
export const UNAUTHORIZED_EVENT = 'bookstore:unauthorized'
export const TOKEN_REFRESHED_EVENT = 'bookstore:token-refreshed'

export class ApiError extends Error {
  status: number
  constructor(message: string, status: number) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

/**
 * 401 是否允许广播全局清会话事件：
 * 1) 该请求发出时确实带了 Bearer token；2) 响应回来时 localStorage 里仍是同一个 token（未被新登录/换号替换）；
 * 3) 不是 /auth/login 或 /auth/register 自身的 401（密码错误/注册失败绝不清已有会话）。
 */
function shouldDispatchUnauthorized(path: string, sentToken: string | null): boolean {
  if (!sentToken) return false
  const cleanPath = path.split('?')[0]
  if (cleanPath === '/auth/login' || cleanPath === '/auth/register') return false
  return localStorage.getItem(AUTH_TOKEN_KEY) === sentToken
}

function isAuthEntryPath(path: string): boolean {
  const cleanPath = path.split('?')[0]
  return cleanPath === '/auth/login' || cleanPath === '/auth/register' || cleanPath === '/auth/refresh'
}

let refreshInFlight: Promise<string | null> | null = null

/**
 * JWT 静默续期（刷新令牌一次性轮换）：同一时刻多个 401 只发一次刷新请求。
 * 若等待期间其它请求已把 token 换新（current !== sentToken），直接复用新 token，避免连续轮换。
 */
export async function refreshAccessToken(sentToken?: string | null): Promise<string | null> {
  const current = localStorage.getItem(AUTH_TOKEN_KEY)
  if (sentToken && current && current !== sentToken) return current
  if (refreshInFlight) return refreshInFlight
  const refreshToken = localStorage.getItem(REFRESH_TOKEN_KEY)
  if (!refreshToken) return null
  refreshInFlight = (async () => {
    try {
      const res = await fetch('/api/auth/refresh', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refreshToken }),
      })
      let envelope: { code: number; message: string; data: AuthResult } | null = null
      try {
        envelope = await res.json()
      } catch {
        return null
      }
      if (!res.ok || !envelope || envelope.code !== 0 || !envelope.data?.token) return null
      localStorage.setItem(AUTH_TOKEN_KEY, envelope.data.token)
      if (envelope.data.refreshToken) {
        localStorage.setItem(REFRESH_TOKEN_KEY, envelope.data.refreshToken)
      }
      window.dispatchEvent(new CustomEvent(TOKEN_REFRESHED_EVENT, { detail: envelope.data }))
      return envelope.data.token
    } catch {
      return null
    } finally {
      refreshInFlight = null
    }
  })()
  return refreshInFlight
}

/** 带 Bearer/Cart token 的 fetch 封装：401 时先尝试刷新 JWT 并只重放一次请求。 */
async function fetchWithAuthRetry(path: string, init: RequestInit = {}): Promise<{ res: Response; auth: string | null }> {
  const headers = new Headers(init.headers)
  if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  let auth = localStorage.getItem(AUTH_TOKEN_KEY)
  if (auth) headers.set('Authorization', `Bearer ${auth}`)
  const cart = localStorage.getItem(CART_TOKEN_KEY)
  if (cart) headers.set('X-Cart-Token', cart)
  let res = await fetch(`/api${path}`, { ...init, headers })
  if (res.status === 401 && auth && !isAuthEntryPath(path)) {
    const refreshed = await refreshAccessToken(auth)
    if (refreshed) {
      auth = refreshed
      headers.set('Authorization', `Bearer ${auth}`)
      res = await fetch(`/api${path}`, { ...init, headers })
    }
  }
  return { res, auth }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const { res, auth } = await fetchWithAuthRetry(path, init)
  let envelope: { code: number; message: string; data: T } | null = null
  try {
    envelope = await res.json()
  } catch {
    throw new ApiError('服务暂时不可用，请稍后重试。', res.status)
  }
  if (!res.ok || !envelope || envelope.code !== 0) {
    if (res.status === 401 && shouldDispatchUnauthorized(path, auth)) {
      window.dispatchEvent(new CustomEvent(UNAUTHORIZED_EVENT))
    }
    throw new ApiError(envelope?.message || '请求失败，请稍后重试。', res.status)
  }
  const data = envelope.data
  // Persist the anonymous cart token whenever the backend issues or refreshes it.
  if (data && typeof data === 'object' && 'cartToken' in data) {
    const token = (data as unknown as { cartToken?: string }).cartToken
    if (token) localStorage.setItem(CART_TOKEN_KEY, token)
  }
  return data
}

function jsonBody(payload: unknown): RequestInit {
  return { body: JSON.stringify(payload) }
}

export interface CsvDownload {
  blob: Blob
  filename: string
  truncated: boolean
}

/** 二进制 CSV 下载：不复用只认 JSON 信封的 request()，但仍带 Bearer token；失败解析后端 JSON message 人话抛出。 */
async function downloadCsv(path: string): Promise<CsvDownload> {
  const { res, auth } = await fetchWithAuthRetry(path)
  if (!res.ok) {
    if (res.status === 401 && shouldDispatchUnauthorized(path, auth)) {
      window.dispatchEvent(new CustomEvent(UNAUTHORIZED_EVENT))
    }
    let message = '导出失败，请稍后重试。'
    try {
      const body = (await res.json()) as { message?: string } | null
      if (body && typeof body.message === 'string' && body.message) message = body.message
    } catch {
      // 非 JSON 错误体沿用默认人话提示
    }
    throw new ApiError(message, res.status)
  }
  const disposition = res.headers.get('Content-Disposition') || ''
  const match = /filename\s*=\s*"([^"]+)"/i.exec(disposition) || /filename\s*=\s*([^;]+)/i.exec(disposition)
  const filename = (match?.[1] || '').trim() || 'orders.csv'
  const truncated = (res.headers.get('X-Export-Truncated') || '').toLowerCase() === 'true'
  const blob = await res.blob()
  return { blob, filename, truncated }
}

export const api = {
  categories: () => request<Category[]>('/categories'),
  books: (params: BookListParams) => {
    const sp = new URLSearchParams()
    if (params.page) sp.set('page', String(params.page))
    if (params.size) sp.set('size', String(params.size))
    if (params.categoryId) sp.set('categoryId', params.categoryId)
    if (params.q) sp.set('q', params.q)
    if (params.sort && params.sort !== 'name') sp.set('sort', params.sort)
    if (params.inStockOnly) sp.set('inStockOnly', 'true')
    if (params.minPrice !== undefined) sp.set('minPrice', String(params.minPrice))
    if (params.maxPrice !== undefined) sp.set('maxPrice', String(params.maxPrice))
    return request<PageResponse<Book>>(`/books?${sp.toString()}`)
  },
  book: (id: string) => request<Book>(`/books/${encodeURIComponent(id)}`),
  /** 公开搜索联想：q 为 trim 后非空关键词；limit 合法 1~10（后端默认 8），固定路径不与 /books/{id} 冲突。 */
  suggestBooks: (q: string, limit = 8) =>
    request<BookSuggestion[]>(`/books/suggest?q=${encodeURIComponent(q)}&limit=${encodeURIComponent(String(limit))}`),
  /** 公开热门搜索：近 7 天真实聚合，默认 Top 8；无数据返回 []，不塞默认词。 */
  hotKeywords: (limit?: number) =>
    request<HotKeyword[]>(limit === undefined ? '/books/hot-keywords' : `/books/hot-keywords?limit=${encodeURIComponent(String(limit))}`),
  /** 公开相关推荐：limit 默认 6（后端合法 1~12）；无评价书 averageRating 仍为 null。 */
  relatedBooks: (id: string, limit = 6) =>
    request<RelatedBook[]>(`/books/${encodeURIComponent(id)}/related?limit=${encodeURIComponent(String(limit))}`),
  /** 公开试读前 10%：严格字数截断，目录全量展示但锁定章 content 为空串。 */
  bookPreview: (id: string) =>
    request<BookPreview>(`/books/${encodeURIComponent(id)}/preview`),
  /** 有可试读内容的书籍 id 列表：供书卡一次性判断「可试读」标签，无 N+1。 */
  previewableBookIds: () => request<string[]>('/books/previewable-ids'),

  login: (username: string, password: string) =>
    request<AuthResult>('/auth/login', { method: 'POST', ...jsonBody({ username, password }) }),
  register: (payload: RegisterPayload) =>
    request<AuthResult>('/auth/register', { method: 'POST', ...jsonBody(payload) }),
  me: () => request<User>('/auth/me'),
  logout: () => request<void>('/auth/logout', { method: 'POST' }),

  profile: () => request<User>('/profile'),
  updateProfile: (payload: ProfilePayload) =>
    request<User>('/profile', { method: 'PUT', ...jsonBody(payload) }),
  changePassword: (payload: ChangePasswordPayload) =>
    request<void>('/profile/password', { method: 'POST', ...jsonBody(payload) }),

  getCart: () => request<Cart>('/cart'),
  addToCart: (bookId: string, quantity = 1) =>
    request<Cart>('/cart/items', { method: 'POST', ...jsonBody({ bookId, quantity }) }),
  updateCartItem: (bookId: string, quantity: number) =>
    request<Cart>(`/cart/items/${encodeURIComponent(bookId)}`, {
      method: 'PUT',
      ...jsonBody({ quantity }),
    }),
  removeCartItem: (bookId: string) =>
    request<Cart>(`/cart/items/${encodeURIComponent(bookId)}`, { method: 'DELETE' }),
  clearCart: () => request<Cart>('/cart', { method: 'DELETE' }),

  /**
   * 收藏/心愿单（全部需登录；目标用户只从后端登录会话取，不传 userId）。
   * favoritesPage 服务端分页（每页 12）+ q 书名/作者搜索，totalElements 为筛选后条数；
   * favoriteIds 轻量全量 id 数组，供 store 判断全站收藏按钮状态。
   */
  favoritesPage: (page = 1, size = 12, q = '') => {
    const sp = new URLSearchParams()
    sp.set('page', String(page))
    sp.set('size', String(size))
    if (q.trim()) sp.set('q', q.trim())
    return request<PageResponse<Favorite>>(`/favorites?${sp.toString()}`)
  },
  favoriteIds: () => request<string[]>('/favorites/ids'),
  addFavorite: (bookId: string) =>
    request<Favorite>(`/favorites/${encodeURIComponent(bookId)}`, { method: 'POST' }),
  removeFavorite: (bookId: string) =>
    request<void>(`/favorites/${encodeURIComponent(bookId)}`, { method: 'DELETE' }),

  /**
   * 缺货到货提醒订阅：查询公开（匿名 subscribed=false），订阅/取消/我的列表需登录（userId 只由后端会话决定）。
   * stockAlertSubscriptions 服务端分页（每页 12）+ q 书名/作者搜索，totalElements 为筛选后条数。
   */
  stockAlertStatus: (bookId: string) =>
    request<StockAlertStatus>(`/books/${encodeURIComponent(bookId)}/stock-alert`),
  subscribeStockAlert: (bookId: string) =>
    request<StockAlertSubscription>(`/books/${encodeURIComponent(bookId)}/stock-alert`, { method: 'POST' }),
  unsubscribeStockAlert: (bookId: string) =>
    request<StockAlertStatus>(`/books/${encodeURIComponent(bookId)}/stock-alert`, { method: 'DELETE' }),
  stockAlertSubscriptions: (page = 1, size = 12, q = '') => {
    const sp = new URLSearchParams()
    sp.set('page', String(page))
    sp.set('size', String(size))
    if (q.trim()) sp.set('q', q.trim())
    return request<PageResponse<StockAlertSubscription>>(`/profile/stock-alerts?${sp.toString()}`)
  },

  /**
   * 读者评价：列表公开（服务端分页 + 可选星级筛选，汇总全量口径、mine 靠可选登录态），
   * 发表/修改与删除本人评价需登录（目标用户只从后端会话取）。
   */
  reviews: (bookId: string, params: ReviewsParams = {}) => {
    const sp = new URLSearchParams()
    if (params.page) sp.set('page', String(params.page))
    if (params.size) sp.set('size', String(params.size))
    if (params.rating) sp.set('rating', String(params.rating))
    const query = sp.toString()
    return request<BookReviewSummary>(
      `/books/${encodeURIComponent(bookId)}/reviews${query ? `?${query}` : ''}`,
    )
  },
  saveReview: (bookId: string, payload: ReviewPayload) =>
    request<BookReview>(`/books/${encodeURIComponent(bookId)}/reviews`, {
      method: 'POST',
      ...jsonBody(payload),
    }),
  deleteMyReview: (bookId: string) =>
    request<void>(`/books/${encodeURIComponent(bookId)}/reviews/mine`, { method: 'DELETE' }),
  /**
   * 我的评价：服务端分页（每页 12）+ q 书名/作者/评价内容搜索，totalElements 为筛选后条数；
   * 需登录，目标用户只从后端登录会话取，不传 userId。
   */
  myReviews: (page = 1, size = 12, q = '') => {
    const sp = new URLSearchParams()
    sp.set('page', String(page))
    sp.set('size', String(size))
    if (q.trim()) sp.set('q', q.trim())
    return request<PageResponse<MyReview>>(`/profile/reviews?${sp.toString()}`)
  },

  /**
   * 收货地址簿（全部需登录；目标用户只从后端登录会话取，不传 userId）。
   * 服务端分页（默认排第一、其余创建时间倒序）+ q 关键词（收货人/电话/省市区/详细地址/标签）；
   * 结算选地址需全量时传 size=100（本人上限 10 条）。
   */
  addresses: (page = 1, size = 10, q = '') => {
    const sp = new URLSearchParams()
    sp.set('page', String(page))
    sp.set('size', String(size))
    if (q.trim()) sp.set('q', q.trim())
    return request<PageResponse<Address>>(`/addresses?${sp.toString()}`)
  },
  createAddress: (payload: AddressPayload) =>
    request<Address>('/addresses', { method: 'POST', ...jsonBody(payload) }),
  updateAddress: (id: string, payload: AddressPayload) =>
    request<Address>(`/addresses/${encodeURIComponent(id)}`, { method: 'PUT', ...jsonBody(payload) }),
  deleteAddress: (id: string) =>
    request<void>(`/addresses/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  setDefaultAddress: (id: string) =>
    request<Address>(`/addresses/${encodeURIComponent(id)}/default`, { method: 'POST' }),

  /**
   * 下单可选 addressId：不传时后端用默认地址 / 回退注册地址，旧流程不断。
   * 传 idempotencyKey 时带 Idempotency-Key 请求头：同用户同键重放返回首单，失败不占键可原键重试。
   */
  createOrder: (cartToken?: string, addressId?: string | null, idempotencyKey?: string, buyerRemark?: string, couponId?: string | null) =>
    request<Order>('/orders', {
      method: 'POST',
      ...jsonBody({
        cartToken,
        addressId: addressId || undefined,
        buyerRemark: buyerRemark?.trim() || undefined,
        couponId: couponId || undefined,
      }),
      headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    }),
  /** 我的订单：服务端分页 + status 筛选 + q 关键词（订单号/书名）；空参数不拼，返回 PageResponse<Order>。 */
  myOrders: (params: MyOrdersParams = {}) => {
    const sp = new URLSearchParams()
    if (params.page) sp.set('page', String(params.page))
    if (params.size) sp.set('size', String(params.size))
    if (params.status) sp.set('status', params.status)
    const keyword = params.q?.trim()
    if (keyword) sp.set('q', keyword)
    const query = sp.toString()
    return request<PageResponse<Order>>(`/orders${query ? `?${query}` : ''}`)
  },
  /** 导出本人订单 CSV：筛选语义与 myOrders 一致（status/q，不分页、最多 5000 单）；带 Bearer 拉 Blob。 */
  exportMyOrders: (params: { status?: OrderStatus | ''; q?: string } = {}) => {
    const sp = new URLSearchParams()
    if (params.status) sp.set('status', params.status)
    const keyword = params.q?.trim()
    if (keyword) sp.set('q', keyword)
    const query = sp.toString()
    return downloadCsv(`/orders/export${query ? `?${query}` : ''}`)
  },
  order: (id: string) => request<Order>(`/orders/${encodeURIComponent(id)}`),
  /** 取消本人订单：PENDING 取消并回补库存；已取消幂等返回；已发货/已完成 409 由后端人话报错。 */
  cancelOrder: (id: string) =>
    request<Order>(`/orders/${encodeURIComponent(id)}/cancel`, { method: 'POST' }),
  /** 确认收货：仅本人 SHIPPED 订单转为 COMPLETED；已 COMPLETED 幂等返回。 */
  confirmReceipt: (id: string) =>
    request<Order>(`/orders/${encodeURIComponent(id)}/confirm-receipt`, { method: 'POST' }),
  /**
   * 订单一键复购（再次购买）：POST 不带请求体，request() 自动带 Bearer 与本地 X-Cart-Token。
   * 响应购物车嵌套在 cart 字段（cart.cartToken），这里同步保存服务端下发/新生成的购物车 token。
   */
  buyAgain: async (id: string): Promise<BuyAgainResult> => {
    const result = await request<BuyAgainResult>(`/orders/${encodeURIComponent(id)}/buy-again`, {
      method: 'POST',
    })
    if (result?.cart?.cartToken) {
      localStorage.setItem(CART_TOKEN_KEY, result.cart.cartToken)
    }
    return result
  },

  /** 站内通知（全部需登录；目标用户只从后端会话取，不传 userId）。 */
  notifications: (params: { page?: number; size?: number; unreadOnly?: boolean; q?: string } = {}) => {
    const sp = new URLSearchParams()
    if (params.page) sp.set('page', String(params.page))
    if (params.size) sp.set('size', String(params.size))
    if (params.unreadOnly) sp.set('unreadOnly', 'true')
    if (params.q) sp.set('q', params.q)
    const query = sp.toString()
    return request<PageResponse<Notification>>(`/notifications${query ? `?${query}` : ''}`)
  },
  notificationUnreadCount: () => request<{ count: number }>('/notifications/unread-count'),
  markNotificationRead: (id: string) =>
    request<Notification>(`/notifications/${encodeURIComponent(id)}/read`, { method: 'POST' }),
  markAllNotificationsRead: () =>
    request<{ marked: number }>('/notifications/read-all', { method: 'POST' }),

  kbSearch: (q: string, limit = 5) =>
    request<KbSearchResult>(`/kb/search?q=${encodeURIComponent(q)}&limit=${limit}`),
  aiChat: (message: string) =>
    request<AiChatResult>('/ai/chat', { method: 'POST', ...jsonBody({ message }) }),

  /** AI 大对话页：会话列表/详情/删除；登录用户自动以 JWT 归属，匿名访客传 guestId。 */
  aiConversations: (guestId?: string | null) =>
    request<AiConversationSummary[]>(`/ai/conversations${guestId ? `?guestId=${encodeURIComponent(guestId)}` : ''}`),
  aiConversation: (id: string, guestId?: string | null) =>
    request<AiConversationDetail>(`/ai/conversations/${encodeURIComponent(id)}${guestId ? `?guestId=${encodeURIComponent(guestId)}` : ''}`),
  deleteAiConversation: (id: string, guestId?: string | null) =>
    request<void>(`/ai/conversations/${encodeURIComponent(id)}${guestId ? `?guestId=${encodeURIComponent(guestId)}` : ''}`, { method: 'DELETE' }),

  /** 秒杀活动列表（实时库存）与抢购/轮询。 */
  seckillActivities: () => request<SeckillList>('/seckill/activities'),
  seckillPurchase: (activityId: string, requestId: string, quantity = 1) =>
    request<SeckillPurchaseView>(`/seckill/activities/${encodeURIComponent(activityId)}/purchase`, {
      method: 'POST',
      ...jsonBody({ requestId, quantity }),
    }),
  seckillStatus: (requestId: string) =>
    request<SeckillPurchaseView>(`/seckill/requests/${encodeURIComponent(requestId)}`),

  /** 优惠券：公共可领列表（Redis 缓存）、我的券包、下单可用券与领券。 */
  couponsAvailable: () => request<CouponView[]>('/coupons/available'),
  myCoupons: (status?: string) =>
    request<UserCouponView[]>(`/coupons/mine${status ? `?status=${encodeURIComponent(status)}` : ''}`),
  usableCoupons: () => request<UserCouponView[]>('/coupons/usable'),
  claimCoupon: (couponId: string) =>
    request<UserCouponView>(`/coupons/${encodeURIComponent(couponId)}/claim`, { method: 'POST' }),

  /** 后台数据概览：真实聚合，订单数含已取消、营收/热销只算未取消，今天按 Asia/Shanghai。 */
  getAdminOverview: () => request<AdminOverview>('/admin/overview'),
  /** 后台零结果搜索词报表：只统计 result_count=0 的行；days 默认 30（后端钳制 1~90），limit 用后端默认 20。 */
  adminSearchZeroResults: (days?: number) =>
    request<ZeroResultKeyword[]>(days === undefined
      ? '/admin/search-zero-results'
      : `/admin/search-zero-results?days=${encodeURIComponent(String(days))}`),
  /** 后台图书真分页列表：categoryId/q 空白不拼，lowStock 仅 true 时拼 lowStock=true。 */
  adminBooks: (page = 1, size = 20, categoryId?: string, q?: string, lowStock?: boolean) => {
    const sp = new URLSearchParams()
    if (page) sp.set('page', String(page))
    if (size) sp.set('size', String(size))
    const cid = categoryId?.trim()
    const keyword = q?.trim()
    if (cid) sp.set('categoryId', cid)
    if (keyword) sp.set('q', keyword)
    if (lowStock) sp.set('lowStock', 'true')
    const query = sp.toString()
    return request<PageResponse<Book>>(`/admin/books${query ? `?${query}` : ''}`)
  },
  adminCategories: () => request<Category[]>('/admin/categories'),
  createCategory: (name: string, description: string) =>
    request<Category>('/admin/categories', { method: 'POST', ...jsonBody({ name, description }) }),
  /** 编辑分类（改名 + 改描述）：重名 409 / 不存在 404 / 校验失败 400 由 request 抛后端人话 message。 */
  updateCategory: (id: string, payload: { name: string; description: string }) =>
    request<Category>(`/admin/categories/${encodeURIComponent(id)}`, {
      method: 'PUT',
      ...jsonBody(payload),
    }),
  /** 安全删除空分类：成功返回被删分类（bookCount=0）；有书分类 409 / 不存在 404 由 request 抛后端人话 message。 */
  deleteCategory: (id: string) =>
    request<Category>(`/admin/categories/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  /** 合并分类：把源分类全部图书迁到目标分类并删除源分类；合并到自身 400 / 不存在 404 由 request 抛后端人话 message。 */
  mergeCategory: (sourceId: string, targetCategoryId: string) =>
    request<CategoryMergeResult>(`/admin/categories/${encodeURIComponent(sourceId)}/merge`, {
      method: 'POST',
      ...jsonBody({ targetCategoryId }),
    }),
  /** 调整分类顺序：direction 为 up/down；返回被移动分类最新信息，失败由 request 抛后端人话 message。 */
  moveCategory: (id: string, direction: 'up' | 'down') =>
    request<Category>(`/admin/categories/${encodeURIComponent(id)}/move`, {
      method: 'POST',
      ...jsonBody({ direction }),
    }),
  createBook: (payload: BookPayload) =>
    request<Book>('/admin/books', { method: 'POST', ...jsonBody(payload) }),
  /** 后台图书批量导入：dryRun=true 只逐行校验不落库；false 好行入库坏行跳过；请求级 400 由 request 抛 ApiError(message)。 */
  importBooks: (payload: { dryRun?: boolean; books: BookImportRow[] }) =>
    request<BookImportResult>('/admin/books/import', { method: 'POST', ...jsonBody(payload) }),
  /** 下载批量导入 CSV 模板：复用 downloadCsv 带 Bearer 拉 Blob，文件名取自后端 Content-Disposition。 */
  downloadBookImportTemplate: () =>
    downloadCsv('/admin/books/import-template'),
  /** 下载批量导入 Excel 模板（.xlsx：说明 sheet/分类下拉/校验）：复用 downloadCsv 拉 Blob。 */
  downloadBookImportTemplateExcel: () =>
    downloadCsv('/admin/books/import-template-excel'),
  /** 文件一键导入入库：multipart 上传 .xlsx/.csv，dryRun 预检不落库；报告行号为文件实际行号。 */
  importBooksFile: (file: File, dryRun: boolean) => {
    const form = new FormData()
    form.append('file', file)
    form.append('dryRun', String(dryRun))
    return request<BookImportResult>('/admin/books/import-file', { method: 'POST', body: form })
  },
  /** 后台图书 CSV 导出：categoryId/q 可选，空参数不拼；复用 downloadCsv 带 Bearer 拉 Blob。 */
  exportAdminBooks: (params: { categoryId?: string; q?: string } = {}) => {
    const parts: string[] = []
    const categoryId = params.categoryId?.trim()
    const q = params.q?.trim()
    if (categoryId) parts.push(`categoryId=${encodeURIComponent(categoryId)}`)
    if (q) parts.push(`q=${encodeURIComponent(q)}`)
    const query = parts.join('&')
    return downloadCsv(`/admin/books/export${query ? `?${query}` : ''}`)
  },
  updateBook: (id: string, payload: BookPayload) =>
    request<Book>(`/admin/books/${encodeURIComponent(id)}`, {
      method: 'PUT',
      ...jsonBody(payload),
    }),
  deleteBook: (id: string) =>
    request<void>(`/admin/books/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  /** 后台低库存预警分页：page/size/q 服务端分页搜索，threshold 不传用服务端默认（默认 5）；
   * 统计字段全量口径，filteredTotal 为 q 命中数；stock=null 库存未知只计数不预警。 */
  lowStockAlerts: (params: { threshold?: number; page?: number; size?: number; q?: string } = {}) => {
    const sp = new URLSearchParams()
    if (params.threshold !== undefined) sp.set('threshold', String(params.threshold))
    sp.set('page', String(params.page ?? 1))
    sp.set('size', String(params.size ?? 10))
    if (params.q?.trim()) sp.set('q', params.q.trim())
    return request<StockAlert>(`/admin/books/low-stock?${sp.toString()}`)
  },
  /** 后台图书封面健康检查（只读）：只生成问题报告，不自动修改 book.image 或补图/下载封面。 */
  coverCheck: () => request<CoverCheckResult>('/admin/books/cover-check'),
  /** 一键补货：quantity 必须为 1~9999 整数；库存未知（null）的后端 400 拒绝，不编造库存。 */
  restockBook: (id: string, quantity: number) =>
    request<Book>(`/admin/books/${encodeURIComponent(id)}/restock`, {
      method: 'POST',
      ...jsonBody({ quantity }),
    }),
  uploadCover: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return request<{ filename: string }>('/admin/books/covers', { method: 'POST', body: form })
  },
  /**
   * 运营台订单服务端分页：page/size/status/state/q，响应 PageResponse<Order>（totalElements 为真实总数）；
   * status 优先于旧 state，q 匹配订单号/书名/用户名。概览统计不走本接口（/admin/overview 全量聚合）。
   */
  adminOrders: (params: AdminOrdersParams = {}) => {
    const sp = new URLSearchParams()
    if (params.page) sp.set('page', String(params.page))
    if (params.size) sp.set('size', String(params.size))
    if (params.status) sp.set('status', params.status)
    if (params.state !== undefined) sp.set('state', String(params.state))
    const keyword = params.q?.trim()
    if (keyword) sp.set('q', keyword)
    const query = sp.toString()
    return request<PageResponse<Order>>(`/admin/orders${query ? `?${query}` : ''}`)
  },
  /** 后台订单 CSV 导出：筛选语义与 adminOrders 一致（含 q，不分页）；带 Bearer 拉 Blob，避免裸 <a href> 丢鉴权头。 */
  exportAdminOrders: (params: { status?: OrderStatus | ''; state?: boolean; q?: string } = {}) => {
    const sp = new URLSearchParams()
    if (params.status) sp.set('status', params.status)
    if (params.state !== undefined) sp.set('state', String(params.state))
    const keyword = params.q?.trim()
    if (keyword) sp.set('q', keyword)
    const query = sp.toString()
    return downloadCsv(`/admin/orders/export${query ? `?${query}` : ''}`)
  },
  confirmOrder: (id: string) =>
    request<Order>(`/admin/orders/${encodeURIComponent(id)}/confirm`, { method: 'POST' }),
  /** 后台批量确认发货：逐单独立处理返回成功/已发货跳过/失败计数与逐单报告；仅请求级 400 抛 ApiError。 */
  confirmOrdersBatch: (orderIds: string[]) =>
    request<OrderConfirmBatchResult>('/admin/orders/confirm-batch', {
      method: 'POST',
      ...jsonBody({ orderIds }),
    }),

  /** 后台 FAQ 服务端分页：page/size/q/enabled，响应 PageResponse<Faq>（含停用行，totalElements 为筛选后条数）。 */
  adminFaqs: (params: { page?: number; size?: number; q?: string; enabled?: boolean } = {}) => {
    const sp = new URLSearchParams()
    if (params.page) sp.set('page', String(params.page))
    if (params.size) sp.set('size', String(params.size))
    const keyword = params.q?.trim()
    if (keyword) sp.set('q', keyword)
    if (params.enabled !== undefined) sp.set('enabled', String(params.enabled))
    const query = sp.toString()
    return request<PageResponse<Faq>>(`/admin/faqs${query ? `?${query}` : ''}`)
  },
  createFaq: (payload: FaqPayload) =>
    request<Faq>('/admin/faqs', { method: 'POST', ...jsonBody(payload) }),
  updateFaq: (id: string, payload: FaqPayload) =>
    request<Faq>(`/admin/faqs/${encodeURIComponent(id)}`, {
      method: 'PUT',
      ...jsonBody(payload),
    }),
  deleteFaq: (id: string) =>
    request<void>(`/admin/faqs/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  setFaqEnabled: (id: string, enabled: boolean) =>
    request<Faq>(`/admin/faqs/${encodeURIComponent(id)}/enabled`, {
      method: 'PATCH',
      ...jsonBody({ enabled }),
    }),

  /** 后台知识库概览（@RequireAdmin）：真实聚合，无 N+1。 */
  adminKnowledgeOverview: () => request<KnowledgeOverview>('/admin/knowledge/overview'),
  /** 后台试读章节 CRUD（@RequireAdmin）：完整正文仅管理端返回。 */
  adminPreviewChapters: (bookId: string) =>
    request<AdminPreviewChapter[]>(`/admin/books/${encodeURIComponent(bookId)}/preview-chapters`),
  createPreviewChapter: (bookId: string, payload: PreviewChapterPayload) =>
    request<AdminPreviewChapter>(`/admin/books/${encodeURIComponent(bookId)}/preview-chapters`, {
      method: 'POST',
      ...jsonBody(payload),
    }),
  updatePreviewChapter: (bookId: string, chapterId: string, payload: PreviewChapterPayload) =>
    request<AdminPreviewChapter>(`/admin/books/${encodeURIComponent(bookId)}/preview-chapters/${encodeURIComponent(chapterId)}`, {
      method: 'PUT',
      ...jsonBody(payload),
    }),
  deletePreviewChapter: (bookId: string, chapterId: string) =>
    request<void>(`/admin/books/${encodeURIComponent(bookId)}/preview-chapters/${encodeURIComponent(chapterId)}`, {
      method: 'DELETE',
    }),

  /** 审计只读查询：按时间倒序服务端分页，可选 action 精确过滤 + q 关键词模糊（可叠加）；后端不提供删除/修改审计的接口。 */
  adminAuditLogs: (params: { page?: number; size?: number; action?: string; q?: string } = {}) => {
    const sp = new URLSearchParams()
    if (params.page) sp.set('page', String(params.page))
    if (params.size) sp.set('size', String(params.size))
    if (params.action) sp.set('action', params.action)
    if (params.q) sp.set('q', params.q)
    const query = sp.toString()
    return request<PageResponse<AdminAuditLog>>(`/admin/audit-logs${query ? `?${query}` : ''}`)
  },
  adminSeckillActivities: () => request<SeckillActivityView[]>('/admin/seckill/activities'),
  createSeckillActivity: (payload: SeckillCreatePayload) =>
    request<SeckillActivityView>('/admin/seckill/activities', { method: 'POST', ...jsonBody(payload) }),
  closeSeckillActivity: (id: string) =>
    request<SeckillActivityView>(`/admin/seckill/activities/${encodeURIComponent(id)}/close`, { method: 'POST' }),
  adminCoupons: () => request<CouponView[]>('/admin/coupons'),
  createCoupon: (payload: CouponCreatePayload) =>
    request<CouponView>('/admin/coupons', { method: 'POST', ...jsonBody(payload) }),
}

/**
 * POST + SSE 流式问答：浏览器 EventSource 不支持 POST，因此用 fetch + ReadableStream 解析
 * `event:` / `data:` 帧；支持 AbortSignal 停止生成。HTTP 错误/SSE error 事件都会抛出 ApiError。
 */
export async function streamAiChat(
  payload: AiStreamRequestPayload,
  handlers: AiStreamHandlers,
  signal?: AbortSignal,
): Promise<AiStreamDone | null> {
  const { res, auth } = await fetchWithAuthRetry('/ai/chat/stream', {
    method: 'POST',
    headers: { Accept: 'text/event-stream' },
    body: JSON.stringify(payload),
    signal,
  })
  if (!res.ok) {
    if (res.status === 401 && shouldDispatchUnauthorized('/ai/chat/stream', auth)) {
      window.dispatchEvent(new CustomEvent(UNAUTHORIZED_EVENT))
    }
    let message = 'AI 助手暂时没能连接上，请稍后再试一次。'
    try {
      const body = (await res.json()) as { message?: string } | null
      if (body?.message) message = body.message
    } catch {
      // 非 JSON 错误体保留默认人话提示
    }
    throw new ApiError(message, res.status)
  }
  if (!res.body) throw new ApiError('浏览器不支持流式响应，请升级浏览器后重试。', 500)
  const reader = res.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let donePayload: AiStreamDone | null = null
  let finished = false

  const dispatchEvent = (block: string) => {
    let eventName = 'message'
    const dataLines: string[] = []
    for (const line of block.split(/\r?\n/)) {
      if (line.startsWith('event:')) eventName = line.slice(6).trim()
      else if (line.startsWith('data:')) dataLines.push(line.slice(5).trimStart())
    }
    if (!dataLines.length) return
    let data: unknown
    try {
      data = JSON.parse(dataLines.join('\n'))
    } catch {
      return
    }
    if (eventName === 'meta') handlers.onMeta?.(data as AiStreamMeta)
    else if (eventName === 'delta') {
      const text = (data as { text?: string })?.text
      if (text) handlers.onDelta?.(text)
    } else if (eventName === 'done') {
      donePayload = data as AiStreamDone
      handlers.onDone?.(donePayload)
      finished = true
    } else if (eventName === 'error') {
      const message = (data as { message?: string })?.message || '助手暂时没能回复，请稍后再试一次。'
      throw new ApiError(message, 502)
    }
  }

  let failed = false
  try {
    while (!finished) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      let sepIndex = buffer.search(/\r?\n\r?\n/)
      while (sepIndex >= 0) {
        const match = /\r?\n\r?\n/.exec(buffer.slice(sepIndex))
        const sepLength = match ? match[0].length : 2
        const block = buffer.slice(0, sepIndex)
        buffer = buffer.slice(sepIndex + sepLength)
        if (block.trim()) dispatchEvent(block)
        if (finished) break
        sepIndex = buffer.search(/\r?\n\r?\n/)
      }
    }
    // 某些代理在结束时不再补空行：把尾部残留帧也解析一次。
    if (!finished && buffer.trim()) dispatchEvent(buffer)
  } catch (e) {
    failed = true
    throw e
  } finally {
    if (finished || failed) await reader.cancel().catch(() => {})
    reader.releaseLock()
  }
  return donePayload
}

export function coverUrl(image: string | null | undefined): string {
  return image ? `/api/images/${encodeURIComponent(image)}` : ''
}

export function formatPrice(value: number): string {
  return Number(value).toFixed(2)
}

/** 一键复购 toast 汇总文案：具体跳过/封顶原因由页面内 BuyAgainResultCard 完整列出，toast 保持简短。 */
export function buyAgainToastText(result: BuyAgainResult): string {
  if (result.addedTotalQuantity <= 0) {
    return '没有可加入的商品：本次未加入任何商品，原因见下方明细'
  }
  if (result.skippedCount > 0) {
    return `已加入购物车 ${result.addedTotalQuantity} 件，${result.skippedCount} 项未全量加入（原因见下方明细）`
  }
  return `已加入购物车 ${result.addedTotalQuantity} 件`
}

/** 概览计数格式化：整数四舍五入取整 + 千分位分隔，非有限值兜底 0。 */
export function formatCount(value: number | null | undefined): string {
  const n = Number(value ?? 0)
  return Number.isFinite(n) ? Math.round(n).toLocaleString('zh-CN') : '0'
}

/** 概览金额格式化：集中处理 ¥ + 千分位 + 两位小数（不做四舍五入以外的精度编造）。 */
export function formatCurrency(value: number | null | undefined): string {
  const n = Number(value ?? 0)
  const safe = Number.isFinite(n) ? n : 0
  return `¥${safe.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

/** 后台审计动作 → 人话中文标签；未知动作原样显示，保证以后新增动作不会白屏。 */
export const AUDIT_ACTION_LABELS: Record<string, string> = {
  CATEGORY_CREATE: '新增分类',
  CATEGORY_UPDATE: '编辑分类',
  CATEGORY_DELETE: '删除分类',
  CATEGORY_MERGE: '合并分类',
  CATEGORY_REORDER: '调整分类顺序',
  BOOK_CREATE: '新增图书',
  BOOK_IMPORT: '批量导入图书',
  BOOK_EXPORT: '导出图书 CSV',
  BOOK_UPDATE: '修改图书',
  BOOK_DELETE: '删除图书',
  BOOK_RESTOCK: '图书补货',
  COVER_UPLOAD: '上传封面',
  ORDER_CONFIRM: '确认发货',
  ORDER_CONFIRM_BATCH: '批量确认发货',
  ORDER_EXPORT: '导出订单 CSV',
  FAQ_CREATE: '新增 FAQ',
  FAQ_UPDATE: '修改 FAQ',
  FAQ_DELETE: '删除 FAQ',
  FAQ_TOGGLE: '启用/停用 FAQ',
  PREVIEW_CREATE: '新增试读章节',
  PREVIEW_UPDATE: '修改试读章节',
  PREVIEW_DELETE: '删除试读章节',
  SECKILL_CREATE: '创建秒杀活动',
  SECKILL_CLOSE: '关停秒杀活动',
  COUPON_CREATE: '发放优惠券',
}
export const AUDIT_ACTION_OPTIONS = Object.entries(AUDIT_ACTION_LABELS).map(([value, label]) => ({ value, label }))

export function auditActionLabel(action: string): string {
  return AUDIT_ACTION_LABELS[action] ?? action ?? '未知操作'
}

const AUDIT_TARGET_LABELS: Record<string, string> = {
  CATEGORY: '分类',
  BOOK: '图书',
  COVER: '封面',
  ORDER: '订单',
  FAQ: '常见问题',
  BOOK_PREVIEW: '试读章节',
  SECKILL: '秒杀活动',
  COUPON: '优惠券',
}

/** 对象列显示「中文类型 · 截断 id」，未知类型原样显示，不白屏。 */
export function auditTargetLabel(targetType: string, targetId: string | null): string {
  const label = AUDIT_TARGET_LABELS[targetType] ?? targetType ?? '未知对象'
  if (!targetId) return label
  return `${label} · ${targetId.length > 12 ? `${targetId.slice(0, 12)}…` : targetId}`
}

/** 有货显示「库存 N」，0 显示「缺货」，null 才显示「库存未知」，绝不编造。 */
export function stockLabel(stock: number | null | undefined): string {
  if (stock === null || stock === undefined) return '库存未知'
  return stock === 0 ? '缺货' : `库存 ${stock}`
}

export function stockTone(stock: number | null | undefined): 'in' | 'out' | 'unknown' {
  if (stock === null || stock === undefined) return 'unknown'
  return stock === 0 ? 'out' : 'in'
}

export const ORDER_STATUS_LABELS: Record<OrderStatus, string> = {
  PENDING: '待发货',
  SHIPPED: '已发货',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}

/** 兼容历史数据：后端 status 缺失时按旧 state 推导（true=已发货，false=待发货）。 */
export function orderEffectiveStatus(order: { state?: boolean; status?: string | null }): OrderStatus {
  if (order.status === 'PENDING' || order.status === 'SHIPPED'
    || order.status === 'COMPLETED' || order.status === 'CANCELLED') {
    return order.status
  }
  return order.state ? 'SHIPPED' : 'PENDING'
}

export function orderStatusLabel(order: { state?: boolean; status?: string | null; statusLabel?: string }): string {
  return order.statusLabel || ORDER_STATUS_LABELS[orderEffectiveStatus(order)]
}

/** 四态徽标配色：墨石冷灰体系（雾灰底、冷银描边、墨黑实底、弱化描边），深浅色模式通用。 */
export function orderBadgeClass(status: OrderStatus): string {
  switch (status) {
      case 'PENDING': return 'bg-accent-soft text-accent-muted border border-accent-muted/30'
      case 'SHIPPED': return 'bg-surface text-ink border border-accent/50'
      case 'COMPLETED': return 'bg-primary text-on-primary border border-primary'
      case 'CANCELLED': return 'bg-transparent text-muted border border-line'
      default: return 'bg-mist text-secondary border border-mist'
  }
}

export const BOOKSTORE_TIME_ZONE = 'Asia/Shanghai'
const TIMEZONE_SUFFIX = /(?:[zZ]|[+-]\d{2}:?\d{2})$/

/** 后端 LocalDateTime 裸时间按 Asia/Shanghai 墙钟解析；已带 Z/±hh:mm 偏移的不重复补偏移。 */
export function parseBookstoreDate(value: string | null | undefined): Date | null {
  if (typeof value !== 'string' || !value.trim()) return null
  const text = value.trim()
  const iso = TIMEZONE_SUFFIX.test(text)
    ? text
    : text.includes('T')
      ? `${text}+08:00`
      : `${text}T00:00:00+08:00`
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? null : date
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) return ''
  const d = parseBookstoreDate(value)
  return d
    ? d.toLocaleString('zh-CN', { timeZone: BOOKSTORE_TIME_ZONE, hour12: false })
    : value
}

export function formatDate(value: string | null | undefined): string {
  if (!value) return ''
  const d = parseBookstoreDate(value)
  return d
    ? d.toLocaleDateString('zh-CN', {
        timeZone: BOOKSTORE_TIME_ZONE,
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
      })
    : value
}
