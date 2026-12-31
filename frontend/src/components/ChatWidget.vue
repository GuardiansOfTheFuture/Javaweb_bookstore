<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { streamAiChat } from '@/api/client'
import type { KbBookHit, KbFaqHit, KbPreviewHit } from '@/api/types'
import BrandLogo from './BrandLogo.vue'
import AiRichText from './AiRichText.vue'
import AiSourceList from './AiSourceList.vue'
import { useAuthStore } from '@/stores/auth'
import { getAiGuestId } from '@/utils/ai'

interface ChatMessage {
  id: number
  role: 'user' | 'assistant'
  text: string
  books?: KbBookHit[]
  recommendations?: KbBookHit[]
  faqs?: KbFaqHit[]
  previews?: KbPreviewHit[]
  zeroHit?: boolean
  mode?: 'rag' | 'retrieval-fallback'
  pending?: boolean
}

const route = useRoute()
const auth = useAuthStore()
// 详情/购物车移动端有底部操作条，AI 浮钮上移避让
const hasMobileActionBar = computed(() => route.path.startsWith('/books/') || route.path === '/cart')

const WIDGET_CONVERSATION_KEY = 'bookstore_ai_widget_conversation'
const WIDGET_GREETING = '你好，我是纸间荐书助手。你可以问我书名、作者、价格和库存，问哪些书可以免费试读，也可以问下单、运费等店内常见问题。我只按店里真实的书目、常见问题与公开试读内容回答，价格和库存以图书页面为准。'

const open = ref(false)
const input = ref('')
const sending = ref(false)
const body = ref<HTMLElement | null>(null)
const conversationId = ref<string | null>(sessionStorage.getItem(WIDGET_CONVERSATION_KEY))
const guestId = getAiGuestId()
let seq = 0
let controller: AbortController | null = null

const quickQuestions = ['Java 推荐', '运费怎么算？', '人工智能', '怎么下单？']
const KB_MODE_LABEL = '知识库模式 · 只查本店书目、FAQ 与试读'
const RAG_MODE_LABEL = 'AI 助手 · 基于本店知识库'

const messages = ref<ChatMessage[]>([
  { id: ++seq, role: 'assistant', text: WIDGET_GREETING },
])

const headerSubtitle = computed(() => {
  for (let i = messages.value.length - 1; i >= 0; i--) {
    const m = messages.value[i]
    if (m.role === 'assistant' && !m.pending && m.mode) {
      return m.mode === 'rag' ? RAG_MODE_LABEL : KB_MODE_LABEL
    }
  }
  return KB_MODE_LABEL
})

function modeLabel(mode?: ChatMessage['mode']): string {
  return mode === 'rag' ? RAG_MODE_LABEL : KB_MODE_LABEL
}

async function scrollBottom() {
  await nextTick()
  if (body.value) body.value.scrollTop = body.value.scrollHeight
}

function resetChat() {
  controller?.abort()
  controller = null
  sending.value = false
  conversationId.value = null
  sessionStorage.removeItem(WIDGET_CONVERSATION_KEY)
  messages.value = [{ id: ++seq, role: 'assistant', text: WIDGET_GREETING }]
}

