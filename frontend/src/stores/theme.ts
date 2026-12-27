import { defineStore } from 'pinia'
import { ref } from 'vue'

export const useThemeStore = defineStore('theme', () => {
  const isDark = ref(document.documentElement.classList.contains('dark'))

  function apply(dark: boolean) {
    isDark.value = dark
    document.documentElement.classList.toggle('dark', dark)
    localStorage.setItem('bookstore_theme', dark ? 'dark' : 'light')
  }

  function toggle() {
    apply(!isDark.value)
  }

  return { isDark, toggle }
})
