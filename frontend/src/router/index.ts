import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const routes = [
  { path: '/', name: 'home', component: () => import('@/views/HomeView.vue'), meta: { title: '纸间书店' } },
  { path: '/category/:id', name: 'category', component: () => import('@/views/CategoryView.vue'), meta: { title: '分类浏览 · 纸间' } },
  { path: '/books/:id', name: 'book-detail', component: () => import('@/views/BookDetailView.vue'), meta: { title: '图书详情 · 纸间' } },
  { path: '/cart', name: 'cart', component: () => import('@/views/CartView.vue'), meta: { title: '购物车 · 纸间' } },
  { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { title: '登录 · 纸间' } },
  { path: '/register', name: 'register', component: () => import('@/views/RegisterView.vue'), meta: { title: '注册 · 纸间' } },
  { path: '/account', name: 'account', component: () => import('@/views/AccountView.vue'), meta: { title: '账号设置 · 纸间', requiresAuth: true } },
  { path: '/favorites', name: 'favorites', component: () => import('@/views/FavoritesView.vue'), meta: { title: '我的收藏 · 纸间', requiresAuth: true } },
  { path: '/addresses', name: 'addresses', component: () => import('@/views/AddressesView.vue'), meta: { title: '收货地址 · 纸间', requiresAuth: true } },
  { path: '/notifications', name: 'notifications', component: () => import('@/views/NotificationsView.vue'), meta: { title: '消息通知 · 纸间', requiresAuth: true } },
  { path: '/orders', name: 'orders', component: () => import('@/views/OrdersView.vue'), meta: { title: '我的订单 · 纸间' } },
  { path: '/orders/:id', name: 'order-detail', component: () => import('@/views/OrderDetailView.vue'), meta: { title: '订单明细 · 纸间' } },
  { path: '/seckill', name: 'seckill', component: () => import('@/views/SeckillView.vue'), meta: { title: '限时秒杀 · 纸间' } },
  { path: '/coupons', name: 'coupons', component: () => import('@/views/CouponsView.vue'), meta: { title: '领券中心 · 纸间' } },
  { path: '/ai', name: 'ai-chat', component: () => import('@/views/AiChatView.vue'), meta: { title: 'AI 问书 · 纸间' } },
  { path: '/admin', name: 'admin', component: () => import('@/views/AdminView.vue'), meta: { title: '运营台 · 纸间', requiresAdmin: true } },
  { path: '/admin/marketing', name: 'admin-marketing', component: () => import('@/views/AdminMarketingView.vue'), meta: { title: '营销中心 · 纸间', requiresAdmin: true } },
  { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFoundView.vue'), meta: { title: '页面未找到 · 纸间' } },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach(async (to) => {
  // 只有声明了 requiresAdmin / requiresAuth 的路由才等待会话恢复；普通公开页与无 token 场景立即放行。
  if (to.meta.requiresAdmin !== true && to.meta.requiresAuth !== true) return
  const auth = useAuthStore()
  await auth.ensureSession()
  if (!auth.isAuthenticated) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  // requiresAdmin 的已登录非管理员不踢去登录页，放行到 AdminView 由其自身显示「需要管理员权限」提示。
})

router.afterEach((to) => {
  document.title = (to.meta.title as string) || '纸间书店'
})

export default router
