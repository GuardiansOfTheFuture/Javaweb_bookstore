<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, ApiError, streamAiChat } from '@/api/client'
import type { AiConversationSummary, AiMessageMeta, AiMessageView } from '@/api/types'
import AiRichText from '@/components/AiRichText.vue'
import AiSourceList from '@/components/AiSourceList.vue'
import BrandLogo from '@/components/BrandLogo.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'
import { conversationTimeLabel, getAiGuestId } from '@/utils/ai'

interface ChatItem {
  id: string
  role: 'user' | 'assistant'
  content: string
  mode?: string | null
  meta?: AiMessageMeta | null
  pending?: boolean
  stopped?: boolean
}

const auth = useAuthStore()
const toast = useToastStore()
const route = useRoute()
const router = useRouter()
const guestId = getAiGuestId()

const conversations = ref<AiConversationSummary[]>([])
const conversationsLoading = ref(false)
const conversationError = ref('')
const currentId = ref<string | null>(null)
const currentTitle = ref('新的对话')
const messages = ref<ChatItem[]>([])
const loadingConversation = ref(false)
const sending = ref(false)
const input = ref('')
const bodyRef = ref<HTMLElement | null>(null)
const textareaRef = ref<HTMLTextAreaElement | null>(null)
const sidebarOpen = ref(false)
let controller: AbortController | null = null
let msgSeq = 0

const quickPrompts = [
  { title: '计算机与 AI', question: '人工智能 推荐' },
  { title: '习惯养成', question: '原子习惯 习惯养成' },
  { title: '运费与发货', question: '运费怎么算？' },
  { title: '免费试读', question: '试读怎么读？' },
]

const currentMode = computed(() => {
  for (let i = messages.value.length - 1; i >= 0; i--) {
    const m = messages.value[i]
    if (m.role === 'assistant' && m.mode) return m.mode
  }
  return ''
})
const modeText = computed(() => currentMode.value === 'rag' ? 'AI 检索增强' : currentMode.value ? '本店知识库模式' : '')
const canSend = computed(() => input.value.trim().length > 0 && !sending.value)
const ownerHint = computed(() => auth.isAuthenticated
  ? '已登录，对话会保存到你的账号'
  : '未登录也可提问，登录后可按账号保存')

function modeLabel(mode?: string | null): string {
  return mode === 'rag' ? 'AI 检索增强 · 答案来自本店知识库' : '知识库模式 · 只查本店书目、FAQ 与试读'
}

function toChatItem(m: AiMessageView): ChatItem {
  const meta: AiMessageMeta | null = m.meta ? {
    query: m.meta.query,
    books: m.meta.books || [],
    faqs: m.meta.faqs || [],
    recommendations: m.meta.recommendations || [],
    previews: m.meta.previews || [],
  } : null
  return { id: m.id, role: m.role, content: m.content, mode: m.mode, meta }
}

async function scrollToBottom(force = false) {
  await nextTick()
  const el = bodyRef.value
  if (!el) return
  const nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 180
  if (force || nearBottom) el.scrollTop = el.scrollHeight
}

async function loadConversations() {
  conversationsLoading.value = true
  conversationError.value = ''
  try {
    conversations.value = await api.aiConversations(guestId)
  } catch (e) {
    conversations.value = []
    conversationError.value = e instanceof Error ? e.message : '对话记录加载失败'
  } finally {
    conversationsLoading.value = false
  }
}

function resetToNewConversation(updateRoute = true) {
  controller?.abort()
  controller = null
  sending.value = false
  currentId.value = null
  currentTitle.value = '新的对话'
  messages.value = []
  sidebarOpen.value = false
  if (updateRoute && route.query.c) router.replace({ path: '/ai' }).catch(() => {})
  nextTick(() => textareaRef.value?.focus())
}

async function newConversation() {
  resetToNewConversation()
}

async function openConversation(id: string) {
  if (sending.value) stop()
  sidebarOpen.value = false
  loadingConversation.value = true
  try {
    const detail = await api.aiConversation(id, guestId)
    currentId.value = detail.conversation.id
    currentTitle.value = detail.conversation.title
    messages.value = detail.messages.map(toChatItem)
    if (route.query.c !== id) router.replace({ path: '/ai', query: { c: id } }).catch(() => {})
    await scrollToBottom(true)
  } catch (e) {
    if (e instanceof ApiError && e.status === 404) {
      toast.show('这段对话已不存在')
      resetToNewConversation()
      void loadConversations()
    } else {
      toast.show(e instanceof Error ? e.message : '对话加载失败', 'error')
    }
  } finally {
    loadingConversation.value = false
  }
}