async function ask(question?: string) {
  const q = (question ?? input.value).trim()
  if (!q || sending.value) return
  if (q.length > 500) {
    input.value = q.slice(0, 500)
    return
  }
  input.value = ''
  messages.value.push({ id: ++seq, role: 'user', text: q })
  // 响应式 pending，流式增量写入 text 才会实时触发气泡与自动滚动更新。
  const pending = reactive<ChatMessage>({ id: ++seq, role: 'assistant', text: '', pending: true })
  messages.value.push(pending)
  await scrollBottom()
  sending.value = true
  controller = new AbortController()
  let streamed = ''
  try {
    const done = await streamAiChat({
      message: q,
      conversationId: conversationId.value,
      guestId,
    }, {
      onMeta(meta) {
        conversationId.value = meta.conversationId
        sessionStorage.setItem(WIDGET_CONVERSATION_KEY, meta.conversationId)
      },
      onDelta(text) {
        streamed += text
        pending.text = streamed
        void scrollBottom()
      },
      onDone(result) {
        pending.text = result.answer || pending.text
        pending.books = result.books
        pending.recommendations = result.recommendations || []
        pending.faqs = result.faqs
        pending.previews = result.previews || []
        pending.zeroHit = !result.books?.length && !result.faqs?.length && !result.previews?.length
        pending.mode = result.mode as ChatMessage['mode']
      },
    }, controller.signal)
    if (done) {
      pending.text = done.answer || pending.text
    } else if (!pending.text) {
      pending.text = '助手暂时没返回内容，请稍后再试一次。'
    }
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') {
      pending.text = streamed ? `${streamed}\n\n（已停止生成）` : '已停止本次回答。'
    } else {
      const message = e instanceof Error && e.message
        ? e.message
        : '助手暂时没能回复，请稍后再试一次，或换个问法重新发送。'
      pending.text = streamed ? `${streamed}\n\n（回答中断：${message}）` : message
    }
  } finally {
    pending.pending = false
    sending.value = false
    controller = null
    await scrollBottom()
  }
}

function stop() {
  controller?.abort()
}

function onOpenAi() { if (!open.value) toggle() }
onMounted(() => window.addEventListener('open-ai-chat', onOpenAi))
onBeforeUnmount(() => {
  window.removeEventListener('open-ai-chat', onOpenAi)
  controller?.abort()
})

function toggle() {
  open.value = !open.value
  if (open.value) scrollBottom()
}

// 登录/退出会切换会话归属（guest → user），此时开启一段新对话，避免拿旧归属的 conversationId 请求。
watch(() => auth.user?.id ?? null, () => resetChat())
</script>

