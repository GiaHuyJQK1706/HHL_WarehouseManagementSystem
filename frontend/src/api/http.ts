import axios from 'axios'

import router from '@/router'
import { useAuthStore } from '@/stores/auth'

export type { ApiResponse } from './types'

const http = axios.create({ baseURL: '/api', timeout: 30_000 })

http.interceptors.request.use((config) => {
  const auth = useAuthStore()
  if (auth.token) {
    config.headers.Authorization = `Bearer ${auth.token}`
  }
  return config
})

// 401 (trừ API login) -> xóa phiên và về /login?redirect=... (thiết kế 2.6.2)
http.interceptors.response.use(
  (res) => res,
  (error) => {
    const isLogin = error.config?.url?.includes('/auth/login')
    if (error.response?.status === 401 && !isLogin) {
      useAuthStore().logout()
      const { path, fullPath } = router.currentRoute.value
      // Nhiều request cùng bị 401: request sau thấy đã ở /login thì thôi, không ghi đè ?redirect=.
      if (path !== '/login') {
        router.replace({ path: '/login', query: { redirect: fullPath } })
      }
    }
    return Promise.reject(error)
  },
)

export default http
