import axios from 'axios'

import router from '@/router'
import { useAuthStore } from '@/stores/auth'

/** Response chuẩn của BE (AD-02 / A-03). */
export interface ApiResponse<T> {
  code: string
  message: string
  data: T | null
  errors?: { field: string; code: string; message: string }[]
}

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
      const redirect = router.currentRoute.value.fullPath
      router.replace({ path: '/login', query: { redirect } })
    }
    return Promise.reject(error)
  },
)

export default http
