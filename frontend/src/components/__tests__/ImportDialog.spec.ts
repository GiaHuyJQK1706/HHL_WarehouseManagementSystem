import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElDialog } from 'element-plus'

import { downloadImportTemplate, importOrders } from '@/api/imports'
import { saveBlob } from '@/utils/download'
import ImportDialog from '../ImportDialog.vue'

vi.mock('@/api/imports', () => ({
  TEMPLATE_NAME: 'INB_ImportData.xlsx',
  downloadImportTemplate: vi.fn<typeof downloadImportTemplate>(),
  importOrders: vi.fn<typeof importOrders>(),
}))
vi.mock('@/utils/download', () => ({ saveBlob: vi.fn<typeof saveBlob>() }))

const saved = {
  kind: 'saved' as const,
  result: { totalRows: 250, createdCount: 250, firstOrderCode: 'a', lastOrderCode: 'b' },
}

async function mountDialog() {
  const wrapper = mount(ImportDialog, {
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

async function select(wrapper: Wrapper, file: File) {
  const input = wrapper.find('input[type=file]')
  Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
  await input.trigger('change')
  await flushPromises()
}

async function submit(wrapper: Wrapper) {
  await wrapper.find('[data-test=submit]').trigger('click')
  await flushPromises()
}

const submitDisabled = (w: Wrapper) =>
  w.find('[data-test=submit]').attributes('disabled') !== undefined

enableAutoUnmount(afterEach)

describe('ImportDialog (POP-01)', () => {
  beforeEach(() => {
    vi.mocked(importOrders).mockReset()
    vi.mocked(saveBlob).mockReset()
  })

  it('tải file mẫu', async () => {
    const blob = new Blob(['x'])
    vi.mocked(downloadImportTemplate).mockResolvedValue(blob)
    const wrapper = await mountDialog()
    await wrapper.find('[data-test=template]').trigger('click')
    await flushPromises()
    expect(saveBlob).toHaveBeenCalledWith(blob, 'INB_ImportData.xlsx')
  })

  it('nút Import chỉ bật khi đã chọn file; hiện tên + dung lượng; xóa được', async () => {
    const wrapper = await mountDialog()
    expect(submitDisabled(wrapper)).toBe(true)

    await select(wrapper, new File([new Uint8Array(48 * 1024)], 'don_hang.xlsx'))
    expect(wrapper.find('[data-test=file]').text()).toContain('don_hang.xlsx · 48 KB')
    expect(submitDisabled(wrapper)).toBe(false)

    await wrapper.find('[data-test=remove]').trigger('click')
    expect(submitDisabled(wrapper)).toBe(true)
  })

  it.each([
    ['sai đuôi', new File(['x'], 'a.csv'), 'SYSS-0012: File không đúng định dạng/mẫu'],
    [
      'quá 5 MB',
      new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'a.xlsx'),
      'SYSS-0010: Giá trị vượt quá quy định 5 MB',
    ],
  ])('%s: báo lỗi ngay, không nhận file', async (_name, file, message) => {
    const wrapper = await mountDialog()
    await select(wrapper, file)
    expect(wrapper.find('[data-test=result]').text()).toContain(message)
    expect(submitDisabled(wrapper)).toBe(true)
  })

  it('thành công: hiện số đơn, khóa nút Import, đóng popup thì báo màn danh sách', async () => {
    vi.mocked(importOrders).mockResolvedValue(saved)
    const wrapper = await mountDialog()
    await select(wrapper, new File(['x'], 'a.xlsx'))
    await submit(wrapper)

    expect(wrapper.find('[data-test=result]').text()).toContain(
      'SYSS-0001: Import thành công 250 đơn hàng',
    )
    expect(submitDisabled(wrapper)).toBe(true) // không import trùng cùng 1 file
    expect(wrapper.emitted('imported')).toBeUndefined()

    await wrapper.find('[data-test=close]').trigger('click')
    await vi.waitFor(() => expect(wrapper.emitted('imported')).toHaveLength(1))
  })

  it('có dòng lỗi: tự tải file lỗi, báo x/y dòng; đóng popup không tải lại danh sách', async () => {
    const blob = new Blob(['x'])
    vi.mocked(importOrders).mockResolvedValue({
      kind: 'rejected',
      file: blob,
      fileName: 'INB_ImportError_20261130.xlsx',
      totalRows: 250,
      errorRows: 3,
    })
    const wrapper = await mountDialog()
    await select(wrapper, new File(['x'], 'a.xlsx'))
    await submit(wrapper)

    expect(saveBlob).toHaveBeenCalledWith(blob, 'INB_ImportError_20261130.xlsx')
    const text = wrapper.find('[data-test=result]').text()
    expect(text).toContain('SYSS-0002: File có 3/250 dòng lỗi. Không đơn nào được lưu.')
    expect(text).toContain('Đã tải về INB_ImportError_20261130.xlsx (cột "Thông tin lỗi").')

    await wrapper.find('[data-test=close]').trigger('click')
    await vi.waitFor(() => expect(wrapper.findComponent(ElDialog).emitted('closed')).toBeTruthy())
    expect(wrapper.emitted('imported')).toBeUndefined()
  })
})
