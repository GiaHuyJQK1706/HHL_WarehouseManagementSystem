import { isAxiosError } from 'axios'

import { fileNameFrom } from '@/utils/download'
import http from './http'
import type { ApiResponse, ImportResult } from './types'

export const TEMPLATE_NAME = 'INB_ImportData.xlsx'

/** Kết quả API-09: lưu hết (`saved`) hoặc có dòng lỗi, không lưu đơn nào (`rejected`). */
export type ImportOutcome =
  | { kind: 'saved'; result: ImportResult }
  | { kind: 'rejected'; file: Blob; fileName: string; totalRows: number; errorRows: number }

/** API-08: tải file mẫu. */
export async function downloadImportTemplate(): Promise<Blob> {
  try {
    const res = await http.get<Blob>('/orders/import/template', { responseType: 'blob' })
    return res.data
  } catch (error) {
    throw await withJsonBody(error)
  }
}

/**
 * API-09. Cùng 1 endpoint trả JSON (200, 400, 413) hoặc file Excel (422), mà axios phải chọn
 * `responseType` trước khi gửi. Vì vậy luôn nhận Blob rồi tự đọc JSON khi cần.
 */
export async function importOrders(file: File): Promise<ImportOutcome> {
  const form = new FormData()
  form.append('file', file)
  try {
    const res = await http.post<Blob>('/orders/import', form, { responseType: 'blob' })
    const body = JSON.parse(await res.data.text()) as ApiResponse<ImportResult>
    return { kind: 'saved', result: body.data! }
  } catch (error) {
    if (isAxiosError<Blob>(error) && error.response?.status === 422) {
      const { data, headers } = error.response
      return {
        kind: 'rejected',
        file: data,
        fileName: fileNameFrom(headers['content-disposition'], 'INB_ImportError.xlsx'),
        totalRows: Number(headers['x-total-rows']),
        errorRows: Number(headers['x-error-rows']),
      }
    }
    throw await withJsonBody(error)
  }
}

/** Đổi body lỗi từ Blob về JSON để `getErrorMessage` / `toFieldErrors` đọc được như API khác. */
async function withJsonBody(error: unknown): Promise<unknown> {
  if (isAxiosError(error) && error.response?.data instanceof Blob) {
    try {
      error.response.data = JSON.parse(await error.response.data.text())
    } catch {
      // Không phải JSON (vd. trang lỗi HTML của Nginx): getErrorMessage sẽ báo SYSS-0002.
    }
  }
  return error
}
