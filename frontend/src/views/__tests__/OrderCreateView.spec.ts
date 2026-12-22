import { defineComponent, h } from 'vue'
import { RouterView } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus, { ElMessage, ElMessageBox } from 'element-plus'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'

import router from '@/router'
import { fetchWarehouses } from '@/api/masterData'
import { createOrder, searchOrders } from '@/api/orders'
import type { FieldErrorItem } from '@/api/types'
import { useAuthStore } from '@/stores/auth'
import { useOrderSearchStore } from '@/stores/orderSearch'

// Sau khi lưu/hủy, app chuyển sang SCR-02 thật nên mock luôn API của màn đó.
vi.mock('@/api/orders', () => ({
  createOrder: vi.fn<typeof createOrder>(),
  searchOrders: vi.fn<typeof searchOrders>().mockResolvedValue({
    items: [],
    page: 1,
    size: 10,
    totalItems: 0,
    totalPages: 0,
  }),
}))
vi.mock('@/api/masterData', () => ({
  fetchWarehouses: vi.fn<typeof fetchWarehouses>().mockResolvedValue([]),
}))

const SUPPLIER = {
  name: ' Cty May Hà Nội ',
  address: '12 Láng Hạ, Đống Đa',
  phone: '0912345678',
  email: 'lienhe@mayhn.vn',
  latitude: '21.0133',
  longitude: '105.8133',
}
const RECEIVER = { ...SUPPLIER, name: 'Nguyễn Văn An', email: '', latitude: '-90.000000000000000' }

/**
 * Gắn qua RouterView như app thật (không mount thẳng view): guard `onBeforeRouteLeave` của NV-07
 * chỉ được đăng ký khi component là view của 1 route đang khớp.
 */
const Root = defineComponent({ render: () => h(RouterView) })

async function mountView() {
  await router.push('/orders/new')
  const wrapper = mount(Root, { global: { plugins: [ElementPlus, router] } })
  // View nạp lười (dynamic import): chờ form hiện ra.
  await vi.waitFor(() => expect(wrapper.find('[data-test=save]').exists()).toBe(true))
  return wrapper
}

type Wrapper = Awaited<ReturnType<typeof mountView>>

async function fill(wrapper: Wrapper, side: 'supplier' | 'receiver', values: typeof SUPPLIER) {
  for (const [field, value] of Object.entries(values)) {
    await wrapper.find(`[data-test=${side}-${field}]`).setValue(value)
  }
}

async function submit(wrapper: Wrapper) {
  await wrapper.find('form').trigger('submit')
  await flushPromises()
}

function axios400(code: string, message: string, errors?: FieldErrorItem[]) {
  const response = {
    status: 400,
    data: { code, message, data: null, errors },
    headers: {},
    config: { headers: new AxiosHeaders() },
    statusText: '',
  } as AxiosResponse
  return new AxiosError('400', 'ERR_BAD_REQUEST', undefined, undefined, response)
}

// Router dùng chung giữa các test: view của test trước còn gắn thì guard NV-07 của nó chặn điều hướng.
enableAutoUnmount(afterEach)