async function deleteConversation(item: AiConversationSummary) {
  if (!window.confirm(`删除对话「${item.title}」？删除后无法恢复。`)) return
  try {
    await api.deleteAiConversation(item.id, guestId)
    if (currentId.value === item.id) resetToNewConversation()
    await loadConversations()
    toast.show('对话已删除')
  } catch (e) {
    toast.show(e instanceof Error ? e.message : '删除失败，请稍后重试', 'error')
  }
}

function autoGrow() {
  const el = textareaRef.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = `${Math.min(el.scrollHeight, 160)}px`
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    void send()
  }
}

async function send(question?: string) {
  const q = (question ?? input.value).trim()
  if (!q || sending.value) return
  if (q.length > 500) {
    toast.show('问题太长了，请控制在 500 字以内', 'error')
    return
  }
  input.value = ''
  await nextTick()
  autoGrow()
  const userItem: ChatItem = { id: `local-user-${++msgSeq}`, role: 'user', content: q }
  // 必须是响应式对象：后续 onDelta/onDone 直接改它才能触发流式逐字渲染与自动滚动。
  const pending = reactive<ChatItem>({
    id: `local-assistant-${++msgSeq}`,
    role: 'assistant',
    content: '',
    pending: true,
  })
  messages.value.push(userItem, pending)
  sending.value = true
  sidebarOpen.value = false
  await scrollToBottom(true)
  controller = new AbortController()
  let streamed = ''
  try {
    const done = await streamAiChat({
      message: q,
      conversationId: currentId.value,
      guestId,
    }, {
      onMeta(meta) {
        if (!currentId.value) {
          currentId.value = meta.conversationId
          currentTitle.value = meta.title
          router.replace({ path: '/ai', query: { c: meta.conversationId } }).catch(() => {})
        }
      },
      onDelta(text) {
        streamed += text
        pending.content = streamed
        void scrollToBottom()
      },
      onDone(result) {
        pending.id = result.messageId
        pending.content = result.answer || pending.content
        pending.mode = result.mode
        pending.meta = {
          query: result.query,
          books: result.books || [],
          faqs: result.faqs || [],
          recommendations: result.recommendations || [],
          previews: result.previews || [],
        }
      },
    }, controller.signal)
    if (!done && !pending.content) {
      pending.content = '助手暂时没返回内容，请稍后再试一次。'
    }
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') {
      pending.stopped = true
      pending.content = streamed ? `${streamed}\n\n（已停止生成）` : '已停止本次回答。'
    } else {
      const message = e instanceof Error && e.message ? e.message : '助手暂时没能回复，请稍后再试一次。'
      pending.content = streamed ? `${streamed}\n\n回答中断：${message}` : message
    }
  } finally {
    pending.pending = false
    sending.value = false
    controller = null
    // 回答完成后来源卡片会在同一帧撑高消息区：强制滚到底部，避免答案最后一段与出处被留在视口外。
    await scrollToBottom(true)
    if (currentId.value) void loadConversations()
  }
}

function stop() {
  controller?.abort()
}

onMounted(async () => {
  await loadConversations()
  const fromQuery = typeof route.query.c === 'string' ? route.query.c : ''
  if (fromQuery && conversations.value.some(c => c.id === fromQuery)) {
    await openConversation(fromQuery)
  } else if (!fromQuery && conversations.value.length) {
    await openConversation(conversations.value[0].id)
  } else {
    nextTick(() => textareaRef.value?.focus())
  }
})

onBeforeUnmount(() => {
  controller?.abort()
})

// 登录/退出后会话归属改变：不沿用旧归属的 conversationId，重新拉取当前账号的对话列表。
watch(() => auth.user?.id ?? null, async () => {
  if (sending.value) stop()
  resetToNewConversation(false)
  await loadConversations()
})
</script>

