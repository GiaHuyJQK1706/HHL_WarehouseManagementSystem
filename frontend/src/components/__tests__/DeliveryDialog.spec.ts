import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElMessage, ElMessageBox, ElRadioGroup, ElSelect } from 'element-plus'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'

import { fetchFailReasons } from '@/api/masterData'
import { confirmDelivery } from '@/api/orders'
import type { DeliveryResponse, FieldErrorItem } from '@/api/types'
import DeliveryDialog from '../DeliveryDialog.vue'

vi.mock('@/api/orders', () => ({ confirmDelivery: vi.fn<typeof confirmDelivery>() }))
vi.mock('@/api/masterData', () => ({ fetchFailReasons: vi.fn<typeof fetchFailReasons>() }))

const CODE = 'DH-261129-00041'
const REQUIRED = 'SYSS-0011: Thông tin bắt buộc nhập'
const RESPONSE: DeliveryResponse = {
  orderCode: CODE,
  status: 3,
  statusName: 'Giao thất bại',
  deliveredAt: '2026-11-30T16:45:12+07:00',
  failCount: 3,
}

function httpError(status: number, code: string, message: string, errors: FieldErrorItem[] = []) {
  return new AxiosError(String(status), undefined, undefined, undefined, {
    status,
    data: { code, message, data: null, errors },
    headers: {},
    config: { headers: new AxiosHeaders() },
    statusText: '',
  } as AxiosResponse)
}

async function mountDialog() {
  const wrapper = mount(DeliveryDialog, {
    props: {
      orderCode: CODE,
      modelValue: true,
      'onUpdate:modelValue': (v: boolean) => wrapper.setProps({ modelValue: v }),
    },
    global: { plugins: [ElementPlus], stubs: { transition: false } },
  })
  await flushPromises()
  return wrapper
}

type Wrapper = Awaited<ReturnType<typeof mountDialog>>

/** Chọn ② như người dùng bấm radio. */
async function pickResult(w: Wrapper, result: 'SUCCESS' | 'FAILED') {
  await w.findComponent(ElRadioGroup).find(`input[value=${result}]`).setValue()
  await flushPromises()
}

async function pickReason(w: Wrapper, code: string) {
  w.findComponent(ElSelect).vm.$emit('update:modelValue', code)
  await flushPromises()
}

async function submit(w: Wrapper) {
  await w.find('[data-test=delivery-submit]').trigger('click')
  await flushPromises()
}

/** el-form-item hiện lỗi trễ khoảng 100 ms (debounce của Element Plus). */
const expectFieldError = (w: Wrapper, message: string) =>
  vi.waitFor(() => expect(w.find('.el-form-item__error').text()).toBe(message))

/** Trả lời hộp ⑥. */
function answer(ok: boolean) {
  const confirm = vi.spyOn(ElMessageBox, 'confirm')
  return ok ? confirm.mockResolvedValue('confirm' as never) : confirm.mockRejectedValue('cancel')
}

/** Nút "Đồng ý" của hộp ⑥ thật; hộp được gắn thẳng vào body, ngoài wrapper. */
const agreeButton = () =>
  [...document.querySelectorAll<HTMLElement>('.el-message-box .el-button--primary')].at(-1)!

enableAutoUnmount(afterEach)

