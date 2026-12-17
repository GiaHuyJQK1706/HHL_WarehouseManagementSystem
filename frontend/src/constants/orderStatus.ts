/** Trạng thái đơn và màu tag (thiết kế 2.5.0, C-06). */

export const OrderStatus = {
  NEW: 0,
  STORED: 1,
  DELIVERED: 2,
  FAILED: 3,
  RETURNED: 4,
} as const

export type OrderStatusValue = (typeof OrderStatus)[keyof typeof OrderStatus]

type TagType = 'primary' | 'info' | 'success' | 'danger' | 'warning'

export const ORDER_STATUS_META: Record<OrderStatusValue, { label: string; tagType: TagType }> = {
  0: { label: 'Đơn hàng mới', tagType: 'primary' },
  1: { label: 'Lưu kho', tagType: 'info' },
  2: { label: 'Giao thành công', tagType: 'success' },
  3: { label: 'Giao thất bại', tagType: 'danger' },
  4: { label: 'Hoàn hàng', tagType: 'warning' },
}

/** Chỉ đơn Lưu kho hoặc Giao thất bại được xác nhận giao (FR-08). */
export function canConfirmDelivery(status: number): boolean {
  return status === OrderStatus.STORED || status === OrderStatus.FAILED
}
