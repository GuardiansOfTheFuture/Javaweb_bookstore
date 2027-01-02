import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '@/api/client'
import type { BuyAgainResult, Cart } from '@/api/types'
import { useToastStore } from './toast'

export const useCartStore = defineStore('cart', () => {
  const cart = ref<Cart | null>(null)
  const loading = ref(false)
  // 加购互斥标记（首页第八轮）：同一本书在商品流/热门书单/零结果推荐多处出现，
  // 书卡本地 pending 同步不了跨实例；且并发加购的完整购物车响应乱序到达会让徽标
  // 短暂回退。store 级单标记：处理中全部加购钮禁用，本书显示「加入中…」。
  const addingBookId = ref<string | null>(null)
  // 结算提交中标记（购物车第八轮）：下单会按服务端购物车建单并清车，
  // 提交中再加购会与清车竞态、刚加的书可能被清掉；标记下沉 store，
  // 购物车推荐卡等所有加购入口同受益。由 CartView checkout() 置位/复位。
  const checkoutInProgress = ref(false)
  const totalQuantity = computed(() => cart.value?.totalQuantity ?? 0)
  const totalPrice = computed(() => cart.value?.totalPrice ?? 0)

  // 刷新失败原因（购物车第九轮）：此前失败被吞、首次加载失败时购物车页
  // 显示「购物车还是空的」假空状态且无重试。失败保留旧数据并记原因，
  // 页面据此区分真空与加载失败；成功即清除。
  const loadError = ref('')
  let refreshSeq = 0

  async function refresh() {
    const seq = ++refreshSeq
    loading.value = true
    try {
      const fresh = await api.getCart()
      if (seq !== refreshSeq) return // 并发刷新只认最新，旧响应不覆盖
      cart.value = fresh
      loadError.value = ''
    } catch (e) {
      if (seq !== refreshSeq) return
      loadError.value = e instanceof Error ? e.message : '购物车加载失败'
    } finally {
      if (seq === refreshSeq) loading.value = false
    }
  }

  // 返回是否真的加进去了：被互斥守卫拦下或接口失败都为 false，
  // 「立即购买」据此决定要不要跳购物车（详情第八轮，此前失败也跳）。
  async function add(bookId: string, quantity = 1): Promise<boolean> {
    if (addingBookId.value !== null) return false
    const toast = useToastStore()
    if (checkoutInProgress.value) {
      toast.show('正在提交订单，稍后再加入购物车', 'error')
      return false
    }
    addingBookId.value = bookId
    try {
      cart.value = await api.addToCart(bookId, quantity)
      toast.show('已加入购物车')
      return true
    } catch (e) {
      toast.show(e instanceof Error ? e.message : '加入购物车失败', 'error')
      return false
    } finally {
      if (addingBookId.value === bookId) addingBookId.value = null
    }
  }

  async function update(bookId: string, quantity: number) {
    try {
      cart.value = await api.updateCartItem(bookId, quantity)
    } catch (e) {
      useToastStore().show(e instanceof Error ? e.message : '更新数量失败', 'error')
    }
  }

  async function remove(bookId: string) {
    try {
      cart.value = await api.removeCartItem(bookId)
      useToastStore().show('已从购物车移除')
    } catch (e) {
      useToastStore().show(e instanceof Error ? e.message : '移除失败', 'error')
    }
  }

  async function clear() {
    cart.value = await api.clearCart()
  }

  /** 订单一键复购：合并后直接用接口返回的完整购物车刷新徽标数量（cartToken 已由 api.buyAgain 保存）。 */
  async function buyAgain(orderId: string): Promise<BuyAgainResult> {
    const result = await api.buyAgain(orderId)
    cart.value = result.cart
    return result
  }

  return { cart, loading, loadError, addingBookId, checkoutInProgress, totalQuantity, totalPrice, refresh, add, update, remove, clear, buyAgain }
})
