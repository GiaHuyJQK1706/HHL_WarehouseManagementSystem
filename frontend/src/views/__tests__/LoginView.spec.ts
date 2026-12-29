import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'

import router from '@/router'
import { useAuthStore } from '@/stores/auth'
import { login } from '@/api/auth'
import LoginView from '../LoginView.vue'

vi.mock('@/api/auth', () => ({ login: vi.fn<typeof login>() }))

const okResponse = {
  accessToken: 'jwt',
  tokenType: 'Bearer' as const,
  expiresIn: 28800,
  user: { username: 'user01', fullName: 'Nhân viên kho 01' },
  warehouse: { code: 'K-MD', name: 'Kho Miếu Đầm' },
  managedWarehouseCodes: ['K-LH', 'K-MD'],
}

async function mountAt(path: string) {
  await router.push(path)
  const wrapper = mount(LoginView, { global: { plugins: [ElementPlus, router] } })
  return wrapper
}

async function fill(wrapper: Awaited<ReturnType<typeof mountAt>>, wh: string) {
  await wrapper.find('[data-test=username]').setValue(' user01 ')
  await wrapper.find('[data-test=password]').setValue('User@123')
  await wrapper.find('[data-test=warehouse]').setValue(wh)
  await wrapper.find('form').trigger('submit')
  await flushPromises()
}

describe('LoginView (SCR-01)', () => {
  beforeEach(() => {
    sessionStorage.clear()
    setActivePinia(createPinia())
    vi.mocked(login).mockReset()
  })

  it('mở trang là focus ngay ô Tên tài khoản', async () => {
    await router.push('/login')
    const wrapper = mount(LoginView, {
      global: { plugins: [ElementPlus, router] },
      attachTo: document.body,
    })
    expect(document.activeElement).toBe(wrapper.find('[data-test=username]').element)
    wrapper.unmount()
  })

  it('đăng nhập thành công: mã kho chữ hoa, lưu phiên, mở trang redirect', async () => {
    vi.mocked(login).mockResolvedValue(okResponse)
    const wrapper = await mountAt('/login?redirect=/reports')

    await fill(wrapper, 'k-md')

    expect(login).toHaveBeenCalledWith({
      username: 'user01',
      password: 'User@123',
      warehouseCode: 'K-MD',
    })
    expect(useAuthStore().session?.warehouseName).toBe('Kho Miếu Đầm')
    expect(sessionStorage.getItem('wms.auth')).toContain('jwt')
    // Trang đích nạp lười (dynamic import) nên chờ điều hướng xong.
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/reports'))
  })

  it('sai thông tin: hiện message BE trả về, không lưu phiên', async () => {
    const config = { headers: new AxiosHeaders() }
    const response = {
      status: 401,
      data: { code: 'SYSS-2001', message: 'Thông tin đăng nhập chưa chính xác', data: null },
      statusText: '',
      headers: {},
      config,
    } as AxiosResponse
    vi.mocked(login).mockRejectedValue(new AxiosError('401', 'ERR', config, null, response))
    const wrapper = await mountAt('/login')

    await fill(wrapper, 'K-YL')

    expect(wrapper.find('[data-test=login-error]').text()).toContain(
      'SYSS-2001: Thông tin đăng nhập chưa chính xác',
    )
    expect(useAuthStore().isAuthenticated).toBe(false)
  })

  it('bỏ trống thì báo SYSS-0011, không gọi API', async () => {
    const wrapper = await mountAt('/login')

    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(login).not.toHaveBeenCalled()
    // el-form-item hiện lỗi sau debounce 100ms.
    await vi.waitFor(() =>
      expect(wrapper.findAll('.el-form-item__error').map((e) => e.text())).toEqual([
        'SYSS-0011: Thông tin bắt buộc nhập',
        'SYSS-0011: Thông tin bắt buộc nhập',
        'SYSS-0011: Thông tin bắt buộc nhập',
      ]),
    )
  })

  it('mất mạng / 5xx: hiện toast SYSS-0002, không hiện alert', async () => {
    vi.mocked(login).mockRejectedValue(new AxiosError('Network Error', 'ERR_NETWORK'))
    const wrapper = await mountAt('/login')

    await fill(wrapper, 'K-MD')

    expect(wrapper.find('[data-test=login-error]').exists()).toBe(false)
    await vi.waitFor(() =>
      expect(document.body.textContent).toContain('SYSS-0002: Không kết nối được máy chủ'),
    )
  })
})
