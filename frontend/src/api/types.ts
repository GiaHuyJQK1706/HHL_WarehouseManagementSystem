/** Kiểu dữ liệu dùng chung với BE (thiết kế 2.6.1). */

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

export interface FailReason {
  code: string
  name: string
}
