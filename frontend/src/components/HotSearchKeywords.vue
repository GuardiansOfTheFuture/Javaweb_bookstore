<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/api/client'
import type { HotKeyword } from '@/api/types'

const router = useRouter()
const items = ref<HotKeyword[]>([])

onMounted(async () => {
  try {
    const list = await api.hotKeywords()
    items.value = Array.isArray(list) ? list.filter(item => item && typeof item.keyword === 'string' && item.keyword.trim()) : []
  } catch {
    // 加载失败静默隐藏，不弹 toast、不刷错误、不占位
    items.value = []
  }
})

/** 点击胶囊复用首页 ?q= URL query 搜索机制（HomeView watch route.query 自动回第 1 页并加载）。 */
async function searchKeyword(keyword: string) {
  await router.push({ path: '/', query: { q: keyword } }).catch(() => undefined)
  await nextTick()
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  document.getElementById('catalog')?.scrollIntoView({ behavior: reduce ? 'auto' : 'smooth', block: 'start' })
}
</script>

<template>
  <div v-if="items.length" class="mt-3 flex flex-wrap items-center gap-2" role="group" aria-label="热门搜索">
    <span class="text-xs font-medium text-muted shrink-0">热门搜索</span>
    <button
      v-for="item in items"
      :key="item.keyword"
      type="button"
      class="inline-flex max-w-full items-center gap-1 text-xs text-secondary underline decoration-line underline-offset-4 transition-colors hover:text-ink rounded-sm focus-visible:ring-2 ring-accent-muted/50 outline-none"
      :title="`搜索「${item.keyword}」`"
      :aria-label="`搜索「${item.keyword}」`"
      @click="searchKeyword(item.keyword)"
    >
      <span class="truncate">{{ item.keyword }}</span>
      <span class="text-xs text-muted tabular-nums shrink-0">{{ item.count }}</span>
    </button>
  </div>
</template>
