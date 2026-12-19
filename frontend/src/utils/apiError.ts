import { isAxiosError } from 'axios'

import type { ApiResponse, FieldErrorItem } from '@/api/types'
import { formatError } from '@/constants/errorCodes'

const NETWORK_ERROR = 'Không kết nối được máy chủ, vui lòng thử lại'

/**
 * Chuỗi lỗi cho alert/toast, dạng `SYSS-xxxx: <nội dung>` (C-01): ưu tiên mã + message BE trả về;
 * mất kết nối hoặc lỗi không rõ thì quy về SYSS-0002.
 */
export function getErrorMessage(error: unknown): string {
  if (isAxiosError<ApiResponse<unknown>>(error)) {
    const body = error.response?.data
    if (body?.code) return formatError(body.code, body.message)
    if (!error.response) return formatError('SYSS-0002', NETWORK_ERROR)
  }
  return formatError('SYSS-0002')
}

/** Lỗi do BE từ chối có chủ đích (4xx có mã SYSS), khác lỗi hệ thống 5xx / mất mạng. */
export function isClientError(error: unknown): boolean {
  const status = isAxiosError(error) ? error.response?.status : undefined
  return status !== undefined && status >= 400 && status < 500
}

/** Gom errors[] của BE thành { field: "SYSS-xxxx: nội dung" } để gắn dưới từng field (A-06, C-01). */
export function toFieldErrors(error: unknown): Record<string, string> {
  if (!isAxiosError<ApiResponse<unknown>>(error)) return {}
  const items: FieldErrorItem[] = error.response?.data?.errors ?? []
  return Object.fromEntries(items.map((e) => [e.field, formatError(e.code, e.message)]))
}
