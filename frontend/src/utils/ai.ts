import { parseBookstoreDate } from '@/api/client'

export const AI_GUEST_KEY = 'bookstore_ai_guest'

function uuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = Math.floor(Math.random() * 16)
    const v = c === 'x' ? r : (r & 0x3) | 0x8
    return v.toString(16)
  })
}

/** 匿名访客标识：仅用于归属 AI 大对话，不包含任何个人信息；登录后后端自动改以 JWT 用户为准。 */
export function getAiGuestId(): string {
  let id = localStorage.getItem(AI_GUEST_KEY)
  if (!id) {
    // 前缀 + UUID 总长 45，符合后端 [A-Za-z0-9_-]{8,64}
    id = `ai-guest-${uuid()}`
    localStorage.setItem(AI_GUEST_KEY, id)
  }
  return id
}

/** 抢购/幂等请求编号：UUID 去掉连字符也满足后端 [A-Za-z0-9_-]{8,64}。 */
export function newRequestId(): string {
  return uuid()
}

/** 会话列表时间：今天显示时间，其余显示月-日，跨年显示年-月-日。 */
export function conversationTimeLabel(value: string | null | undefined): string {
  const date = parseBookstoreDate(value)
  if (!date) return ''
  const now = new Date()
  const sameDay = date.toDateString() === now.toDateString()
  if (sameDay) {
    return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false })
  }
  if (date.getFullYear() === now.getFullYear()) {
    return `${date.getMonth() + 1}月${date.getDate()}日`
  }
  return `${date.getFullYear()}年${date.getMonth() + 1}月${date.getDate()}日`
}
