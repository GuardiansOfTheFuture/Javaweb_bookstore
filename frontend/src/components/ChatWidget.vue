<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { api, formatPrice } from '@/api/client'
import type { KbBookHit, KbFaqHit, KbPreviewHit } from '@/api/types'
import StockBadge from './StockBadge.vue'
import BrandLogo from './BrandLogo.vue'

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
const isBookDetailPage = computed(() => route.path.startsWith('/books/'))

const open = ref(false)
const input = ref('')
const sending = ref(false)
const body = ref<HTMLElement | null>(null)
let seq = 0

const quickQuestions = ['Java 推荐', '运费怎么算？', '人工智能', '怎么下单？']
const KB_MODE_LABEL = '知识库模式 · 只查本店书目、FAQ 与试读'
const RAG_MODE_LABEL = 'AI 助手 · 基于本店知识库'

const messages = ref<ChatMessage[]>([
  {
    id: ++seq,
    role: 'assistant',
    text: '你好，我是纸间荐书助手。你可以问我书名、作者、价格和库存，问哪些书可以免费试读，也可以问下单、运费等店内常见问题。我只按店里真实的书目、常见问题与公开试读内容回答，价格和库存以图书页面为准。',
  },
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

async function ask(question?: string) {
  const q = (question ?? input.value).trim()
  if (!q || sending.value) return
  input.value = ''
  messages.value.push({ id: ++seq, role: 'user', text: q })
  const pending: ChatMessage = { id: ++seq, role: 'assistant', text: '正在帮你查店里的书目、常见问题与试读章节…', pending: true }
  messages.value.push(pending)
  await scrollBottom()
  sending.value = true
  try {
    const result = await api.aiChat(q)
    pending.text = result.answer
    pending.books = result.books
    pending.recommendations = result.recommendations || []
    pending.faqs = result.faqs
    pending.previews = result.previews || []
    pending.zeroHit = !result.books?.length && !result.faqs?.length && !result.previews?.length
    pending.mode = result.mode
  } catch (e) {
    pending.text = e instanceof Error && e.message
      ? e.message
      : '助手暂时没能回复，请稍后再试一次，或换个问法重新发送。'
  } finally {
    pending.pending = false
    sending.value = false
    await scrollBottom()
  }
}

function onOpenAi() { if (!open.value) toggle() }
onMounted(() => window.addEventListener('open-ai-chat', onOpenAi))
onBeforeUnmount(() => window.removeEventListener('open-ai-chat', onOpenAi))

function toggle() {
  open.value = !open.value
  if (open.value) scrollBottom()
}
</script>

<template>
  <div
    class="fixed right-5 z-[60] flex flex-col items-end"
    :class="isBookDetailPage ? 'bottom-20 lg:bottom-5' : 'bottom-5'"
  >
    <Transition name="panel">
      <section
        v-if="open"
        class="liquid-glass w-[calc(100vw-2.5rem)] sm:w-[400px] h-[min(76vh,600px)] flex flex-col overflow-hidden animate-in"
      >
        <header class="flex items-center justify-between px-5 py-4 border-b border-line">
          <div class="flex items-center gap-3 min-w-0">
            <BrandLogo variant="plain" :size="32" class="shrink-0" />
            <div class="min-w-0">
              <h3 class="font-display font-semibold text-sm leading-tight">纸间荐书助手</h3>
              <p class="text-[11px] tracking-wide text-muted mt-0.5 truncate">{{ headerSubtitle }}</p>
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
              <p v-if="m.books?.length" class="text-[11px] text-muted px-0.5">来源书目（点击查看详情）</p>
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
                  <p class="text-[11px] text-muted truncate mt-0.5">{{ b.author }} · <span class="text-brand-text font-semibold">¥{{ formatPrice(b.price) }}</span></p>
                </div>
                <span class="text-[11px] text-accent-muted">查看 →</span>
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

            <!-- 试读命中卡片：来源标记 preview + 免费试读前10% 引导 -->
            <div v-if="!m.pending && m.previews?.length" class="w-full mt-2 space-y-2">
              <p class="text-[11px] text-muted px-0.5">相关试读章节（可免费试读前10%）</p>
              <RouterLink
                v-for="(p, idx) in m.previews || []"
                :key="`${p.bookId}-${p.chapterNo}-${idx}`"
                :to="`/books/${p.bookId}`"
                @click="open = false"
                class="block rounded-md border border-preview-teal/30 bg-surface/90 p-2.5 hover:border-preview-teal transition"
              >
                <div class="flex items-center justify-between gap-2">
                  <p class="text-xs font-medium text-ink truncate">《{{ p.bookName }}》</p>
                  <span class="shrink-0 rounded bg-preview-teal-soft px-1.5 py-0.5 text-[11px] font-medium text-preview-teal-text">免费试读前10%</span>
                </div>
                <p class="text-[11px] text-muted mt-1 truncate">第 {{ p.chapterNo }} 章 · {{ p.chapterTitle }}</p>
                <p v-if="p.snippet" class="text-[11px] text-muted mt-1 line-clamp-2 leading-relaxed">{{ p.snippet }}</p>
              </RouterLink>
            </div>

            <div v-if="!m.pending && m.recommendations?.length" class="w-full mt-2 space-y-2">
              <p class="text-[11px] text-muted px-0.5">店里正在卖的书</p>
              <RouterLink
                v-for="b in m.recommendations || []"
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
                  <p class="text-[11px] text-muted truncate mt-0.5">{{ b.author }} · <span class="text-brand-text font-semibold">¥{{ formatPrice(b.price) }}</span></p>
                </div>
                <span class="text-[11px] text-accent-muted">查看 →</span>
              </RouterLink>
            </div>

            <div v-if="!m.pending && m.zeroHit" class="w-full mt-2 flex flex-wrap gap-1.5">
              <button
                v-for="q in quickQuestions"
                :key="q"
                type="button"
                :disabled="sending"
                class="rounded-full border border-line bg-transparent px-3 py-1 text-[11px] text-muted hover:border-accent-muted/50 hover:text-accent-muted transition disabled:opacity-50"
                @click="ask(q)"
              >{{ q }}</button>
            </div>

            <span v-if="m.mode && !m.pending" class="text-[11px] text-muted mt-1 px-1">
              {{ modeLabel(m.mode) }}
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
              class="shrink-0 text-xs text-muted underline decoration-line underline-offset-4 hover:text-ink transition disabled:opacity-50"
            >{{ q }}</button>
          </div>
        </div>

        <form class="p-3 border-t border-line flex gap-2" @submit.prevent="ask()">
          <input v-model="input" placeholder="问书名、作者、库存或下单问题…" class="flex-1 rounded-md border border-line bg-canvas px-4 py-2 text-sm outline-none focus:border-primary" />
          <button type="submit" :disabled="sending || !input.trim()" class="w-9 h-9 rounded-md bg-primary text-on-primary flex items-center justify-center disabled:opacity-40">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="m4 12 16-8-6 16-2.5-6.5L4 12Z"/></svg>
          </button>
        </form>
      </section>
    </Transition>

    <button
      @click="toggle"
      class="mt-3 flex items-center gap-2 rounded-full bg-primary text-on-primary px-5 py-3 shadow-lg hover:bg-primary-deep active:scale-[0.99] transition"
      :aria-label="open ? '关闭 AI 助手' : '打开 AI 助手'"
    >
      <span class="font-display text-sm font-semibold tracking-wide">{{ open ? '收起' : 'AI 荐书' }}</span>
    </button>
  </div>
</template>

<style>
.panel-enter-active, .panel-leave-active { transition: opacity 0.2s ease, transform 0.2s ease; }
.panel-enter-from, .panel-leave-to { opacity: 0; transform: translateY(12px) scale(0.97); }
</style>
