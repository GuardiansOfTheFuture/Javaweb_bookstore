import { defineStore } from 'pinia'
import { ref } from 'vue'

export const useToastStore = defineStore('toast', () => {
  const message = ref('')
  const kind = ref<'success' | 'error'>('success')
  let timer: number | undefined

  function show(text: string, type: 'success' | 'error' = 'success') {
    message.value = text
    kind.value = type
    if (timer) window.clearTimeout(timer)
    timer = window.setTimeout(() => { message.value = '' }, 3200)
  }

  return { message, kind, show }
})
