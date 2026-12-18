import http from './http'
import type { ApiResponse, LoginRequest, LoginResponse } from './types'

/** API-01: đăng nhập, trả JWT 8 giờ. Lỗi 401 SYSS-2000/2001 do màn Login tự hiển thị. */
export async function login(req: LoginRequest): Promise<LoginResponse> {
  const res = await http.post<ApiResponse<LoginResponse>>('/auth/login', req)
  return res.data.data!
}
