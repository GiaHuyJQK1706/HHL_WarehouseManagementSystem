import { afterEach, describe, expect, it, vi } from 'vitest'

import { getErrorMessage, toFieldErrors } from '@/utils/apiError'
import http from '../http'
import { exportLabels } from '../labels'
import { httpError, json } from './httpError'

const codes = ['DH-261229-00002', 'DH-261229-00001']

describe('exportLabels (API-11)', () => {
  afterEach(() => vi.restoreAllMocks())

  it('200: gửi mã theo thứ tự chọn, trả file và tên file BE đặt', async () => {
    const file = new Blob(['xlsx'])
    const post = vi.spyOn(http, 'post').mockResolvedValue({
      data: file,
      headers: { 'content-disposition': 'attachment; filename="Labels_20261229.xlsx"' },
    })

    expect(await exportLabels(codes)).toEqual({ file, fileName: 'Labels_20261229.xlsx' })
    expect(post).toHaveBeenCalledWith('/labels', { orderCodes: codes }, { responseType: 'blob' })
  })

  it('409: đọc được mã lỗi và errors[] dù body về dạng Blob', async () => {
    vi.spyOn(http, 'post').mockRejectedValue(
      httpError(
        409,
        json({
          code: 'SYSS-0014',
          message: 'Đơn hàng không ở trạng thái cho phép xuất nhãn',
          errors: [{ field: 'orderCodes[1]', code: 'SYSS-0014', message: 'x' }],
        }),
      ),
    )

    const error = await exportLabels(codes).catch((e: unknown) => e)
    expect(getErrorMessage(error)).toBe('SYSS-0014: Đơn hàng không ở trạng thái cho phép xuất nhãn')
    expect(Object.keys(toFieldErrors(error))).toEqual(['orderCodes[1]'])
  })
})
