import type { BookSort, CatalogFilters } from './types'

/** 排序胶囊选项，与后端 BookSort 枚举一一对应。 */
export const SORT_OPTIONS: { value: BookSort; label: string }[] = [
  { value: 'name', label: '综合' },
  { value: 'priceAsc', label: '价格从低到高' },
  { value: 'priceDesc', label: '价格从高到低' },
  { value: 'ratingDesc', label: '评分最高' },
  { value: 'reviewCountDesc', label: '评价最多' },
]

const SORT_VALUES = new Set<string>(SORT_OPTIONS.map(o => o.value))

export const DEFAULT_FILTERS: CatalogFilters = {
  sort: 'name',
  inStockOnly: false,
  minPrice: undefined,
  maxPrice: undefined,
}

function price(raw: unknown): number | undefined {
  if (typeof raw !== 'string' || !raw.trim()) return undefined
  const n = Number(raw.trim())
  return Number.isFinite(n) && n >= 0 ? n : undefined
}

/** 从 URL query 恢复状态：非法 sort / 负价格 / 无效数字一律回落到安全值，不打后端 400。 */
export function parseFilters(raw: Record<string, unknown>): CatalogFilters {
  const sort = typeof raw.sort === 'string' && SORT_VALUES.has(raw.sort)
    ? raw.sort as BookSort
    : 'name'
  const inStockOnly = raw.inStockOnly === 'true' || raw.inStockOnly === true
  const minPrice = price(raw.minPrice)
  let maxPrice = price(raw.maxPrice)
  if (minPrice !== undefined && maxPrice !== undefined && maxPrice < minPrice) maxPrice = undefined
  return { sort, inStockOnly, minPrice, maxPrice }
}

/** 只写非默认值：URL 保持干净，链接分享后能原样恢复。 */
export function filtersToQuery(filters: CatalogFilters): Record<string, string | undefined> {
  return {
    sort: filters.sort === 'name' ? undefined : filters.sort,
    inStockOnly: filters.inStockOnly ? 'true' : undefined,
    minPrice: filters.minPrice === undefined ? undefined : String(filters.minPrice),
    maxPrice: filters.maxPrice === undefined ? undefined : String(filters.maxPrice),
  }
}
