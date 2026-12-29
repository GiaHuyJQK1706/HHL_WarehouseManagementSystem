import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessage, ElMessageBox, type MessageBoxData } from 'element-plus'

import router from '@/router'
import { httpError } from '@/api/__tests__/httpError'
import { exportLabels, type LabelFile } from '@/api/labels'
import { fetchWarehouses } from '@/api/masterData'
import { searchOrders } from '@/api/orders'
import type { OrderListItem, PageResponse } from '@/api/types'
import { useAuthStore } from '@/stores/auth'
import { useOrderSearchStore } from '@/stores/orderSearch'
import { saveBlob } from '@/utils/download'
import OrderListView from '../OrderListView.vue'

vi.mock('@/api/orders', () => ({ searchOrders: vi.fn<typeof searchOrders>() }))
vi.mock('@/api/labels', () => ({ exportLabels: vi.fn<typeof exportLabels>() }))
vi.mock('@/utils/download', () => ({ saveBlob: vi.fn<typeof saveBlob>() }))
vi.mock('@/api/masterData', () => ({ fetchWarehouses: vi.fn<typeof fetchWarehouses>() }))

const party = { name: 'NCC Ví Dụ E', address: 'Số 9 đường Ví Dụ', phone: '0000000105', email: null }

/** Đơn số n; mặc định Lưu kho nên chọn được để xuất nhãn. */
function order(n: number, status: OrderListItem['status'] = 1): OrderListItem {
  return {
    orderCode: `DH-261130-${String(n).padStart(5, '0')}`,
    createdAt: '2026-11-30T09:15:00+07:00',
    status,
    statusName: '',
    warehouse: status === 0 ? null : { code: 'K-MD', name: 'Kho Miếu Đầm' },
    supplier: party,
    receiver: { ...party, name: 'BNH Ví Dụ E' },
    storedAt: null,
    deliveredAt: null,
    failCount: 0,
    returnedAt: null,
  }
}

function pageOf(
  items: OrderListItem[],
  page = 1,
  totalItems = items.length,
): PageResponse<OrderListItem> {
  return { items, page, size: 10, totalItems, totalPages: Math.ceil(totalItems / 10) }
}

async function mountView() {
  await router.push('/orders')
  const wrapper = mount(OrderListView, { global: { plugins: [ElementPlus, router] } })
  await flushPromises()
  return wrapper
}

type Wrapper = Awaited<ReturnType<typeof mountView>>

async function check(wrapper: Wrapper, n: number) {
  await wrapper.find(`[data-test="check-${order(n).orderCode}"] input`).setValue(true)
}

const labelsButton = (w: Wrapper) => w.find('[data-test=labels]')

