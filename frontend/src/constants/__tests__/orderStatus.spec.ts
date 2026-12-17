import { describe, expect, it } from 'vitest'

import { canConfirmDelivery, OrderStatus } from '../orderStatus'

describe('canConfirmDelivery', () => {
  it('chỉ cho phép đơn Lưu kho và Giao thất bại', () => {
    expect(canConfirmDelivery(OrderStatus.STORED)).toBe(true)
    expect(canConfirmDelivery(OrderStatus.FAILED)).toBe(true)
    expect(canConfirmDelivery(OrderStatus.NEW)).toBe(false)
    expect(canConfirmDelivery(OrderStatus.DELIVERED)).toBe(false)
    expect(canConfirmDelivery(OrderStatus.RETURNED)).toBe(false)
  })
})
