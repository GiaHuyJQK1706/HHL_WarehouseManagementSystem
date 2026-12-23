import { beforeEach, describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ElementPlus from 'element-plus'

import router from '@/router'
import { useAuthStore } from '@/stores/auth'
import AppLayout from '../AppLayout.vue'

async function mountLayout() {
  await router.push('/khong-co-trang')
  return mount(AppLayout, { global: { plugins: [ElementPlus, router] } })
}

describe('AppLayout', () => {
  beforeEach(() => {
    sessionStorage.clear()
    setActivePinia(createPinia())
    useAuthStore().login({
      accessToken: 'jwt',
      username: 'user01',
      fullName: 'Nhân viên kho 01',
      warehouseCode: 'K-MD',
      managedWarehouseCodes: ['K-MD'],
    })
  })

  it('header hiện kho và người đăng nhập (C-07); URL lạ vào trang 404', async () => {
    const wrapper = await mountLayout()
    expect(wrapper.find('[data-test=warehouse]').text()).toBe('Kho: K-MD')
    expect(wrapper.find('[data-test=who]').text()).toBe('user01 – Nhân viên kho 01')
    expect(router.currentRoute.value.name).toBe('not-found')
  })

  it('Đăng xuất: xóa phiên và về /login', async () => {
    const wrapper = await mountLayout()
    await wrapper.find('[data-test=logout]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/login')
    expect(useAuthStore().isAuthenticated).toBe(false)
  })

  it('Đăng xuất mà trang chặn rời đi (form nhập dở): giữ nguyên phiên', async () => {
    const wrapper = await mountLayout()
    const removeGuard = router.beforeEach(() => false)
    await wrapper.find('[data-test=logout]').trigger('click')
    await flushPromises()
    removeGuard()
    expect(router.currentRoute.value.path).toBe('/khong-co-trang')
    expect(useAuthStore().isAuthenticated).toBe(true)
  })
})
