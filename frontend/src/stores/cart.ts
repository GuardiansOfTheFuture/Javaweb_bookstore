import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '@/api/client'
import type { Cart } from '@/api/types'
import { useToastStore } from './toast'

export const useCartStore = defineStore('cart', () => {
  const cart = ref<Cart | null>(null)
  const loading = ref(false)
  const totalQuantity = computed(() => cart.value?.totalQuantity ?? 0)
  const totalPrice = computed(() => cart.value?.totalPrice ?? 0)

  async function refresh() {
    loading.value = true
    try {
      cart.value = await api.getCart()
    } catch {
      // Non-blocking: display empty state rather than breaking the page.
    } finally {
      loading.value = false
    }
  }

  async function add(bookId: string, quantity = 1) {
    const toast = useToastStore()
    try {
      cart.value = await api.addToCart(bookId, quantity)
      toast.show('已加入购物车')
    } catch (e) {
      toast.show(e instanceof Error ? e.message : '加入购物车失败', 'error')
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

  return { cart, loading, totalQuantity, totalPrice, refresh, add, update, remove, clear }
})