describe('OrderListView (SCR-02)', () => {
  beforeEach(() => {
    sessionStorage.clear()
    setActivePinia(createPinia())
    useAuthStore().login({
      accessToken: 'jwt',
      username: 'user01',
      warehouseCode: 'K-MD',
      managedWarehouseCodes: ['K-MD'],
    })
    vi.mocked(searchOrders).mockReset()
    vi.mocked(exportLabels).mockReset()
    vi.mocked(saveBlob).mockReset()
    vi.mocked(fetchWarehouses).mockReset().mockResolvedValue([])
    vi.restoreAllMocks()
  })

  it('mở màn: lọc mặc định theo kho đăng nhập, trang 1, 10 dòng', async () => {
    vi.mocked(searchOrders).mockResolvedValue(pageOf([order(1), order(2, 0)], 1, 128))
    const wrapper = await mountView()

    expect(searchOrders).toHaveBeenCalledWith({
      orderCode: '',
      phone: '',
      statuses: [],
      warehouseCodes: ['K-MD'],
      page: 1,
      size: 10,
    })
    expect(wrapper.find('[data-test=total]').text()).toBe('Tổng: 128 đơn')
    expect(wrapper.text()).toContain('DH-261130-00001')
    expect(wrapper.text()).toContain('30/11/2026 09:15')
    // Đơn mới chưa có kho: ô kho hiện "–" và checkbox bị khóa.
    expect(wrapper.text()).toContain('–')
    expect(
      wrapper.find(`[data-test="check-${order(2).orderCode}"] input`).attributes('disabled'),
    ).toBeDefined()
  })

  it('không có đơn: hiện "Không có đơn hàng phù hợp"', async () => {
    vi.mocked(searchOrders).mockResolvedValue(pageOf([]))
    const wrapper = await mountView()
    expect(wrapper.text()).toContain('Không có đơn hàng phù hợp')
  })

  it('SĐT có ký tự khác số → SYSS-0004 dưới field, không gọi API', async () => {
    vi.mocked(searchOrders).mockResolvedValue(pageOf([]))
    const wrapper = await mountView()
    vi.mocked(searchOrders).mockClear()

    await wrapper.find('[data-test=phone]').setValue('09a')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(searchOrders).not.toHaveBeenCalled()
    await vi.waitFor(() => expect(wrapper.text()).toContain('SYSS-0004: Chuỗi chỉ bao gồm số'))
  })

  it('Tìm kiếm: trim điều kiện, về trang 1; Xóa điều kiện: về kho đăng nhập', async () => {
    vi.mocked(searchOrders).mockResolvedValue(pageOf([]))
    const wrapper = await mountView()

    await wrapper.find('[data-test=order-code]').setValue('  dh-2611 ')
    await wrapper.find('form').trigger('submit')
    await flushPromises()
    expect(searchOrders).toHaveBeenLastCalledWith(
      expect.objectContaining({ orderCode: 'dh-2611', page: 1, warehouseCodes: ['K-MD'] }),
    )

    await wrapper.find('[data-test=reset]').trigger('click')
    await flushPromises()
    expect(searchOrders).toHaveBeenLastCalledWith(
      expect.objectContaining({ orderCode: '', warehouseCodes: ['K-MD'] }),
    )
    expect((wrapper.find('[data-test=order-code]').element as HTMLInputElement).value).toBe('')
  })

  it('response cũ về sau response mới thì bị bỏ qua', async () => {
    let resolveOld!: (res: PageResponse<OrderListItem>) => void
    vi.mocked(searchOrders)
      .mockReturnValueOnce(new Promise((resolve) => (resolveOld = resolve)))
      .mockResolvedValueOnce(pageOf([order(2)], 1, 222))
    const wrapper = await mountView()
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    resolveOld(pageOf([order(1)], 1, 111))
    await flushPromises()
    expect(wrapper.find('[data-test=total]').text()).toBe('Tổng: 222 đơn')
  })

  it('FE-06: chưa chọn đơn → nút Xuất nhãn khóa', async () => {
    vi.mocked(searchOrders).mockResolvedValue(pageOf([order(1)]))
    const wrapper = await mountView()
    expect(labelsButton(wrapper).text()).toContain('Xuất nhãn (0/10)')
    expect(labelsButton(wrapper).attributes('disabled')).toBeDefined()
  })

  it('FE-05: chọn 10 đơn → nút bật, hiện 10/10; FE-07: đơn thứ 11 bị chặn với SYSS-0010', async () => {
    const error = vi.spyOn(ElMessage, 'error')
    vi.mocked(searchOrders).mockResolvedValue(
      pageOf(Array.from({ length: 11 }, (_, i) => order(i + 1, i % 2 ? 3 : 1))),
    )
    const wrapper = await mountView()

    for (let n = 1; n <= 10; n++) await check(wrapper, n)
    expect(labelsButton(wrapper).text()).toContain('Xuất nhãn (10/10)')
    expect(labelsButton(wrapper).attributes('disabled')).toBeUndefined()

    await check(wrapper, 11)
    expect(error).toHaveBeenCalledWith('SYSS-0010: Giá trị vượt quá quy định 10 đơn hàng')
    expect(labelsButton(wrapper).text()).toContain('Xuất nhãn (10/10)')
    // Element Plus vẽ ô tick theo class is-checked (lấy từ model), không theo input gốc.
    const eleventh = wrapper.find(`[data-test="check-${order(11).orderCode}"]`)
    expect(eleventh.classes()).not.toContain('is-checked')
    expect(wrapper.find(`[data-test="check-${order(10).orderCode}"]`).classes()).toContain(
      'is-checked',
    )
  })

  it('giữ đơn đã chọn khi chuyển trang và khi mở lại màn (NV-02)', async () => {
    vi.mocked(searchOrders).mockResolvedValueOnce(pageOf([order(1)], 1, 12))
    const wrapper = await mountView()
    await check(wrapper, 1)

    vi.mocked(searchOrders).mockResolvedValueOnce(pageOf([order(11)], 2, 12))
    await wrapper.find('[data-test=pager] .btn-next').trigger('click')
    await flushPromises()
    expect(searchOrders).toHaveBeenLastCalledWith(expect.objectContaining({ page: 2 }))
    expect(labelsButton(wrapper).text()).toContain('(1/10)')

    wrapper.unmount()
    vi.mocked(searchOrders).mockResolvedValueOnce(pageOf([order(11)], 2, 12))
    const again = await mountView()
    expect(searchOrders).toHaveBeenLastCalledWith(expect.objectContaining({ page: 2 }))
    expect(labelsButton(again).text()).toContain('(1/10)')
  })

  describe('⑩ Xuất nhãn', () => {
    const labels: LabelFile = { file: new Blob(['xlsx']), fileName: 'Labels_20261229.xlsx' }

    /** Màn hình có 4 đơn, đã chọn lần lượt các đơn `picks`. */
    async function mountWithSelected(...picks: number[]) {
      vi.mocked(searchOrders).mockResolvedValue(pageOf([1, 2, 3, 4].map((n) => order(n))))
      const wrapper = await mountView()
      for (const n of picks) await check(wrapper, n)
      vi.mocked(searchOrders).mockClear()
      return wrapper
    }

    it('gửi mã theo thứ tự chọn, tải file rồi bỏ chọn', async () => {
      const success = vi.spyOn(ElMessage, 'success')
      vi.mocked(exportLabels).mockResolvedValue(labels)
      const wrapper = await mountWithSelected(3, 1)

      await labelsButton(wrapper).trigger('click')
      await flushPromises()

      expect(exportLabels).toHaveBeenCalledWith([order(3).orderCode, order(1).orderCode])
      expect(saveBlob).toHaveBeenCalledWith(labels.file, 'Labels_20261229.xlsx')
      expect(success).toHaveBeenCalledWith('Đã xuất nhãn 2 đơn')
      expect(labelsButton(wrapper).text()).toContain('(0/10)')
    })

    it('đang xuất: bấm lần nữa không gửi thêm; đơn chọn thêm lúc chờ được giữ lại', async () => {
      let finish!: (file: LabelFile) => void
      vi.mocked(exportLabels).mockReturnValue(new Promise((resolve) => (finish = resolve)))
      const wrapper = await mountWithSelected(1)

      await labelsButton(wrapper).trigger('click')
      await labelsButton(wrapper).trigger('click')
      expect(exportLabels).toHaveBeenCalledTimes(1)

      await check(wrapper, 2)
      finish(labels)
      await flushPromises()
      expect([...useOrderSearchStore().selected.keys()]).toEqual([order(2).orderCode])
      expect(labelsButton(wrapper).attributes('disabled')).toBeUndefined()
    })

    it('409: báo rõ đơn sai, chỉ bỏ chọn đơn đó, tải lại danh sách, không tải file', async () => {
      const alert = vi.spyOn(ElMessageBox, 'alert').mockResolvedValue({} as MessageBoxData)
      vi.mocked(exportLabels).mockRejectedValue(
        httpError(409, {
          code: 'SYSS-0014',
          message: 'Đơn hàng không ở trạng thái cho phép xuất nhãn',
          errors: [{ field: 'orderCodes[1]', code: 'SYSS-0014', message: '' }],
        }),
      )
      const wrapper = await mountWithSelected(4, 2, 1)

      await labelsButton(wrapper).trigger('click')
      await flushPromises()

      const [text, title] = alert.mock.calls[0]!
      expect(title).toBe('SYSS-0014: Đơn hàng không ở trạng thái cho phép xuất nhãn')
      expect(text).toContain(order(2).orderCode)
      expect(text).not.toContain(order(4).orderCode)
      expect([...useOrderSearchStore().selected.keys()]).toEqual([
        order(4).orderCode,
        order(1).orderCode,
      ])
      expect(searchOrders).toHaveBeenCalledTimes(1)
      expect(saveBlob).not.toHaveBeenCalled()
    })

    it.each([
      [
        'lỗi cả danh sách',
        httpError(400, {
          code: 'SYSS-0002',
          message: 'Thất bại',
          errors: [
            {
              field: 'orderCodes',
              code: 'SYSS-0010',
              message: 'Giá trị vượt quá quy định 10 đơn hàng',
            },
          ],
        }),
        'SYSS-0010: Giá trị vượt quá quy định 10 đơn hàng',
      ],
      ['lỗi hệ thống', httpError(500, '<html>'), 'SYSS-0002: Thất bại'],
    ])('%s → toast, giữ nguyên đơn đã chọn để thử lại', async (_, failure, message) => {
      const error = vi.spyOn(ElMessage, 'error')
      vi.mocked(exportLabels).mockRejectedValue(failure)
      const wrapper = await mountWithSelected(1, 2)

      await labelsButton(wrapper).trigger('click')
      await flushPromises()

      expect(error).toHaveBeenCalledWith(message)
      expect(labelsButton(wrapper).text()).toContain('(2/10)')
      expect(labelsButton(wrapper).attributes('disabled')).toBeUndefined()
    })

    it('đơn đã chọn mà vừa được giao xong: tải lại danh sách thì tự bỏ chọn', async () => {
      const wrapper = await mountWithSelected(1, 2)
      vi.mocked(searchOrders).mockResolvedValue(pageOf([order(1, 2), order(2)]))

      await wrapper.find('form').trigger('submit')
      await flushPromises()

      expect([...useOrderSearchStore().selected.keys()]).toEqual([order(2).orderCode])
    })
  })

  it('lỗi hệ thống khi tải danh sách → toast SYSS-0002', async () => {
    const error = vi.spyOn(ElMessage, 'error')
    vi.mocked(searchOrders).mockRejectedValue(new Error('boom'))
    await mountView()
    expect(error).toHaveBeenCalledWith('SYSS-0002: Thất bại')
  })

  it('quay lại màn khi trang đã lưu không còn đơn: tự về trang cuối còn đơn', async () => {
    // Lúc rời màn đang ở trang 2 (11 đơn); trong lúc đó 1 đơn đổi trạng thái nên chỉ còn 10.
    vi.mocked(searchOrders).mockImplementation(async (p) =>
      p.page === 1 ? pageOf([order(1)], 1, 10) : pageOf([], p.page, 10),
    )
    const store = useOrderSearchStore()
    store.ensureDefaults('jwt', 'K-MD')
    store.page = 2

    const wrapper = await mountView()

    expect(store.page).toBe(1)
    expect(wrapper.text()).toContain(order(1).orderCode)
  })
})
