import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElDialog, ElMessage } from 'element-plus'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'

import { runDispatch } from '@/api/dispatch'
import type { DispatchResult } from '@/api/types'
import DispatchDialog from '../DispatchDialog.vue'

vi.mock('@/api/dispatch', () => ({ runDispatch: vi.fn<typeof runDispatch>() }))

function resultOf(totalCount: number, assignedCount: number): DispatchResult {
  return {
    batchLogId: 152,
    totalCount,
    assignedCount,
    skippedCount: totalCount - assignedCount,
    startedAt: '2026-11-30T16:50:00+07:00',
    finishedAt: '2026-11-30T16:50:01+07:00',
  }
}

function httpError(status: number, message: string): AxiosError {
  return new AxiosError(String(status), undefined, undefined, undefined, {
    status,
    data: { code: 'SYSS-0002', message, data: null },
    headers: {},
    config: { headers: new AxiosHeaders() },
    statusText: '',
  } as AxiosResponse)
}

async function mountDialog() {
  const wrapper = mount(DispatchDialog, {
    props: {
      modelValue: true,
      'onUpdate:modelValue': (v: boolean) => wrapper.setProps({ modelValue: v }),
    },
    // Bỏ hiệu ứng để sự kiện closed chạy ngay.
    global: { plugins: [ElementPlus], stubs: { transition: false } },
  })
  await flushPromises()
  return wrapper
}

type Wrapper = Awaited<ReturnType<typeof mountDialog>>

async function click(wrapper: Wrapper, name: string) {
  await wrapper.find(`[data-test=dispatch-${name}]`).trigger('click')
  await flushPromises()
}

const resultText = (w: Wrapper) => w.find('[data-test=dispatch-result]').text()
const waitClosed = (w: Wrapper) =>
  vi.waitFor(() => expect(w.findComponent(ElDialog).emitted('closed')).toBeTruthy())

enableAutoUnmount(afterEach)

describe('DispatchDialog (DLG-01)', () => {
  beforeEach(() => {
    vi.mocked(runDispatch).mockReset()
    vi.restoreAllMocks()
  })

  it('Hủy: đóng, không gọi API, không báo danh sách tìm lại', async () => {
    const wrapper = await mountDialog()
    await click(wrapper, 'cancel')
    await waitClosed(wrapper)
    expect(runDispatch).not.toHaveBeenCalled()
    expect(wrapper.emitted('dispatched')).toBeUndefined()
  })

  it('xếp được một phần: hiện X/Y đơn và số đơn chưa có kho; đóng thì báo danh sách', async () => {
    vi.mocked(runDispatch).mockResolvedValue(resultOf(100, 87))
    const wrapper = await mountDialog()
    await click(wrapper, 'run')

    expect(resultText(wrapper)).toContain('SYSS-0001: Đã xếp kho 87/100 đơn.')
    expect(resultText(wrapper)).toContain('13 đơn chưa có kho trống, giữ trạng thái Đơn hàng mới.')
    expect(wrapper.emitted('dispatched')).toBeUndefined()
    await click(wrapper, 'close')
    await vi.waitFor(() => expect(wrapper.emitted('dispatched')).toHaveLength(1))
  })

  it('xếp hết: không hiện dòng "chưa có kho trống"', async () => {
    vi.mocked(runDispatch).mockResolvedValue(resultOf(5, 5))
    const wrapper = await mountDialog()
    await click(wrapper, 'run')
    expect(resultText(wrapper)).toContain('Đã xếp kho 5/5 đơn.')
    expect(resultText(wrapper)).not.toContain('chưa có kho trống')
  })

  it('không có đơn mới', async () => {
    vi.mocked(runDispatch).mockResolvedValue(resultOf(0, 0))
    const wrapper = await mountDialog()
    await click(wrapper, 'run')
    expect(resultText(wrapper)).toContain('Không có đơn hàng mới cần điều phối')
  })

  it('409: báo lượt khác đang chạy ngay trong dialog', async () => {
    const message = 'Đang có lượt điều phối khác chạy, vui lòng thử lại sau.'
    vi.mocked(runDispatch).mockRejectedValue(httpError(409, message))
    const wrapper = await mountDialog()
    await click(wrapper, 'run')
    expect(resultText(wrapper)).toContain(`SYSS-0002: ${message}`)
  })

  it('5xx: toast SYSS-0002, đóng dialog và danh sách tìm lại', async () => {
    const toast = vi.spyOn(ElMessage, 'error')
    vi.mocked(runDispatch).mockRejectedValue(httpError(500, 'Thất bại'))
    const wrapper = await mountDialog()
    await click(wrapper, 'run')
    expect(toast).toHaveBeenCalledWith('SYSS-0002: Thất bại')
    await vi.waitFor(() => expect(wrapper.emitted('dispatched')).toHaveLength(1))
  })

  it('NV-05: đang chạy thì khóa nút Hủy và không cho đóng', async () => {
    let finish!: (r: DispatchResult) => void
    vi.mocked(runDispatch).mockReturnValue(new Promise((resolve) => (finish = resolve)))
    const wrapper = await mountDialog()
    await click(wrapper, 'run')

    expect(wrapper.find('[data-test=dispatch-cancel]').attributes('disabled')).toBeDefined()
    await wrapper.find('.el-dialog__headerbtn').trigger('click')
    await click(wrapper, 'run')
    expect(wrapper.props('modelValue')).toBe(true)
    expect(runDispatch).toHaveBeenCalledTimes(1)

    finish(resultOf(1, 1))
    await flushPromises()
    expect(resultText(wrapper)).toContain('Đã xếp kho 1/1 đơn.')
  })
})
