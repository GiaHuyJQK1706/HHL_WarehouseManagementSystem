import { describe, expect, it, vi } from 'vitest'

import http from '../http'
import { searchOrders } from '../orders'

describe('searchOrders (API-04)', () => {
  it('bỏ điều kiện trống và gửi mảng dạng lặp tham số', async () => {
    const page = { items: [], page: 1, size: 10, totalItems: 0, totalPages: 0 }
    const get = vi
      .spyOn(http, 'get')
      .mockResolvedValue({ data: { code: 'SYSS-0001', message: '', data: page } })

    const res = await searchOrders({
      orderCode: '',
      phone: '0912',
      statuses: [1, 3],
      warehouseCodes: [],
      page: 2,
      size: 20,
    })

    expect(res).toEqual(page)
    const config = get.mock.calls[0]![1]!
    expect(config.params).toEqual({ phone: '0912', statuses: [1, 3], page: 2, size: 20 })
    // Serializer thật của axios với cấu hình này cho "statuses=1&statuses=3".
    const url = http.getUri({
      url: '/orders',
      params: config.params,
      paramsSerializer: config.paramsSerializer,
    })
    expect(url).toContain('statuses=1&statuses=3')
    expect(url).not.toContain('%5B')
  })
})
