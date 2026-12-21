import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

import type { OrderListItem } from '@/api/types'
import { OrderStatus } from '@/constants/orderStatus'

/** Kích thước trang cho phép (A-05) và số đơn tối đa mỗi lần xuất nhãn (NV-03). */
export const PAGE_SIZES = [10, 20, 50] as const
export const MAX_LABELS = 10

export interface OrderFilter {
  orderCode: string
  phone: string
  statuses: number[]
  warehouseCodes: string[]
}

/**
 * Bản sao độc lập của bộ lọc. Không dùng `structuredClone`: nó ném DataCloneError với Proxy
 * reactive của Vue (form và state Pinia đều là Proxy).
 */
export function copyFilter(f: OrderFilter): OrderFilter {
  return { ...f, statuses: [...f.statuses], warehouseCodes: [...f.warehouseCodes] }
}

/** Đơn chọn được để xuất nhãn: Lưu kho hoặc Giao thất bại (Q-11). */
export function isLabelable(status: number): boolean {
  return status === OrderStatus.STORED || status === OrderStatus.FAILED
}

/**
 * Trạng thái màn SCR-02 sống ngoài component (NV-02): sang SCR-03/SCR-04 rồi quay lại vẫn giữ
 * điều kiện đã tìm, trang hiện tại và các đơn đã chọn.
 *
 * `filter` là điều kiện **đã áp dụng** (lần bấm Tìm gần nhất), khác với nội dung đang gõ trên form:
 * đổi trang luôn dùng `filter`, không lấy chữ đang gõ dở.
 */
export const useOrderSearchStore = defineStore('orderSearch', () => {
  /** Phiên (user + kho) mà bộ lọc thuộc về; đổi phiên thì quay về mặc định của phiên mới. */
  const owner = ref<string | null>(null)
  const filter = ref<OrderFilter>(emptyFilter([]))
  const page = ref(1)
  const size = ref<number>(PAGE_SIZES[0])
  /** Đơn đã chọn, theo mã đơn; Map giữ thứ tự chọn và giữ qua các trang (SCR-02 ⑪). */
  const selected = ref(new Map<string, OrderListItem>())

  const selectedCount = computed(() => selected.value.size)

  /** Mặc định NV-02: lọc theo kho đăng nhập. Gọi khi mở màn; giữ nguyên nếu vẫn cùng phiên. */
  function ensureDefaults(sessionKey: string, loginWarehouse: string) {
    if (owner.value === sessionKey) return
    owner.value = sessionKey
    reset(loginWarehouse)
    selected.value = new Map()
  }

  /** ⑥ Xóa điều kiện: ①–④ về mặc định, về trang 1 (giữ số dòng/trang và đơn đã chọn). */
  function reset(loginWarehouse: string) {
    filter.value = emptyFilter([loginWarehouse])
    page.value = 1
  }

  function apply(next: OrderFilter) {
    filter.value = copyFilter(next)
    page.value = 1
  }

  /**
   * Chọn / bỏ chọn 1 đơn. Trả `false` nếu bị chặn: đơn không ở trạng thái 1/3, hoặc đã đủ 10
   * (đơn thứ 11 → màn hình báo SYSS-0010).
   */
  function toggle(item: OrderListItem, checked: boolean): boolean {
    const next = new Map(selected.value)
    if (!checked) {
      next.delete(item.orderCode)
    } else {
      if (!isLabelable(item.status)) return false
      if (!next.has(item.orderCode) && next.size >= MAX_LABELS) return false
      next.set(item.orderCode, item)
    }
    selected.value = next
    return true
  }

  /**
   * Chọn tất cả đơn chọn được trên trang. Tất cả hoặc không: nếu vượt 10 thì không chọn thêm gì và
   * trả `false` để báo SYSS-0010.
   */
  function selectAll(items: OrderListItem[]): boolean {
    const next = new Map(selected.value)
    items.filter((i) => isLabelable(i.status)).forEach((i) => next.set(i.orderCode, i))
    if (next.size > MAX_LABELS) return false
    selected.value = next
    return true
  }

  function unselectAll(items: OrderListItem[]) {
    const next = new Map(selected.value)
    items.forEach((i) => next.delete(i.orderCode))
    selected.value = next
  }

  function clearSelection() {
    selected.value = new Map()
  }

  return {
    owner,
    filter,
    page,
    size,
    selected,
    selectedCount,
    ensureDefaults,
    reset,
    apply,
    toggle,
    selectAll,
    unselectAll,
    clearSelection,
  }
})

function emptyFilter(warehouseCodes: string[]): OrderFilter {
  return { orderCode: '', phone: '', statuses: [], warehouseCodes }
}
