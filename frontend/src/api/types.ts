/** Kiểu dữ liệu dùng chung với BE (thiết kế 2.6.1). */

import type { OrderStatusValue } from '@/constants/orderStatus'

export interface FieldErrorItem {
  field: string
  code: string
  message: string
}

/** Response chuẩn (AD-02 / A-03). */
export interface ApiResponse<T> {
  code: string
  message: string
  data: T | null
  errors?: FieldErrorItem[]
}

/** Dữ liệu phân trang (A-05): page bắt đầu từ 1. */
export interface PageResponse<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface Warehouse {
  code: string
  name: string
  address: string
  latitude: number
  longitude: number
  capacity: number
  available: number
}

/** API-03: lý do giao thất bại LD1–LD5. */
export interface FailReason {
  code: string
  description: string
}

/** NCC / BNH trên 1 dòng danh sách đơn. */
export interface PartyView {
  name: string
  address: string
  phone: string
  email: string | null
}

/** 1 dòng của API-04. Thời gian là chuỗi ISO-8601 có offset (+07:00). */
export interface OrderListItem {
  orderCode: string
  createdAt: string
  status: OrderStatusValue
  statusName: string
  /** `null` khi đơn còn trạng thái Mới (chưa điều phối vào kho). */
  warehouse: { code: string; name: string } | null
  supplier: PartyView
  receiver: PartyView
  storedAt: string | null
  deliveredAt: string | null
  failCount: number
  returnedAt: string | null
}

/** 1 bên trên màn chi tiết đơn, thêm tọa độ so với danh sách. */
export interface PartyDetail extends PartyView {
  latitude: number
  longitude: number
}

/** 1 lần đổi trạng thái của đơn. */
export interface OrderHistory {
  performedAt: string
  status: OrderStatusValue
  statusName: string
  /** `null` ở dòng tạo đơn (Q-14). */
  warehouseCode: string | null
  /** Chỉ có ở dòng Giao thất bại. */
  failReason: FailReason | null
  /** Username, hoặc `system` khi do batch thực hiện. */
  performedBy: string
}

/** API-06 response `data`. */
export interface OrderDetail extends Omit<OrderListItem, 'warehouse' | 'supplier' | 'receiver'> {
  /** `true` khi trạng thái là 1 hoặc 3 (NV-04). */
  canConfirmDelivery: boolean
  /** `null` khi đơn chưa điều phối. */
  warehouse: { code: string; name: string; address: string } | null
  supplier: PartyDetail
  receiver: PartyDetail
  /** Mới nhất trước, luôn có ít nhất 1 dòng. */
  histories: OrderHistory[]
}

/** API-01 request. */
export interface LoginRequest {
  username: string
  password: string
  warehouseCode: string
}

/** API-01 response `data`. */
export interface LoginResponse {
  accessToken: string
  tokenType: 'Bearer'
  expiresIn: number
  user: { username: string; fullName: string }
  warehouse: { code: string; name: string }
  managedWarehouseCodes: string[]
}

/**
 * 1 bên của API-05. Tọa độ gửi dạng chuỗi (BE nhận cả số lẫn chuỗi) để giữ nguyên số người dùng gõ,
 * không bị JS làm tròn trước khi BE kiểm tra 15 chữ số thập phân.
 */
export interface PartyRequest {
  name: string
  address: string
  phone: string
  email: string | null
  latitude: string
  longitude: string
}

/** API-05 request. */
export interface CreateOrderRequest {
  supplier: PartyRequest
  receiver: PartyRequest
}

/** API-05 response `data`. */
export interface CreateOrderResponse {
  orderCode: string
  createdAt: string
  status: OrderStatusValue
  statusName: string
}

export type DeliveryResult = 'SUCCESS' | 'FAILED'

/** API-07 request. */
export interface DeliveryRequest {
  result: DeliveryResult
  /** Mã LD1–LD5, bắt buộc khi `FAILED`. */
  failReasonCode: string | null
}

/** API-07 response `data`: đơn sau khi xác nhận giao. */
export interface DeliveryResponse {
  orderCode: string
  status: OrderStatusValue
  statusName: string
  /** Giờ server ghi nhận lần giao này. */
  deliveredAt: string
  failCount: number
}

/** API-09 response `data` khi import thành công. */
export interface ImportResult {
  totalRows: number
  createdCount: number
  firstOrderCode: string
  lastOrderCode: string
}

/** API-11 request: 1–10 mã đơn, theo thứ tự muốn in. */
export interface LabelRequest {
  orderCodes: string[]
}

/** API-10 response `data`: kết quả 1 lượt điều phối. */
export interface DispatchResult {
  batchLogId: number
  /** Số đơn mới lấy ra trong lượt (≤ 100) = assignedCount + skippedCount. */
  totalCount: number
  assignedCount: number
  /** Số đơn không còn kho trống, giữ trạng thái Đơn hàng mới. */
  skippedCount: number
  startedAt: string
  finishedAt: string
}
