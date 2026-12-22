import { afterEach, describe, expect, it, vi } from 'vitest'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'

import { getErrorMessage } from '@/utils/apiError'
import http from '../http'
import { importOrders } from '../imports'

const file = new File(['x'], 'don_hang.xlsx')
const json = (body: unknown) => new Blob([JSON.stringify(body)], { type: 'application/json' })

function httpError(status: number, data: Blob, headers: Record<string, string> = {}) {
  const config = { headers: new AxiosHeaders() }
  const response = { status, data, headers, config, statusText: '' } as AxiosResponse
  return new AxiosError(String(status), undefined, undefined, undefined, response)
}

describe('importOrders (API-09)', () => {
  afterEach(() => vi.restoreAllMocks())

  it('200: gửi multipart part "file" và đọc JSON từ Blob', async () => {
    const result = {
      totalRows: 2,
      createdCount: 2,
      firstOrderCode: 'DH-261221-00001',
      lastOrderCode: 'DH-261221-00002',
    }
    const post = vi
      .spyOn(http, 'post')
      .mockResolvedValue({ data: json({ code: 'SYSS-0001', message: '', data: result }) })

    expect(await importOrders(file)).toEqual({ kind: 'saved', result })
    expect((post.mock.calls[0]![1] as FormData).get('file')).toBeInstanceOf(File)
  })

  it('422: trả file lỗi, tên file và số dòng lấy từ header', async () => {
    const body = new Blob(['xlsx'])
    vi.spyOn(http, 'post').mockRejectedValue(
      httpError(422, body, {
        'content-disposition': 'attachment; filename="INB_ImportError_20261221.xlsx"',
        'x-total-rows': '250',
        'x-error-rows': '3',
      }),
    )

    expect(await importOrders(file)).toEqual({
      kind: 'rejected',
      file: body,
      fileName: 'INB_ImportError_20261221.xlsx',
      totalRows: 250,
      errorRows: 3,
    })
  })

  it('400/413: ném lỗi có body JSON để hiện đúng mã SYSS', async () => {
    vi.spyOn(http, 'post').mockRejectedValue(
      httpError(400, json({ code: 'SYSS-0010', message: 'Giá trị vượt quá quy định 1000 dòng' })),
    )
    const error = await importOrders(file).catch((e: unknown) => e)
    expect(getErrorMessage(error)).toBe('SYSS-0010: Giá trị vượt quá quy định 1000 dòng')
  })

  it('body lỗi không phải JSON → SYSS-0002', async () => {
    vi.spyOn(http, 'post').mockRejectedValue(httpError(502, new Blob(['<html>'])))
    const error = await importOrders(file).catch((e: unknown) => e)
    expect(getErrorMessage(error)).toBe('SYSS-0002: Thất bại')
  })
})
