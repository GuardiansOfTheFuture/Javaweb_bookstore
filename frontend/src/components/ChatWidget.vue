<script setup lang="ts">
import { nextTick, ref } from 'vue'
import { api, formatPrice } from '@/api/client'
import type { KbBookHit, KbFaqHit } from '@/api/types'
import StockBadge from './StockBadge.vue'

interface ChatMessage {
  id: number
  role: 'user' | 'assistant'
  text: string
  books?: KbBookHit[]
  faqs?: KbFaqHit[]
  mode?: 'rag' | 'retrieval-fallback'
  pending?: boolean
}

const open = ref(false)
const input = ref('')
const sending = ref(false)
const body = ref<HTMLElement | null>(null)
let seq = 0

const quickQuestions = ['Java 推荐', '运费怎么算？', '人工智能', '怎么下单？']

const messages = ref<ChatMessage[]>([
  {
    id: ++seq,
    role: 'assistant',
    text: '你好，我是纸间 AI 荐书助手。告诉我书名、作者或主题，我先查书店知识库再回答；库存按实际数据报数，未维护时如实说未知，绝不编造。',
  },
])

async function scrollBottom() {
  await nextTick()
  if (body.value) body.value.scrollTop = body.value.scrollHeight
}

async function ask(question?: string) {
  const q = (question ?? input.value).trim()
  if (!q || sending.value) return
  input.value = ''
  messages.value.push({ id: ++seq, role: 'user', text: q })
  const pending: ChatMessage = { id: ++seq, role: 'assistant', text: '正在检索书店知识库…', pending: true }
  messages.value.push(pending)
  await scrollBottom()
  sending.value = true
  try {
    const result = await api.aiChat(q)
    pending.text = result.answer
    pending.books = result.books
    pending.faqs = result.faqs
    pending.mode = result.mode
  } catch (e) {
    pending.text = e instanceof Error ? e.message : '知识库暂时联系不上，请稍后再试。'
  } finally {
    pending.pending = false
    sending.value = false
    await scrollBottom()
  }
}

function toggle() {
  open.value = !open.value
  if (open.value) scrollBottom()
}
</script>

<template>
  <div class="fixed bottom-5 right-5 z-[60] flex flex-col items-end">
    <Transition name="panel">
      <section
        v-if="open"
        class="glass-nav rounded-lg w-[calc(100vw-2.5rem)] sm:w-[400px] h-[min(76vh,600px)] flex flex-col overflow-hidden animate-in"
      >
        <header class="flex items-center justify-between px-5 py-4 border-b border-line">
          <div class="flex items-center gap-3">
            <span class="w-9 h-9 rounded-md bg-primary text-on-primary flex items-center justify-center font-display text-base">AI</span>
            <div>
              <h3 class="font-display font-semibold text-sm leading-tight">纸间荐书助手</h3>
              <p class="text-[10px] tracking-wider text-muted mt-0.5">知识库检索 · 不编造库存与价格</p>
            </div>
          </div>
          <button @click="open = false" class="text-muted hover:text-accent-muted text-lg leading-none px-1" aria-label="关闭">×</button>
        </header>

        <div ref="body" class="chat-scroll flex-1 overflow-y-auto px-4 py-4 space-y-4">
          <div
            v-for="m in messages"
            :key="m.id"
            class="flex flex-col animate-in"
            :class="m.role === 'user' ? 'items-end' : 'items-start'"
          >
            <div
              class="max-w-[88%] rounded-md px-4 py-2.5 text-sm leading-relaxed whitespace-pre-wrap"
              :class="m.role === 'user'
                ? 'bg-primary text-on-primary rounded-br-sm'
                : 'bg-surface border border-line text-ink rounded-bl-sm'"
            >
              <span v-if="m.pending" class="inline-flex items-center gap-1.5 text-muted">
                <span class="w-1.5 h-1.5 rounded-full bg-accent-muted animate-bounce" />
                {{ m.text }}
              </span>
              <template v-else>{{ m.text }}</template>
            </div>

            <div v-if="!m.pending && (m.books?.length || m.faqs?.length)" class="w-full mt-2 space-y-2">
              <RouterLink
                v-for="b in m.books || []"
                :key="b.id"
                :to="`/books/${b.id}`"
                @click="open = false"
                class="flex items-center gap-3 rounded-md border border-line bg-surface/80 p-2.5 hover:border-accent-muted/50 transition"
              >
                <div class="w-9 h-12 rounded-sm bg-canvas text-accent-muted flex items-center justify-center font-display text-xs shrink-0">书</div>
                <div class="min-w-0 flex-1">
                  <div class="flex items-center justify-between gap-2">
                    <p class="text-xs font-medium truncate">《{{ b.name }}》</p>
                    <StockBadge :stock="b.stock" />
                  </div>
                  <p class="text-[10px] text-muted truncate mt-0.5">{{ b.author }} · ¥{{ formatPrice(b.price) }}</p>
                </div>
                <span class="text-[10px] text-accent-muted">查看 →</span>
              </RouterLink>
              <details
                v-for="(f, idx) in m.faqs || []"
                :key="idx"
                class="rounded-md border border-line bg-surface/80 px-3 py-2 text-xs"
              >
                <summary class="cursor-pointer text-ink font-medium">{{ f.question }}</summary>
                <p class="text-muted mt-1.5 leading-relaxed">{{ f.answer }}</p>
              </details>
            </div>

            <span v-if="m.mode && !m.pending" class="text-[10px] text-muted mt-1 px-1">
              {{ m.mode === 'rag' ? 'AI 生成 · 基于知识库' : '知识库检索兜底' }}
            </span>
          </div>
        </div>

        <div class="px-4 pb-2">
          <div class="flex gap-1.5 overflow-x-auto pb-2 no-scrollbar">
            <button
              v-for="q in quickQuestions"
              :key="q"
              @click="ask(q)"
              :disabled="sending"
              class="shrink-0 rounded-full border border-line bg-transparent px-3 py-1 text-[11px] text-muted hover:border-accent-muted/50 hover:text-accent-muted transition disabled:opacity-50"
            >{{ q }}</button>
          </div>
        </div>

        <form class="p-3 border-t border-line flex gap-2" @submit.prevent="ask()">
          <input v-model="input" placeholder="问点什么…" class="flex-1 rounded-md border border-line bg-canvas px-4 py-2 text-sm outline-none focus:border-primary" />
          <button type="submit" :disabled="sending || !input.trim()" class="w-9 h-9 rounded-md bg-primary text-on-primary flex items-center justify-center disabled:opacity-40">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="m4 12 16-8-6 16-2.5-6.5L4 12Z"/></svg>
          </button>
        </form>
      </section>
    </Transition>

    <button
      @click="toggle"
      class="mt-3 flex items-center gap-2.5 rounded-md bg-primary text-on-primary border border-accent/35 px-5 py-3 shadow-glass hover:bg-primary-deep active:scale-[0.99] transition"
      :aria-label="open ? '关闭 AI 助手' : '打开 AI 助手'"
    >
      <span class="font-display text-sm font-semibold tracking-wide">{{ open ? '收起' : 'AI 荐书' }}</span>
      <span class="w-1.5 h-1.5 rounded-full bg-accent"></span>
    </button>
  </div>
</template>

<style>
.panel-enter-active, .panel-leave-active { transition: opacity 0.2s ease, transform 0.2s ease; }
.panel-enter-from, .panel-leave-to { opacity: 0; transform: translateY(12px) scale(0.97); }
</style>
