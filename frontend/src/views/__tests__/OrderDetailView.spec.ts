import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessage } from 'element-plus'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'

import router from '@/router'
import { fetchOrder } from '@/api/orders'
import type { OrderDetail } from '@/api/types'
import DeliveryDialog from '@/components/DeliveryDialog.vue'
import OrderDetailView from '../OrderDetailView.vue'

vi.mock('@/api/orders', () => ({ fetchOrder: vi.fn<typeof fetchOrder>() }))
vi.mock('@/api/masterData', () => ({ fetchFailReasons: () => Promise.resolve([]) }))

const CODE = 'DH-261129-00041'

/** Đơn trên mockup SCR-04: giao thất bại 2 lần ở kho K-ND. */
function order(overrides: Partial<OrderDetail> = {}): OrderDetail {
  const party = { address: 'Số 1 đường Ví Dụ', latitude: 21, longitude: 105.8 }
  return {
    orderCode: CODE,
    createdAt: '2026-11-29T16:40:12+07:00',
    status: 3,
    statusName: 'Giao thất bại',
    canConfirmDelivery: true,
    warehouse: { code: 'K-ND', name: 'Kho Nghĩa Đô', address: 'Số 29, đường Nghĩa Đô' },
    storedAt: '2026-11-29T17:00:02+07:00',
    deliveredAt: '2026-11-30T10:05:33+07:00',
    failCount: 2,
    returnedAt: null,
    supplier: { ...party, name: 'NCC Ví Dụ A', phone: '0000000101', email: 'ncc-a@example.com' },
    receiver: { ...party, name: 'BNH Ví Dụ A', phone: '0000000201', email: null },
    histories: [
      {
        performedAt: '2026-11-30T10:05:33+07:00',
        status: 3,
        statusName: 'Giao thất bại',
        warehouseCode: 'K-ND',
        failReason: { code: 'LD1', description: 'Khách hàng vắng, hẹn giao sau' },
        performedBy: 'user01',
      },
      {
        performedAt: '2026-11-29T16:40:12+07:00',
        status: 0,
        statusName: 'Đơn hàng mới',
        warehouseCode: null,
        failReason: null,
        performedBy: 'user01',
      },
    ],
    ...overrides,
  }
}

function httpError(status: number, code: string, message: string): AxiosError {
  return new AxiosError(String(status), undefined, undefined, undefined, {
    status,
    data: { code, message, data: null },
    headers: {},
    config: { headers: new AxiosHeaders() },
    statusText: '',
  } as AxiosResponse)
}

async function mountView() {
  const wrapper = mount(OrderDetailView, {
    props: { orderCode: CODE },
    global: { plugins: [ElementPlus, router] },
  })
  await flushPromises()
  return wrapper
}

