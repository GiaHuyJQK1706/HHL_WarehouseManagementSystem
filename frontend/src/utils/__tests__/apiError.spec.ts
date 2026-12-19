import { describe, expect, it } from 'vitest'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'

import { getErrorMessage, toFieldErrors } from '../apiError'

function axiosError(status: number, data: unknown): AxiosError {
  const config = { headers: new AxiosHeaders() }
  const response = { status, data, statusText: '', headers: {}, config } as AxiosResponse
  return new AxiosError('fail', 'ERR', config, null, response)
}

describe('apiError', () => {
  it('ưu tiên message do BE trả về', () => {
    const err = axiosError(404, {
      code: 'SYSS-1100',
      message: 'Đơn hàng không tồn tại trong hệ thống',
    })

    expect(getErrorMessage(err)).toBe('SYSS-1100: Đơn hàng không tồn tại trong hệ thống')
  })

  it('báo mất kết nối khi không có response', () => {
    const err = new AxiosError('Network Error', 'ERR_NETWORK')

    expect(getErrorMessage(err)).toBe('SYSS-0002: Không kết nối được máy chủ, vui lòng thử lại')
  })

  it('gom errors[] thành map field -> message', () => {
    const err = axiosError(400, {
      code: 'SYSS-0002',
      message: 'Thất bại',
      errors: [{ field: 'supplier.phone', code: 'SYSS-0004', message: 'Chuỗi chỉ bao gồm số' }],
    })

    expect(toFieldErrors(err)).toEqual({ 'supplier.phone': 'SYSS-0004: Chuỗi chỉ bao gồm số' })
  })
})