describe('DeliveryDialog (POP-02)', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    vi.mocked(confirmDelivery).mockReset().mockResolvedValue(RESPONSE)
    vi.mocked(fetchFailReasons)
      .mockReset()
      .mockResolvedValue([
        { code: 'LD1', description: 'Khách hàng vắng, hẹn giao sau' },
        { code: 'LD2', description: 'Không liên lạc được' },
      ])
  })
  afterEach(() => vi.useRealTimers())

  it('① đồng hồ chạy theo giây, theo giờ Việt Nam', async () => {
    vi.useFakeTimers({ now: new Date('2026-11-30T09:45:10Z') })
    const wrapper = await mountDialog()
    const now = () => wrapper.find('[data-test=delivery-now]').text()
    expect(now()).toBe('30/11/2026 16:45:10')

    await vi.advanceTimersByTimeAsync(2000)
    expect(now()).toBe('30/11/2026 16:45:12')

    await wrapper.setProps({ modelValue: false })
    await vi.advanceTimersByTimeAsync(5000)
    expect(now()).toBe('30/11/2026 16:45:12') // đóng popup thì đồng hồ dừng
  })

  it('chưa chọn kết quả: SYSS-0011, không hỏi, không gọi API', async () => {
    const confirm = answer(true)
    const wrapper = await mountDialog()
    await submit(wrapper)
    await expectFieldError(wrapper, REQUIRED)
    expect(confirm).not.toHaveBeenCalled()
    expect(confirmDelivery).not.toHaveBeenCalled()
  })

  it('NV-06: lý do chỉ hiện khi chọn Thất bại và là bắt buộc', async () => {
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'SUCCESS')
    expect(wrapper.find('[data-test=delivery-reason]').exists()).toBe(false)

    await pickResult(wrapper, 'FAILED')
    expect(wrapper.find('[data-test=delivery-reason]').exists()).toBe(true)
    await submit(wrapper)
    await expectFieldError(wrapper, REQUIRED)
    expect(confirmDelivery).not.toHaveBeenCalled()
  })

  it('thất bại: hỏi lại, gửi kèm lý do, báo thành công, đóng và báo tải lại', async () => {
    const confirm = answer(true)
    const toast = vi.spyOn(ElMessage, 'success')
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'FAILED')
    await pickReason(wrapper, 'LD1')
    await submit(wrapper)

    expect(confirm.mock.calls[0]![0]).toBe('Xác nhận giao hàng thất bại?')
    expect(confirmDelivery).toHaveBeenCalledWith(CODE, { result: 'FAILED', failReasonCode: 'LD1' })
    expect(toast).toHaveBeenCalledWith('SYSS-0001: Đã xác nhận giao hàng thất bại')
    expect(wrapper.props('modelValue')).toBe(false)
    expect(wrapper.emitted('changed')).toHaveLength(1)
  })

  it('đổi từ Thất bại sang Thành công: bỏ lý do đã chọn', async () => {
    const confirm = answer(true)
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'FAILED')
    await pickReason(wrapper, 'LD1')
    await pickResult(wrapper, 'SUCCESS')
    await submit(wrapper)

    expect(confirm.mock.calls[0]![0]).toBe('Xác nhận giao hàng thành công?')
    expect(confirmDelivery).toHaveBeenCalledWith(CODE, { result: 'SUCCESS', failReasonCode: null })
  })

  it('hộp hỏi chọn "Không": không gửi, popup vẫn mở và giữ lựa chọn', async () => {
    answer(false)
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'FAILED')
    await pickReason(wrapper, 'LD2')
    await submit(wrapper)
    expect(confirmDelivery).not.toHaveBeenCalled()
    expect(wrapper.props('modelValue')).toBe(true)
    expect(wrapper.findComponent(ElSelect).props('modelValue')).toBe('LD2')
  })

  // SYSS-1101: người khác vừa cập nhật. Mất mạng: BE có thể đã ghi, không được để gửi lại.
  it.each([
    [
      httpError(409, 'SYSS-1101', 'Đơn hàng không ở trạng thái xác nhận'),
      'SYSS-1101: Đơn hàng không ở trạng thái xác nhận',
    ],
    [
      httpError(404, 'SYSS-1100', 'Đơn hàng không tồn tại trong hệ thống'),
      'SYSS-1100: Đơn hàng không tồn tại trong hệ thống',
    ],
    [httpError(500, 'SYSS-0002', 'Thất bại'), 'SYSS-0002: Thất bại'],
    [new AxiosError('Network Error'), 'SYSS-0002: Không kết nối được máy chủ, vui lòng thử lại'],
  ])('lỗi %s: báo lỗi, đóng popup và tải lại đơn', async (error, message) => {
    answer(true)
    const toast = vi.spyOn(ElMessage, 'error')
    vi.mocked(confirmDelivery).mockRejectedValue(error)
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'SUCCESS')
    await submit(wrapper)
    expect(toast).toHaveBeenCalledWith(message)
    expect(wrapper.props('modelValue')).toBe(false)
    expect(wrapper.emitted('changed')).toHaveLength(1)
  })

  it('400: lỗi của BE hiện dưới đúng field, popup vẫn mở', async () => {
    answer(true)
    vi.mocked(confirmDelivery).mockRejectedValue(
      httpError(400, 'SYSS-0002', 'Thất bại', [
        { field: 'failReasonCode', code: 'SYSS-0005', message: 'Thông tin không đúng định dạng' },
      ]),
    )
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'FAILED')
    await pickReason(wrapper, 'LD1')
    await submit(wrapper)
    await expectFieldError(wrapper, 'SYSS-0005: Thông tin không đúng định dạng')
    expect(wrapper.props('modelValue')).toBe(true)
    expect(wrapper.emitted('changed')).toBeUndefined()
  })

  it('C-08: đang gửi thì khóa nút, không cho đóng, bấm thêm không gửi lần 2', async () => {
    answer(true)
    let finish!: (r: DeliveryResponse) => void
    vi.mocked(confirmDelivery).mockReturnValue(new Promise((resolve) => (finish = resolve)))
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'SUCCESS')
    await submit(wrapper)

    expect(wrapper.find('[data-test=delivery-cancel]').attributes('disabled')).toBeDefined()
    await wrapper.find('.el-dialog__headerbtn').trigger('click')
    await submit(wrapper)
    expect(wrapper.props('modelValue')).toBe(true)
    expect(confirmDelivery).toHaveBeenCalledTimes(1)

    finish(RESPONSE)
    await flushPromises()
    expect(wrapper.props('modelValue')).toBe(false)
  })

  it('Hủy rồi mở lại: form trống, không gọi API, không báo tải lại', async () => {
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'FAILED')
    await wrapper.find('[data-test=delivery-cancel]').trigger('click')
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    expect(wrapper.findComponent(ElRadioGroup).props('modelValue')).toBe('')
    expect(confirmDelivery).not.toHaveBeenCalled()
    expect(wrapper.emitted('changed')).toBeUndefined()
  })

  it('không tải được lý do: báo lỗi, chọn Thất bại thì tải lại', async () => {
    const toast = vi.spyOn(ElMessage, 'error')
    vi.mocked(fetchFailReasons).mockRejectedValueOnce(httpError(500, 'SYSS-0002', 'Thất bại'))
    const wrapper = await mountDialog()
    expect(toast).toHaveBeenCalledWith('SYSS-0002: Thất bại')

    await pickResult(wrapper, 'FAILED')
    expect(fetchFailReasons).toHaveBeenCalledTimes(2)
  })

  it('bấm đúp nút Xác nhận: lần bấm thứ hai rơi vào "Đồng ý" không được gửi luôn', async () => {
    vi.useFakeTimers()
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'SUCCESS')
    await submit(wrapper)
    const agree = agreeButton()
    agree.click()
    await vi.advanceTimersByTimeAsync(499)
    expect(confirmDelivery).not.toHaveBeenCalled()

    await vi.advanceTimersByTimeAsync(1)
    agree.click()
    await vi.advanceTimersByTimeAsync(100)
    expect(confirmDelivery).toHaveBeenCalledTimes(1)
  })

  it('rời trang khi hộp hỏi đang mở: hộp hỏi đóng theo, không gửi được nữa', async () => {
    vi.useFakeTimers()
    const wrapper = await mountDialog()
    await pickResult(wrapper, 'SUCCESS')
    await submit(wrapper)
    const agree = agreeButton()

    wrapper.unmount()
    await vi.advanceTimersByTimeAsync(1000)
    agree.click()
    await vi.advanceTimersByTimeAsync(1000)
    expect(confirmDelivery).not.toHaveBeenCalled()
  })
})
