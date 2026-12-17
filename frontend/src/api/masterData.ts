import http from './http'
import type { ApiResponse, FailReason, Warehouse } from './types'

/** API-02: danh sách 20 kho. */
export async function fetchWarehouses(): Promise<Warehouse[]> {
  const res = await http.get<ApiResponse<Warehouse[]>>('/warehouses')
  return res.data.data ?? []
}

/** API-03: lý do giao thất bại LD1–LD5. */
export async function fetchFailReasons(): Promise<FailReason[]> {
  const res = await http.get<ApiResponse<FailReason[]>>('/fail-reasons')
  return res.data.data ?? []
}
