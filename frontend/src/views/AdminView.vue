<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { api, coverUrl, formatPrice } from '@/api/client'
import type { Book, Category, Order } from '@/api/types'
import StockBadge from '@/components/StockBadge.vue'
import { useAuthStore } from '@/stores/auth'
import { useToastStore } from '@/stores/toast'

type Tab = 'books' | 'categories' | 'orders'
const tabs: { key: Tab; label: string }[] = [
  { key: 'books', label: '图书管理' },
  { key: 'categories', label: '分类管理' },
  { key: 'orders', label: '订单管理' },
]
const orderTabs: { key: 'all' | 'pending' | 'shipped'; label: string }[] = [
  { key: 'all', label: '全部' },
  { key: 'pending', label: '待发货' },
  { key: 'shipped', label: '已发货' },
]
const auth = useAuthStore()
const toast = useToastStore()
const tab = ref<Tab>('books')
const books = ref<Book[]>([])
const categories = ref<Category[]>([])
const orders = ref<Order[]>([])
const orderFilter = ref<'all' | 'pending' | 'shipped'>('all')
const editingBookId = ref<string | null>(null)
const saving = ref(false)

const bookForm = reactive({
  name: '',
  author: '',
  price: 0,
  stock: '', // 留空 = 库存未知（null）；0 = 缺货；>0 = 在售库存
  categoryId: '',
  description: '',
  image: '',
})
const categoryForm = reactive({ name: '', description: '' })

function fail(e: unknown, fallback: string) {
  toast.show(e instanceof Error ? e.message : fallback, 'error')
}

async function loadAll() {
  try {
    const [b, c, o] = await Promise.all([
      api.adminBooks(1, 100),
      api.adminCategories(),
      api.adminOrders(),
    ])
    books.value = b.items
    categories.value = c
    orders.value = o
    if (!bookForm.categoryId && c.length) bookForm.categoryId = c[0].id
  } catch (e) {
    fail(e, '后台数据加载失败')
  }
}

onMounted(() => { if (auth.isAdmin) loadAll() })

function resetBookForm() {
  editingBookId.value = null
  Object.assign(bookForm, { name: '', author: '', price: 0, stock: '', categoryId: categories.value[0]?.id || '', description: '', image: '' })
}

function editBook(book: Book) {
  editingBookId.value = book.id
  Object.assign(bookForm, {
    name: book.name,
    author: book.author,
    price: book.price,
    stock: book.stock === null || book.stock === undefined ? '' : String(book.stock),
    categoryId: book.categoryId || '',
    description: book.description || '',
    image: book.image || '',
  })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function saveBook() {
  const stockRaw = String(bookForm.stock).trim()
  const stock = stockRaw === '' ? null : Number(stockRaw)
  if (stock !== null && (!Number.isInteger(stock) || stock < 0)) {
    toast.show('库存需填写非负整数，留空表示库存未知', 'error')
    return
  }
  saving.value = true
  try {
    const payload = {
      name: bookForm.name,
      author: bookForm.author,
      price: Number(bookForm.price),
      stock,
      categoryId: bookForm.categoryId,
      description: bookForm.description || null,
      image: bookForm.image || null,
    }
    if (editingBookId.value) {
      await api.updateBook(editingBookId.value, payload)
      toast.show('图书已更新')
    } else {
      await api.createBook(payload)
      toast.show('图书已添加')
    }
    resetBookForm()
    await loadAll()
  } catch (e) {
    fail(e, '保存图书失败')
  } finally {
    saving.value = false
  }
}

async function removeBook(id: string) {
  if (!window.confirm('确定删除这本图书吗？已被订单引用的图书无法删除。')) return
  try {
    await api.deleteBook(id)
    toast.show('图书已删除')
    await loadAll()
  } catch (e) {
    fail(e, '删除失败')
  }
}

async function uploadCover(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    const res = await api.uploadCover(file)
    bookForm.image = res.filename
    toast.show('封面已上传，保存图书后生效')
  } catch (e) {
    fail(e, '封面上传失败')
  }
}