<template>
  <div class="pb-2">
    <div class="flex flex-wrap items-end justify-between gap-3 mt-1">
      <div>
        <h1 class="text-2xl font-semibold tracking-tight">AI 问书</h1>
        <p class="text-sm text-muted mt-1">不只给答案，也给出店里的出处。</p>
      </div>
      <p class="text-xs text-muted">{{ ownerHint }}</p>
    </div>

    <section class="ai-workspace relative mt-5 flex overflow-hidden rounded-[28px] border border-line bg-surface">
      <div
        v-if="sidebarOpen"
        class="absolute inset-0 z-20 bg-black/20 lg:hidden"
        @click="sidebarOpen = false"
      ></div>

      <!-- 对话侧栏：移动端抽屉、桌面常驻 -->
      <aside
        class="absolute inset-y-0 left-0 z-30 flex w-[282px] shrink-0 flex-col border-r border-line bg-canvas/70 transition-transform duration-200 lg:static lg:translate-x-0"
        :class="sidebarOpen ? 'translate-x-0' : '-translate-x-full'"
      >
        <div class="px-4 pt-4 pb-3">
          <button
            type="button"
            class="btn-primary w-full !justify-start !rounded-xl !px-4 !py-2.5"
            @click="newConversation"
          >
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M12 5v14M5 12h14"/></svg>
            新建对话
          </button>
        </div>
        <div class="flex items-center justify-between px-5 pb-2">
          <p class="text-xs font-medium text-muted">对话记录</p>
          <span v-if="conversations.length" class="text-[11px] text-muted tabular-nums">{{ conversations.length }}</span>
        </div>
        <div class="chat-scroll flex-1 overflow-y-auto px-2.5 pb-4">
          <div v-if="conversationsLoading" class="space-y-2 px-2 pt-1">
            <div v-for="n in 4" :key="n" class="skeleton h-10 rounded-lg"></div>
          </div>
          <p v-else-if="conversationError" class="px-2.5 py-3 text-xs text-muted leading-relaxed">{{ conversationError }}</p>
          <p v-else-if="!conversations.length" class="px-2.5 py-5 text-xs text-muted leading-relaxed">
            还没有对话记录。问一个关于书的问题，对话就会出现在这里。
          </p>
          <div v-else class="space-y-1">
            <div
              v-for="item in conversations"
              :key="item.id"
              class="group flex items-center gap-1 rounded-lg transition"
              :class="currentId === item.id ? 'bg-brand-soft text-ink' : 'text-muted hover:bg-surface hover:text-ink'"
            >
              <button
                type="button"
                class="min-w-0 flex-1 px-3 py-2.5 text-left"
                @click="openConversation(item.id)"
              >
                <span class="block truncate text-[13px] font-medium" :class="currentId === item.id ? 'text-ink' : 'text-inherit'">{{ item.title }}</span>
                <span class="block text-[11px] text-muted mt-1">{{ conversationTimeLabel(item.updatedAt) }}</span>
              </button>
              <button
                type="button"
                class="mr-1.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-md text-muted opacity-0 transition hover:bg-surface hover:text-ink focus:opacity-100 group-hover:opacity-100"
                :aria-label="`删除对话 ${item.title}`"
                title="删除对话"
                @click="deleteConversation(item)"
              >
                <svg class="w-3.5 h-3.5" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><path d="M4 7h16M9 7V4h6v3m-9 0 1 13h10l1-13M10 11v6m4-6v6"/></svg>
              </button>
            </div>
          </div>
        </div>
        <div class="border-t border-line px-4 py-3.5">
          <div class="flex items-start gap-2.5">
            <BrandLogo variant="plain" :size="24" class="shrink-0 mt-0.5" />
            <p class="text-[11px] leading-relaxed text-muted">
              回答只依据本店真实书目、常见问题与公开试读内容；价格和库存以图书页面为准。
            </p>
          </div>
        </div>
      </aside>

      <!-- 主对话区 -->
      <div class="flex min-w-0 flex-1 flex-col">
        <header class="flex h-16 shrink-0 items-center justify-between gap-3 border-b border-line px-4 sm:px-6">
          <div class="flex min-w-0 items-center gap-2.5">
            <button
              type="button"
              class="liquid-circle flex h-9 w-9 shrink-0 items-center justify-center text-muted lg:hidden"
              aria-label="打开对话记录"
              @click="sidebarOpen = true"
            >
              <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M4 6h16M4 12h16M4 18h16"/></svg>
            </button>
            <div class="min-w-0">
              <p class="truncate text-sm font-medium text-ink">{{ currentTitle }}</p>
              <p class="text-[11px] text-muted mt-0.5">{{ modeText || '基于本店知识库' }}</p>
            </div>
          </div>
          <button
            v-if="currentId"
            type="button"
            class="shrink-0 text-xs text-muted underline decoration-line underline-offset-4 hover:text-ink transition"
            @click="newConversation"
          >新对话</button>
        </header>

        <div ref="bodyRef" class="chat-scroll flex-1 overflow-y-auto px-4 py-5 sm:px-7 sm:py-7">
          <div v-if="loadingConversation" class="flex items-center justify-center h-full text-sm text-muted">正在加载对话…</div>

          <div v-else-if="!messages.length" class="flex h-full flex-col justify-center max-w-3xl mx-auto py-3">
            <div class="flex items-center gap-3">
              <BrandLogo variant="plain" :size="44" />
              <div>
                <h2 class="font-display text-[26px] sm:text-[30px] font-semibold leading-tight">今天想找一本什么书？</h2>
                <p class="text-sm text-muted mt-1.5">可以问书名、作者、库存、试读与下单问题。</p>
              </div>
            </div>
            <div class="mt-7 grid grid-cols-1 gap-2.5 sm:grid-cols-2">
              <button
                v-for="p in quickPrompts"
                :key="p.title"
                type="button"
                class="group rounded-xl border border-line bg-canvas/60 px-4 py-3.5 text-left transition hover:border-accent-muted/50 hover:bg-canvas"
                @click="send(p.question)"
              >
                <span class="flex items-center justify-between gap-2 text-[13px] font-medium text-ink">
                  {{ p.title }}
                  <svg class="w-3.5 h-3.5 text-muted transition group-hover:translate-x-0.5 group-hover:text-ink" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M5 12h14m-6-6 6 6-6 6"/></svg>
                </span>
                <span class="mt-1.5 block text-xs leading-relaxed text-muted">{{ p.question }}</span>
              </button>
            </div>
          </div>

          <div v-else class="mx-auto max-w-3xl space-y-7">
            <div v-for="m in messages" :key="m.id" class="flex gap-3 sm:gap-4" :class="m.role === 'user' ? 'justify-end' : 'justify-start'">
              <template v-if="m.role === 'user'">
                <div class="max-w-[86%] rounded-2xl rounded-tr-md bg-primary px-4 py-2.5 text-sm leading-relaxed text-on-primary whitespace-pre-wrap">{{ m.content }}</div>
                <span class="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-brand-soft text-xs font-semibold text-ink">{{ (auth.user?.username || '我').slice(0, 1).toUpperCase() }}</span>
              </template>
              <template v-else>
                <span class="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-full border border-line bg-surface">
                  <BrandLogo variant="plain" :size="22" />
                </span>
                <div class="min-w-0 flex-1">
                  <div v-if="m.pending && !m.content" class="flex items-center gap-2 text-sm text-muted py-1">
                    <span class="flex gap-1">
                      <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-accent-muted"></span>
                      <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-accent-muted [animation-delay:120ms]"></span>
                      <span class="h-1.5 w-1.5 animate-bounce rounded-full bg-accent-muted [animation-delay:240ms]"></span>
                    </span>
                    正在检索本店书目、FAQ 与试读章节…
                  </div>
                  <template v-else>
                    <AiRichText :text="m.content" />
                    <span v-if="m.pending" class="ml-0.5 inline-block h-4 w-[2px] animate-pulse bg-accent-muted align-middle"></span>
                  </template>
                  <AiSourceList
                    v-if="!m.pending && m.meta"
                    :books="m.meta.books"
                    :recommendations="m.meta.recommendations"
                    :faqs="m.meta.faqs"
                    :previews="m.meta.previews"
                    variant="page"
                  />
                  <p v-if="m.mode && !m.pending" class="mt-3 text-[11px] text-muted">{{ modeLabel(m.mode) }}</p>
                </div>
              </template>
            </div>
          </div>
        </div>

        <div class="shrink-0 border-t border-line bg-surface px-3 pb-3 pt-3 sm:px-7 sm:pb-4">
          <div class="mx-auto max-w-3xl">
            <form
              class="rounded-2xl border border-line bg-canvas/60 px-4 pb-3 pt-3 transition focus-within:border-accent-muted/60 focus-within:bg-surface"
              @submit.prevent="send()"
            >
              <textarea
                ref="textareaRef"
                v-model="input"
                maxlength="500"
                rows="1"
                placeholder="问书名、作者、库存、试读或下单问题…"
                class="block max-h-40 w-full resize-none bg-transparent text-sm leading-relaxed text-ink outline-none placeholder:text-muted/80"
                aria-label="向 AI 问书提问"
                @input="autoGrow"
                @keydown="onKeydown"
              ></textarea>
              <div class="mt-2 flex items-center justify-between gap-3">
                <span class="text-[11px] text-muted tabular-nums">{{ input.length }}/500 · Enter 发送，Shift+Enter 换行</span>
                <div class="flex items-center gap-2">
                  <button
                    v-if="sending"
                    type="button"
                    class="inline-flex h-9 items-center gap-1.5 rounded-lg border border-line bg-surface px-3 text-xs font-medium text-ink hover:border-accent-muted/60"
                    @click="stop"
                  >
                    <span class="block h-2.5 w-2.5 rounded-[2px] bg-ink"></span>停止
                  </button>
                  <button
                    v-else
                    type="submit"
                    :disabled="!canSend"
                    class="flex h-9 w-9 items-center justify-center rounded-lg bg-primary text-on-primary transition hover:bg-primary-deep disabled:cursor-not-allowed disabled:opacity-35"
                    aria-label="发送问题"
                  >
                    <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="m4 12 16-8-6 16-2.5-6.5L4 12Z"/></svg>
                  </button>
                </div>
              </div>
            </form>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>