describe('OrderDetailView (SCR-04)', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(fetchOrder).mockReset()
    vi.restoreAllMocks()
  })

  it('hiện 4 khối thông tin và lịch sử theo thứ tự BE trả về', async () => {
    vi.mocked(fetchOrder).mockResolvedValue(order())
    const wrapper = await mountView()

    expect(fetchOrder).toHaveBeenCalledWith(CODE)
    const cards = wrapper.findAll('[data-test=card]').map((c) => c.text())
    expect(cards[0]).toContain('29/11/2026 16:40:12')
    expect(cards[0]).toContain('3 · Giao thất bại')
    expect(cards[0]).toContain('Ngày hoàn hàng–')
    expect(cards[1]).toContain('Số 29, đường Nghĩa Đô')
    expect(cards[2]).toContain('ncc-a@example.com')
    expect(cards[3]).toContain('Email–')

    const rows = wrapper.findAll('[data-test=histories] tbody tr').map((r) => r.text())
    expect(rows).toHaveLength(2)
    expect(rows[0]).toContain('LD1 – Khách hàng vắng, hẹn giao sau')
    expect(rows[1]).toContain('0 · Đơn hàng mới')
    expect(wrapper.find('[data-test=confirm]').attributes('disabled')).toBeUndefined()
  })

  it('đơn mới: kho "Chưa điều phối", nút Xác nhận giao hàng bị khóa (NV-04)', async () => {
    vi.mocked(fetchOrder).mockResolvedValue(
      order({ status: 0, canConfirmDelivery: false, warehouse: null, storedAt: null }),
    )
    const wrapper = await mountView()
    expect(wrapper.findAll('[data-test=card]')[1]!.text()).toContain('Chưa điều phối')
    expect(wrapper.find('[data-test=confirm]').attributes('disabled')).toBeDefined()
  })

  it('404: trang thông báo SYSS-1100 + nút Về danh sách, không toast, không Thử lại', async () => {
    const toast = vi.spyOn(ElMessage, 'error')
    vi.mocked(fetchOrder).mockRejectedValue(
      httpError(404, 'SYSS-1100', 'Đơn hàng không tồn tại trong hệ thống'),
    )
    const wrapper = await mountView()
    expect(wrapper.text()).toContain('SYSS-1100: Đơn hàng không tồn tại trong hệ thống')
    expect(wrapper.find('[data-test=to-list]').attributes('href')).toBe('/orders')
    expect(wrapper.find('[data-test=retry]').exists()).toBe(false)
    expect(toast).not.toHaveBeenCalled()
  })

  it('lỗi hệ thống: toast SYSS-0002, bấm Thử lại thì tải lại được', async () => {
    const toast = vi.spyOn(ElMessage, 'error')
    vi.mocked(fetchOrder).mockRejectedValueOnce(httpError(500, 'SYSS-0002', 'Thất bại'))
    vi.mocked(fetchOrder).mockResolvedValueOnce(order())
    const wrapper = await mountView()
    expect(toast).toHaveBeenCalledWith('SYSS-0002: Thất bại')

    await wrapper.find('[data-test=retry]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test=failure]').exists()).toBe(false)
    expect(wrapper.text()).toContain('NCC Ví Dụ A')
  })

  it('đổi mã trên URL: tải đơn mới, bỏ response của mã cũ về muộn', async () => {
    let resolveOld!: (o: OrderDetail) => void
    vi.mocked(fetchOrder)
      .mockReturnValueOnce(new Promise((resolve) => (resolveOld = resolve)))
      .mockResolvedValueOnce(order({ orderCode: 'DH-261129-00042' }))
    const wrapper = await mountView()
    await wrapper.setProps({ orderCode: 'DH-261129-00042' })
    await flushPromises()

    resolveOld(order())
    await flushPromises()
    expect(wrapper.find('h2').text()).toContain('DH-261129-00042')
  })
  it('② mở POP-02 của đúng đơn; xác nhận xong thì tải lại trạng thái và lịch sử', async () => {
    vi.mocked(fetchOrder)
      .mockResolvedValueOnce(order())
      .mockResolvedValueOnce(order({ status: 2, canConfirmDelivery: false }))
    const wrapper = await mountView()
    const dialog = () => wrapper.findComponent(DeliveryDialog)
    expect(dialog().props('modelValue')).toBe(false)

    await wrapper.find('[data-test=confirm]').trigger('click')
    expect(dialog().props()).toMatchObject({ modelValue: true, orderCode: CODE })

    dialog().vm.$emit('changed')
    await flushPromises()
    expect(fetchOrder).toHaveBeenCalledTimes(2)
    expect(wrapper.find('[data-test=card]').text()).toContain('2 · Giao thành công')
    expect(wrapper.find('[data-test=confirm]').attributes('disabled')).toBeDefined()
  })

  it('đổi sang đơn khác khi POP-02 đang mở: popup đóng, không xác nhận nhầm đơn', async () => {
    vi.mocked(fetchOrder)
      .mockResolvedValueOnce(order())
      .mockResolvedValueOnce(order({ orderCode: 'DH-261129-00042' }))
    const wrapper = await mountView()
    await wrapper.find('[data-test=confirm]').trigger('click')
    await wrapper.setProps({ orderCode: 'DH-261129-00042' })
    await flushPromises()
    expect(wrapper.findComponent(DeliveryDialog).props()).toMatchObject({
      modelValue: false,
      orderCode: 'DH-261129-00042',
    })
  })
})
