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
  document.getElementById('catalog')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}
</script>

<template>
  <div v-if="items.length" class="mt-3 flex flex-wrap items-center gap-2">
    <span class="text-xs font-medium text-muted shrink-0">热门搜索</span>
    <button
      v-for="item in items"
      :key="item.keyword"
      type="button"
      class="inline-flex max-w-full items-center gap-1.5 rounded-full border border-line bg-surface px-3 py-1 text-xs text-secondary transition-colors hover:border-accent-muted/50 hover:bg-mist hover:text-primary"
      :title="`搜索「${item.keyword}」`"
      @click="searchKeyword(item.keyword)"
    >
      <span class="truncate">{{ item.keyword }}</span>
      <span class="text-[11px] text-muted tabular-nums shrink-0">{{ item.count }}</span>
    </button>
  </div>
</template>
