import http from './http'
import type { ApiResponse, DispatchResult } from './types'

/** API-10 `POST /api/dispatch/run`: chạy 1 lượt điều phối, xong mới trả kết quả. */
export async function runDispatch(): Promise<DispatchResult> {
  const res = await http.post<ApiResponse<DispatchResult>>('/dispatch/run')
  return res.data.data!
}
