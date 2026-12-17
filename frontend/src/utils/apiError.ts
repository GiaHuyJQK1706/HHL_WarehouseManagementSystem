import { isAxiosError } from 'axios'

import type { ApiResponse, FieldErrorItem } from '@/api/types'
import { ERROR_MESSAGES } from '@/constants/errorCodes'

const NETWORK_ERROR = 'Không kết nối được máy chủ, vui lòng thử lại'

/** Lấy message hiển thị cho toast từ lỗi gọi API: ưu tiên message của BE, sau đó bảng SYSS. */
export function getErrorMessage(error: unknown): string {
  if (isAxiosError<ApiResponse<unknown>>(error)) {
    const body = error.response?.data
    if (body?.message) return body.message
    if (body?.code && ERROR_MESSAGES[body.code]) return ERROR_MESSAGES[body.code]!
    if (!error.response) return NETWORK_ERROR
  }
  return ERROR_MESSAGES['SYSS-0002']!
}

/** Gom errors[] của BE thành { field: message } để gắn vào form (A-06). */
export function toFieldErrors(error: unknown): Record<string, string> {
  if (!isAxiosError<ApiResponse<unknown>>(error)) return {}
  const items: FieldErrorItem[] = error.response?.data?.errors ?? []
  return Object.fromEntries(items.map((e) => [e.field, e.message]))
}