<template>
  <div
    class="fixed right-5 z-[60] flex flex-col items-end"
    :class="hasMobileActionBar ? 'bottom-24 lg:bottom-5' : 'bottom-5'"
  >
    <Transition name="panel">
      <section
        v-if="open"
        class="liquid-glass w-[calc(100vw-2.5rem)] sm:w-[400px] h-[min(76vh,600px)] flex flex-col overflow-hidden animate-in"
      >
        <header class="flex items-center justify-between gap-2 px-5 py-4 border-b border-line">
          <div class="flex items-center gap-3 min-w-0">
            <BrandLogo variant="plain" :size="32" class="shrink-0" />
            <div class="min-w-0">
              <h3 class="font-display font-semibold text-sm leading-tight">纸间荐书助手</h3>
              <p class="text-[11px] tracking-wide text-muted mt-0.5 truncate">{{ headerSubtitle }}</p>
            </div>
          </div>
          <div class="flex items-center gap-2 shrink-0">
            <RouterLink
              to="/ai"
              class="inline-flex items-center gap-1 rounded-md border border-line bg-surface/70 px-2 py-1 text-[11px] text-ink hover:border-accent-muted/60 transition"
              title="在网页大屏中打开 AI 问书"
              @click="open = false"
            >
              <svg class="w-3 h-3" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M8 3H5a2 2 0 0 0-2 2v3m18 0V5a2 2 0 0 0-2-2h-3m0 18h3a2 2 0 0 0 2-2v-3M3 16v3a2 2 0 0 0 2 2h3"/></svg>
              大页面
            </RouterLink>
            <button @click="open = false" class="text-muted hover:text-accent-muted text-lg leading-none px-1" aria-label="关闭">×</button>
          </div>
        </header>

        <div ref="body" class="chat-scroll flex-1 overflow-y-auto px-4 py-4 space-y-4">
          <div
            v-for="m in messages"
            :key="m.id"
            class="flex flex-col animate-in"
            :class="m.role === 'user' ? 'items-end' : 'items-start'"
          >
            <div
              class="max-w-[90%] rounded-md px-4 py-2.5 text-sm leading-relaxed"
              :class="m.role === 'user'
                ? 'bg-primary text-on-primary rounded-br-sm whitespace-pre-wrap'
                : 'bg-surface border border-line text-ink rounded-bl-sm w-fit'"
            >
              <span v-if="m.pending && !m.text" class="inline-flex items-center gap-1.5 text-muted">
                <span class="w-1.5 h-1.5 rounded-full bg-accent-muted animate-bounce" />
                正在检索本店书目、FAQ 与试读章节…
              </span>
              <template v-else-if="m.role === 'assistant'">
                <AiRichText :text="m.text" />
                <span v-if="m.pending" class="inline-block w-[2px] h-4 bg-accent-muted align-middle ml-0.5 animate-pulse"></span>
              </template>
              <template v-else>{{ m.text }}</template>
            </div>

            <AiSourceList
              v-if="!m.pending"
              :books="m.books"
              :recommendations="m.recommendations"
              :faqs="m.faqs"
              :previews="m.previews"
              variant="widget"
              class="w-full"
              @navigate="open = false"
            />

            <div v-if="!m.pending && m.zeroHit" class="w-full mt-2 flex flex-wrap gap-x-3 gap-y-1.5">
              <button
                v-for="q in quickQuestions"
                :key="q"
                type="button"
                :disabled="sending"
                class="text-[11px] text-muted underline decoration-line underline-offset-4 hover:text-ink transition disabled:opacity-50"
                @click="ask(q)"
              >{{ q }}</button>
            </div>

            <span v-if="m.mode && !m.pending" class="text-[11px] text-muted mt-1 px-1">
              {{ modeLabel(m.mode) }}
            </span>
          </div>
        </div>

        <div class="px-4 pb-2">
          <div class="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
            <button
              v-for="q in quickQuestions"
              :key="q"
              @click="ask(q)"
              :disabled="sending"
              class="shrink-0 text-xs text-muted underline decoration-line underline-offset-4 hover:text-ink transition disabled:opacity-50"
            >{{ q }}</button>
          </div>
        </div>

        <form class="p-3 border-t border-line flex gap-2" @submit.prevent="ask()">
          <input
            v-model="input"
            maxlength="500"
            placeholder="问书名、作者、库存或下单问题…"
            class="flex-1 min-w-0 rounded-md border border-line bg-canvas px-4 py-2 text-sm outline-none focus:border-primary"
          />
          <button
            v-if="sending"
            type="button"
            @click="stop"
            class="h-9 px-3 rounded-md border border-line bg-surface text-ink text-xs flex items-center justify-center hover:border-accent-muted/60"
          >停止</button>
          <button
            v-else
            type="submit"
            :disabled="!input.trim()"
            class="w-9 h-9 rounded-md bg-primary text-on-primary flex items-center justify-center disabled:opacity-40"
            aria-label="发送"
          >
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="m4 12 16-8-6 16-2.5-6.5L4 12Z"/></svg>
          </button>
        </form>
      </section>
    </Transition>

    <button
      @click="toggle"
      class="nav-motion mt-3 flex items-center gap-2 rounded-full bg-primary text-on-primary px-5 py-3 shadow-lg hover:bg-primary-deep transition"
      :aria-label="open ? '关闭 AI 助手' : '打开 AI 助手'"
    >
      <svg class="nav-ico w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M21 11.5a8.5 8.5 0 0 1-12.4 7.5L3 21l2-5.6A8.5 8.5 0 1 1 21 11.5Z"/><circle class="nav-ai-dot" cx="8.5" cy="11.5" r="0.7" fill="currentColor"/><circle class="nav-ai-dot" cx="12" cy="11.5" r="0.7" fill="currentColor"/><circle class="nav-ai-dot" cx="15.5" cy="11.5" r="0.7" fill="currentColor"/></svg><span class="font-display text-sm font-semibold tracking-wide">{{ open ? '收起' : 'AI 荐书' }}</span>
    </button>
  </div>
</template>

<style>
.panel-enter-active, .panel-leave-active { transition: opacity 0.2s ease, transform 0.2s ease; }
.panel-enter-from, .panel-leave-to { opacity: 0; transform: translateY(12px) scale(0.97); }
</style>