async function saveCategory() {
  try {
    await api.createCategory(categoryForm.name, categoryForm.description)
    categoryForm.name = ''
    categoryForm.description = ''
    toast.show('分类已添加')
    await loadAll()
  } catch (e) {
    fail(e, '添加分类失败')
  }
}

async function confirmOrder(id: string) {
  try {
    await api.confirmOrder(id)
    toast.show('已确认发货')
    await loadAll()
  } catch (e) {
    fail(e, '确认发货失败')
  }
}

const filteredOrders = () => orders.value.filter(o =>
  orderFilter.value === 'all' ? true : orderFilter.value === 'shipped' ? o.state : !o.state)
</script>

<template>
  <div>
    <p class="text-[11px] uppercase tracking-[0.22em] text-accent font-medium">Operations</p>
    <h1 class="font-display text-3xl sm:text-4xl font-semibold mt-2">后台运营台</h1>
    <p class="text-sm text-muted mt-2">管理书目、分类与订单发货状态（仅管理员可访问）</p>

    <div v-if="!auth.isAdmin" class="mt-8">
      <div class="card-surface px-6 py-14 text-center">
        <p class="text-3xl mb-3">🔐</p>
        <h2 class="font-display text-lg font-semibold">需要管理员权限</h2>
        <p class="text-xs text-muted mt-2">请使用配置在 BOOKSTORE_ADMIN_USERS 中的管理员账号登录。</p>
        <RouterLink to="/login" class="btn-primary mt-6">去登录</RouterLink>
      </div>
    </div>

    <template v-else>
      <div class="flex gap-2 mt-8 border-b border-line pb-3">
        <button v-for="t in tabs" :key="t.key" @click="tab = t.key"
          class="rounded-full px-5 py-2 text-sm transition"
          :class="tab === t.key ? 'bg-accent text-white' : 'text-muted hover:text-accent'">
          {{ t.label }}
        </button>
      </div>

      <!-- 图书管理 -->
      <div v-if="tab === 'books'" class="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
        <form class="lg:col-span-4 card-surface p-6 space-y-4" @submit.prevent="saveBook">
          <h2 class="font-display text-lg font-semibold">{{ editingBookId ? '编辑图书' : '添加新书' }}</h2>
          <div>
            <label class="label-text">书名 *</label>
            <input v-model="bookForm.name" required class="input-field" />
          </div>
          <div>
            <label class="label-text">作者 *</label>
            <input v-model="bookForm.author" required class="input-field" />
          </div>
          <div class="grid grid-cols-2 gap-3">
            <div>
              <label class="label-text">价格 *</label>
              <input v-model.number="bookForm.price" type="number" step="0.01" min="0.01" required class="input-field" />
            </div>
            <div>
              <label class="label-text">分类 *</label>
              <select v-model="bookForm.categoryId" required class="input-field">
                <option disabled value="">选择分类</option>
                <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
              </select>
            </div>
          </div>
          <div>
            <label class="label-text">库存（留空 = 未知）</label>
            <input v-model="bookForm.stock" type="text" inputmode="numeric" placeholder="留空表示库存未知；0 表示缺货" class="input-field" />
            <p class="text-[11px] text-muted mt-1">不填为「库存未知」，0 为「缺货」，正整数为在售库存。</p>
          </div>
          <div>
            <label class="label-text">简介</label>
            <textarea v-model="bookForm.description" rows="3" maxlength="255" class="input-field resize-none"></textarea>
          </div>
          <div>
            <label class="label-text">封面文件（可选）</label>
            <input type="file" accept=".png,.jpg,.jpeg,.webp,.gif" class="text-xs text-muted file:mr-3 file:rounded-full file:border-0 file:bg-accent-soft file:px-3 file:py-1.5 file:text-accent" @change="uploadCover" />
            <p v-if="bookForm.image" class="text-[11px] text-muted mt-1">当前封面：{{ bookForm.image }}</p>
          </div>
          <div class="flex gap-2">
            <button type="submit" :disabled="saving" class="btn-primary flex-1">{{ saving ? '保存中…' : (editingBookId ? '保存修改' : '添加图书') }}</button>
            <button v-if="editingBookId" type="button" @click="resetBookForm" class="btn-ghost">取消</button>
          </div>
        </form>

        <div class="lg:col-span-8 space-y-3">
          <div v-for="book in books" :key="book.id" class="card-surface p-4 flex items-center gap-4">
            <div class="w-12 h-16 rounded-lg overflow-hidden bg-accent-soft shrink-0">
              <img v-if="coverUrl(book.image)" :src="coverUrl(book.image)" :alt="book.name" class="w-full h-full object-cover" />
              <div v-else class="w-full h-full flex items-center justify-center font-display text-accent text-sm">书</div>
            </div>
            <div class="flex-1 min-w-0">
              <p class="font-display font-semibold text-sm truncate">{{ book.name }}</p>
              <div class="flex flex-wrap items-center gap-2 mt-1">
                <p class="text-xs text-muted truncate">{{ book.author }} · {{ book.categoryName || '未分类' }}</p>
                <StockBadge :stock="book.stock" />
              </div>
            </div>
            <span class="font-display text-accent font-semibold text-sm">¥{{ formatPrice(book.price) }}</span>
            <div class="flex gap-2">
              <button @click="editBook(book)" class="text-xs text-muted hover:text-accent">编辑</button>
              <button @click="removeBook(book.id)" class="text-xs text-muted hover:text-red-500">删除</button>
            </div>
          </div>
        </div>
      </div>

      <!-- 分类管理 -->
      <div v-if="tab === 'categories'" class="mt-8 grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
        <form class="lg:col-span-4 card-surface p-6 space-y-4" @submit.prevent="saveCategory">
          <h2 class="font-display text-lg font-semibold">新增分类</h2>
          <div>
            <label class="label-text">分类名称 *</label>
            <input v-model="categoryForm.name" required class="input-field" />
          </div>
          <div>
            <label class="label-text">描述</label>
            <input v-model="categoryForm.description" class="input-field" />
          </div>
          <button type="submit" class="btn-primary w-full">添加分类</button>
        </form>
        <div class="lg:col-span-8 space-y-3">
          <div v-for="c in categories" :key="c.id" class="card-surface px-5 py-4 flex items-center justify-between gap-4">
            <div>
              <p class="font-display font-semibold text-sm">{{ c.name }}</p>
              <p class="text-xs text-muted mt-1">{{ c.description || '—' }}</p>
            </div>
            <span class="text-[10px] text-muted font-mono">{{ c.id }}</span>
          </div>
        </div>
      </div>

      <!-- 订单管理 -->
      <div v-if="tab === 'orders'" class="mt-8">
        <div class="flex gap-2 mb-5">
          <button v-for="f in orderTabs" :key="f.key"
            @click="orderFilter = f.key" class="pill" :class="orderFilter === f.key ? 'pill-active' : ''">{{ f.label }}</button>
        </div>
        <div class="space-y-3">
          <div v-for="order in filteredOrders()" :key="order.id" class="card-surface p-5 flex flex-col sm:flex-row sm:items-center gap-4">
            <div class="flex-1 min-w-0">
              <div class="flex items-center gap-3">
                <RouterLink :to="`/orders/${order.id}`" class="font-display font-semibold text-sm hover:text-accent truncate">{{ order.id }}</RouterLink>
                <span class="rounded-full px-2.5 py-0.5 text-[11px]" :class="order.state ? 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400' : 'bg-accent-soft text-accent'">{{ order.stateLabel }}</span>
              </div>
              <p class="text-xs text-muted mt-2">{{ order.username }} · {{ new Date(order.ordertime).toLocaleString('zh-CN') }} · {{ order.items.length }} 种图书</p>
              <p class="text-xs text-muted mt-1 truncate">{{ order.items.map(i => `《${i.bookName}》×${i.quantity}`).join('、') }}</p>
            </div>
            <div class="flex items-center gap-4">
              <span class="font-display text-lg font-semibold text-accent">¥{{ formatPrice(order.price) }}</span>
              <button v-if="!order.state" @click="confirmOrder(order.id)" class="btn-primary !px-4 !py-2 text-xs">确认发货</button>
            </div>
          </div>
          <p v-if="!filteredOrders().length" class="text-sm text-muted text-center py-10">该状态下暂无订单</p>
        </div>
      </div>
    </template>
  </div>
</template>
