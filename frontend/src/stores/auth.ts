import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api, AUTH_TOKEN_KEY } from '@/api/client'
import type { RegisterPayload, User } from '@/api/types'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(localStorage.getItem(AUTH_TOKEN_KEY))
  const user = ref<User | null>(null)
  const loading = ref(false)

  const isAuthenticated = computed(() => !!token.value)
  const isAdmin = computed(() => !!user.value?.admin)

  function setSession(newToken: string, newUser: User) {
    token.value = newToken
    user.value = newUser
    localStorage.setItem(AUTH_TOKEN_KEY, newToken)
  }

  function setUser(newUser: User) {
    user.value = newUser
  }

  function clearSession() {
    token.value = null
    user.value = null
    localStorage.removeItem(AUTH_TOKEN_KEY)
  }

  async function login(username: string, password: string) {
    loading.value = true
    try {
      const result = await api.login(username, password)
      setSession(result.token, result.user)
      return result.user
    } finally {
      loading.value = false
    }
  }

  async function register(payload: RegisterPayload) {
    loading.value = true
    try {
      const result = await api.register(payload)
      setSession(result.token, result.user)
      return result.user
    } finally {
      loading.value = false
    }
  }

  async function fetchMe() {
    if (!token.value) return
    try {
      user.value = await api.me()
    } catch {
      clearSession()
    }
  }

  async function logout() {
    try {
      await api.logout()
    } catch {
      // Ignore network errors on logout: always clear local state.
    } finally {
      clearSession()
    }
  }

  window.addEventListener('bookstore:unauthorized', () => clearSession())

  return { token, user, loading, isAuthenticated, isAdmin, login, register, fetchMe, logout, setUser, clearSession }
})
