import type {
  AiChatResult,
  AuthResult,
  Book,
  BookPayload,
  Cart,
  Category,
  ChangePasswordPayload,
  Faq,
  FaqPayload,
  KbSearchResult,
  Order,
  PageResponse,
  ProfilePayload,
  RegisterPayload,
  User,
} from './types'

export const AUTH_TOKEN_KEY = 'bookstore_auth_token'
export const CART_TOKEN_KEY = 'bookstore_cart_token'

export class ApiError extends Error {
  status: number
  constructor(message: string, status: number) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers)
  if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  const auth = localStorage.getItem(AUTH_TOKEN_KEY)
  if (auth) headers.set('Authorization', `Bearer ${auth}`)
  const cart = localStorage.getItem(CART_TOKEN_KEY)
  if (cart) headers.set('X-Cart-Token', cart)

  const res = await fetch(`/api${path}`, { ...init, headers })
  let envelope: { code: number; message: string; data: T } | null = null
  try {
    envelope = await res.json()
  } catch {
    throw new ApiError('服务暂时不可用，请稍后重试。', res.status)
  }
  if (!res.ok || !envelope || envelope.code !== 0) {
    if (res.status === 401) window.dispatchEvent(new CustomEvent('bookstore:unauthorized'))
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

export const api = {
  categories: () => request<Category[]>('/categories'),
  books: (params: { page?: number; size?: number; categoryId?: string; q?: string }) => {
    const sp = new URLSearchParams()
    if (params.page) sp.set('page', String(params.page))
    if (params.size) sp.set('size', String(params.size))
    if (params.categoryId) sp.set('categoryId', params.categoryId)
    if (params.q) sp.set('q', params.q)
    return request<PageResponse<Book>>(`/books?${sp.toString()}`)
  },
  book: (id: string) => request<Book>(`/books/${encodeURIComponent(id)}`),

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

  createOrder: (cartToken?: string) =>
    request<Order>('/orders', { method: 'POST', ...jsonBody({ cartToken }) }),
  myOrders: () => request<Order[]>('/orders'),
  order: (id: string) => request<Order>(`/orders/${encodeURIComponent(id)}`),

  kbSearch: (q: string, limit = 5) =>
    request<KbSearchResult>(`/kb/search?q=${encodeURIComponent(q)}&limit=${limit}`),
  aiChat: (message: string) =>
    request<AiChatResult>('/ai/chat', { method: 'POST', ...jsonBody({ message }) }),

  adminBooks: (page = 1, size = 20) =>
    request<PageResponse<Book>>(`/admin/books?page=${page}&size=${size}`),
  adminCategories: () => request<Category[]>('/admin/categories'),
  createCategory: (name: string, description: string) =>
    request<Category>('/admin/categories', { method: 'POST', ...jsonBody({ name, description }) }),
  createBook: (payload: BookPayload) =>
    request<Book>('/admin/books', { method: 'POST', ...jsonBody(payload) }),
  updateBook: (id: string, payload: BookPayload) =>
    request<Book>(`/admin/books/${encodeURIComponent(id)}`, {
      method: 'PUT',
      ...jsonBody(payload),
    }),
  deleteBook: (id: string) =>
    request<void>(`/admin/books/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  uploadCover: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return request<{ filename: string }>('/admin/books/covers', { method: 'POST', body: form })
  },
  adminOrders: (state?: boolean) =>
    request<Order[]>(`/admin/orders${state === undefined ? '' : `?state=${state}`}`),
  confirmOrder: (id: string) =>
    request<Order>(`/admin/orders/${encodeURIComponent(id)}/confirm`, { method: 'POST' }),

  adminFaqs: () => request<Faq[]>('/admin/faqs'),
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
}

export function coverUrl(image: string | null | undefined): string {
  return image ? `/api/images/${encodeURIComponent(image)}` : ''
}

export function formatPrice(value: number): string {
  return Number(value).toFixed(2)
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
