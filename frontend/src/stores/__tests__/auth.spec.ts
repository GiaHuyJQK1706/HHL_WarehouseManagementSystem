import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

import { useAuthStore } from '../auth'

describe('auth store', () => {
  beforeEach(() => {
    sessionStorage.clear()
    setActivePinia(createPinia())
  })

  it('lưu phiên vào sessionStorage khi đăng nhập', () => {
    const auth = useAuthStore()
    auth.login({
      accessToken: 't',
      username: 'user01',
      warehouseCode: 'K-MD',
      managedWarehouseCodes: ['K-MD'],
    })

    expect(auth.isAuthenticated).toBe(true)
    expect(sessionStorage.getItem('wms.auth')).toContain('user01')
  })
})
