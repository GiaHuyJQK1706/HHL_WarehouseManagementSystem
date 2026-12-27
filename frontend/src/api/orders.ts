import http from './http'
import type {
  ApiResponse,
  CreateOrderRequest,
  CreateOrderResponse,
  DeliveryRequest,
  DeliveryResponse,
  OrderDetail,
  OrderListItem,
  PageResponse,
} from './types'

/** Query của API-04; trường rỗng được bỏ đi trước khi gửi. */
export interface OrderSearchParams {
  orderCode?: string
  phone?: string
  statuses?: number[]
  warehouseCodes?: string[]
  page: number
  size: number
}

/**
 * API-04 `GET /api/orders`. Mảng gửi dạng lặp tham số `statuses=0&statuses=3` (Spring bind được),
 * nên tắt kiểu mặc định `statuses[]=0` của axios bằng `indexes: null`.
 */
export async function searchOrders(
  params: OrderSearchParams,
): Promise<PageResponse<OrderListItem>> {
  const res = await http.get<ApiResponse<PageResponse<OrderListItem>>>('/orders', {
    params: compact(params),
    paramsSerializer: { indexes: null },
  })
  return res.data.data!
}

/** Bỏ chuỗi rỗng / mảng rỗng: "không lọc" thì không gửi tham số. */
function compact(params: OrderSearchParams): Record<string, unknown> {
  return Object.fromEntries(
    Object.entries(params).filter(
      ([, v]) => v !== '' && v != null && !(Array.isArray(v) && !v.length),
    ),
  )
}

/** API-05 `POST /api/orders`: trả mã đơn vừa sinh. Lỗi field (400) để màn hình gắn dưới từng ô. */
export async function createOrder(body: CreateOrderRequest): Promise<CreateOrderResponse> {
  const res = await http.post<ApiResponse<CreateOrderResponse>>('/orders', body)
  return res.data.data!
}

/** API-06 `GET /api/orders/{orderCode}`. Mã lấy từ URL người dùng gõ nên phải encode. */
export async function fetchOrder(orderCode: string): Promise<OrderDetail> {
  const res = await http.get<ApiResponse<OrderDetail>>(`/orders/${encodeURIComponent(orderCode)}`)
  return res.data.data!
}

/** API-07 `POST /api/orders/{orderCode}/delivery`: xác nhận giao thành công / thất bại. */
export async function confirmDelivery(
  orderCode: string,
  body: DeliveryRequest,
): Promise<DeliveryResponse> {
  const res = await http.post<ApiResponse<DeliveryResponse>>(
    `/orders/${encodeURIComponent(orderCode)}/delivery`,
    body,
  )
  return res.data.data!
}
