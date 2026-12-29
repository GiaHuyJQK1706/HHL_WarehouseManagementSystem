import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

import type { OrderListItem } from '@/api/types'
import { useOrderSearchStore } from '../orderSearch'

function order(n: number, status: OrderListItem['status'] = 1): OrderListItem {
  const party = { name: 'A', address: 'B', phone: '0912', email: null }
  return {
    orderCode: `DH-261130-${String(n).padStart(5, '0')}`,
    createdAt: '2026-11-30T08:00:00+07:00',
    status,
    statusName: '',
    warehouse: status === 0 ? null : { code: 'K-MD', name: 'Kho Miếu Đầm' },
    supplier: party,
    receiver: party,
    storedAt: null,
    deliveredAt: null,
    failCount: 0,
    returnedAt: null,
  }
}

describe('orderSearch store (SCR-02)', () => {
  beforeEach(() => setActivePinia(createPinia()))

  it('NV-02: mặc định lọc theo kho đăng nhập, giữ nguyên khi mở lại cùng phiên', () => {
    const s = useOrderSearchStore()
    s.ensureDefaults('token-1', 'K-MD')
    expect(s.filter.warehouseCodes).toEqual(['K-MD'])

    s.apply({ orderCode: 'DH', phone: '', statuses: [3], warehouseCodes: [] })
    s.page = 3
    s.ensureDefaults('token-1', 'K-MD')
    expect(s.filter.statuses).toEqual([3])
    expect(s.page).toBe(3)

    // Đăng nhập lại (phiên khác) → về mặc định của kho mới, bỏ đơn đã chọn.
    s.toggle(order(1), true)
    s.ensureDefaults('token-2', 'K-SS')
    expect(s.filter).toEqual({ orderCode: '', phone: '', statuses: [], warehouseCodes: ['K-SS'] })
    expect(s.selectedCount).toBe(0)
  })

  it('chỉ chọn được đơn Lưu kho / Giao thất bại', () => {
    const s = useOrderSearchStore()
    expect(s.toggle(order(1, 0), true)).toBe(false)
    expect(s.toggle(order(2, 2), true)).toBe(false)
    expect(s.toggle(order(3, 4), true)).toBe(false)
    expect(s.toggle(order(4, 1), true)).toBe(true)
    expect(s.toggle(order(5, 3), true)).toBe(true)
    expect(s.selectedCount).toBe(2)
  })

  it('chặn đơn thứ 11, bỏ chọn rồi chọn lại được', () => {
    const s = useOrderSearchStore()
    for (let i = 1; i <= 10; i++) expect(s.toggle(order(i), true)).toBe(true)
    expect(s.toggle(order(11), true)).toBe(false)
    expect(s.selectedCount).toBe(10)

    s.toggle(order(1), false)
    expect(s.toggle(order(11), true)).toBe(true)
  })

  it('chọn tất cả trên trang: vượt 10 thì không chọn gì thêm', () => {
    const s = useOrderSearchStore()
    s.toggle(order(100), true)
    const page = Array.from({ length: 10 }, (_, i) => order(i + 1))
    expect(s.selectAll(page)).toBe(false)
    expect(s.selectedCount).toBe(1)

    expect(s.selectAll([...page.slice(0, 9), order(50, 0)])).toBe(true)
    expect(s.selectedCount).toBe(10)
    s.unselect(page.map((i) => i.orderCode))
    expect(s.selectedCount).toBe(1)
  })
})