describe('OrderCreateView (SCR-03)', () => {
  beforeEach(() => {
    sessionStorage.clear()
    setActivePinia(createPinia())
    useAuthStore().login({
      accessToken: 'jwt',
      username: 'user01',
      warehouseCode: 'K-MD',
      managedWarehouseCodes: ['K-MD'],
    })
    vi.mocked(createOrder).mockReset()
    vi.restoreAllMocks()
  })

  it('form trống: báo SYSS-0011 ở mọi ô bắt buộc, không gọi API', async () => {
    const wrapper = await mountView()
    await submit(wrapper)

    expect(createOrder).not.toHaveBeenCalled()
    await vi.waitFor(() =>
      // 5 ô bắt buộc × 2 bên; email không bắt buộc.
      expect(wrapper.text().match(/SYSS-0011: Thông tin bắt buộc nhập/g)).toHaveLength(10),
    )
  })

  it('rời ô có lỗi thì báo ngay dưới ô đó', async () => {
    const wrapper = await mountView()
    const phone = wrapper.find('[data-test=supplier-phone]')
    await phone.setValue('09123a5678')
    await phone.trigger('blur')
    await vi.waitFor(() => expect(wrapper.text()).toContain('SYSS-0004: Chuỗi chỉ bao gồm số'))
  })

  it('lưu thành công: gửi bản đã trim, toast mã đơn, về danh sách trang 1', async () => {
    const success = vi.spyOn(ElMessage, 'success')
    vi.mocked(createOrder).mockResolvedValue({
      orderCode: 'DH-261130-00012',
      createdAt: '2026-11-30T15:02:41+07:00',
      status: 0,
      statusName: 'Đơn hàng mới',
    })
    useOrderSearchStore().page = 3
    const wrapper = await mountView()
    await fill(wrapper, 'supplier', SUPPLIER)
    await fill(wrapper, 'receiver', RECEIVER)
    await submit(wrapper)

    expect(createOrder).toHaveBeenCalledWith({
      supplier: { ...SUPPLIER, name: 'Cty May Hà Nội' },
      receiver: { ...RECEIVER, email: null },
    })
    expect(success).toHaveBeenCalledWith('SYSS-0001: Tạo đơn DH-261130-00012 thành công')
    expect(useOrderSearchStore().page).toBe(1)
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/orders'))
  })

  it('lỗi field từ BE hiện dưới đúng ô của đúng bên', async () => {
    vi.mocked(createOrder).mockRejectedValue(
      axios400('SYSS-0002', 'Thất bại', [
        { field: 'receiver.email', code: 'SYSS-0005', message: 'Thông tin không đúng định dạng' },
      ]),
    )
    const wrapper = await mountView()
    await fill(wrapper, 'supplier', SUPPLIER)
    await fill(wrapper, 'receiver', RECEIVER)
    await submit(wrapper)

    await vi.waitFor(() =>
      expect(wrapper.text()).toContain('SYSS-0005: Thông tin không đúng định dạng'),
    )
    expect(wrapper.find('[data-test=alert]').exists()).toBe(false)
  })

  it('vượt 99.999 đơn/ngày: hiện alert SYSS-0010, ở lại trang', async () => {
    vi.mocked(createOrder).mockRejectedValue(
      axios400('SYSS-0010', 'Giá trị vượt quá quy định 99999 đơn hàng/ngày'),
    )
    const wrapper = await mountView()
    await fill(wrapper, 'supplier', SUPPLIER)
    await fill(wrapper, 'receiver', RECEIVER)
    await submit(wrapper)

    expect(wrapper.find('[data-test=alert]').text()).toContain(
      'SYSS-0010: Giá trị vượt quá quy định 99999 đơn hàng/ngày',
    )
    expect(router.currentRoute.value.path).toBe('/orders/new')
  })

  it('phiên hết hạn (401) khi đang nhập dở: về /login luôn, không hỏi', async () => {
    const confirm = vi.spyOn(ElMessageBox, 'confirm')
    const wrapper = await mountView()
    await wrapper.find('[data-test=supplier-name]').setValue('Cty')

    useAuthStore().logout()
    await router.push('/login')
    expect(router.currentRoute.value.path).toBe('/login')
    expect(confirm).not.toHaveBeenCalled()
  })

  it('NV-07: Hủy khi chưa nhập gì thì về danh sách luôn', async () => {
    const confirm = vi.spyOn(ElMessageBox, 'confirm')
    const wrapper = await mountView()
    await wrapper.find('[data-test=cancel]').trigger('click')
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/orders'))
    expect(confirm).not.toHaveBeenCalled()
  })

  it('NV-07: đã nhập mà Hủy thì hỏi; chọn "Không" thì ở lại, "Đồng ý" thì về danh sách', async () => {
    const confirm = vi.spyOn(ElMessageBox, 'confirm').mockRejectedValueOnce('cancel')
    const wrapper = await mountView()
    await wrapper.find('[data-test=supplier-name]').setValue('Cty')

    await wrapper.find('[data-test=cancel]').trigger('click')
    await flushPromises()
    expect(confirm).toHaveBeenCalledWith(
      'Dữ liệu đã nhập sẽ mất',
      'Hủy tạo đơn?',
      expect.anything(),
    )
    expect(router.currentRoute.value.path).toBe('/orders/new')

    confirm.mockResolvedValueOnce('confirm' as never)
    await wrapper.find('[data-test=cancel]').trigger('click')
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/orders'))
  })
})
