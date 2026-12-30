import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api, ApiError, AUTH_TOKEN_KEY, REFRESH_TOKEN_KEY, TOKEN_REFRESHED_EVENT, UNAUTHORIZED_EVENT } from '@/api/client'
import type { AuthResult, RegisterPayload, User } from '@/api/types'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(localStorage.getItem(AUTH_TOKEN_KEY))
  const user = ref<User | null>(null)
  const loading = ref(false)
  // 无 token 时无需恢复会话，初始即就绪；有 token 时需等首次 ensureSession/fetchMe 完成。
  const sessionReady = ref(!token.value)
  // 非响应式的在途请求句柄：并发/重复 ensureSession 共享同一个 Promise，只发一次 /api/auth/me。
  let inFlightMe: Promise<void> | null = null

  const isAuthenticated = computed(() => !!token.value)
  const isAdmin = computed(() => !!user.value?.admin)
  const restoring = computed(() => !sessionReady.value)

  function setSession(newToken: string, newUser: User, newRefreshToken?: string | null) {
    token.value = newToken
    user.value = newUser
    localStorage.setItem(AUTH_TOKEN_KEY, newToken)
    if (newRefreshToken) localStorage.setItem(REFRESH_TOKEN_KEY, newRefreshToken)
    sessionReady.value = true
  }

  function setUser(newUser: User) {
    user.value = newUser
  }

  function clearSession() {
    token.value = null
    user.value = null
    localStorage.removeItem(AUTH_TOKEN_KEY)
    localStorage.removeItem(REFRESH_TOKEN_KEY)
    sessionReady.value = true
  }

  async function login(username: string, password: string) {
    loading.value = true
    try {
      const result = await api.login(username, password)
      setSession(result.token, result.user, result.refreshToken)
      return result.user
    } finally {
      loading.value = false
    }
  }

  async function register(payload: RegisterPayload) {
    loading.value = true
    try {
      const result = await api.register(payload)
      setSession(result.token, result.user, result.refreshToken)
      return result.user
    } finally {
      loading.value = false
    }
  }

  function ensureSession(): Promise<void> {
    if (!token.value) {
      sessionReady.value = true
      return Promise.resolve()
    }
    if (sessionReady.value && user.value) {
      return Promise.resolve()
    }
    if (inFlightMe) return inFlightMe

    const requestToken = token.value
    sessionReady.value = false
    const task: Promise<void> = (async () => {
      try {
        const me = await api.me()
        // 请求期间若发生登出/换号，丢弃过期响应，避免覆盖新会话或把已清会话重新标成就绪中的状态。
        if (token.value === requestToken) {
          user.value = me
          sessionReady.value = true
        }
      } catch (e) {
        if (token.value === requestToken) {
          if (e instanceof ApiError && e.status === 401) {
            // 只有服务端明确 401（且 token 未换）才判定会话失效并清除。
            clearSession()
          } else {
            // 网络/5xx 等暂时失败：保留 token 登录态、sessionReady 置 true 避免界面卡死；
            // user 仍为空时下次进入受保护页 ensureSession 会再次重试恢复。
            sessionReady.value = true
          }
        }
      }
    })()
    inFlightMe = task
    task.finally(() => {
      if (inFlightMe === task) inFlightMe = null
    }).catch(() => {})
    return task
  }

  // 保留原 fetchMe 导出名兼容 App.vue 等现有调用方，内部复用同一去重逻辑。
  function fetchMe(): Promise<void> {
    return ensureSession()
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

  // 客户端收到 401 后静默刷新成功：同步 Pinia 与 localStorage，页面无感续期。
  window.addEventListener(TOKEN_REFRESHED_EVENT, (event) => {
    const result = (event as CustomEvent<AuthResult>).detail
    if (!result?.token) return
    token.value = result.token
    if (result.user) user.value = result.user
    if (result.refreshToken) localStorage.setItem(REFRESH_TOKEN_KEY, result.refreshToken)
    sessionReady.value = true
  })
  window.addEventListener(UNAUTHORIZED_EVENT, () => clearSession())

  return { token, user, loading, sessionReady, restoring, isAuthenticated, isAdmin, login, register, ensureSession, fetchMe, logout, setUser, clearSession }
})
