import { isAxiosError } from 'axios'

/**
 * Với API trả file (`responseType: 'blob'`), lỗi JSON của BE cũng về dưới dạng Blob. Đổi body lỗi
 * về JSON để `getErrorMessage` / `toFieldErrors` đọc được như API khác.
 */
export async function withJsonBody(error: unknown): Promise<unknown> {
  if (isAxiosError(error) && error.response?.data instanceof Blob) {
    try {
      error.response.data = JSON.parse(await error.response.data.text())
    } catch {
      // Không phải JSON (vd. trang lỗi HTML của Nginx): getErrorMessage sẽ báo SYSS-0002.
    }
  }
  return error
}
