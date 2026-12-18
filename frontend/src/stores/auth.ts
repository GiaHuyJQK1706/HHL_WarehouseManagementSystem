import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

const STORAGE_KEY = 'wms.auth'

export interface AuthSession {
  accessToken: string
  username: string
  fullName?: string
  warehouseCode: string
  warehouseName?: string
  managedWarehouseCodes: string[]
}

/** AD-01: JWT lưu trong Pinia + sessionStorage (đóng tab là hết phiên). */
export const useAuthStore = defineStore('auth', () => {
  const raw = sessionStorage.getItem(STORAGE_KEY)
  const session = ref<AuthSession | null>(raw ? (JSON.parse(raw) as AuthSession) : null)

  const isAuthenticated = computed(() => session.value !== null)
  const token = computed(() => session.value?.accessToken ?? null)

  function login(data: AuthSession) {
    session.value = data
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(data))
  }

  function logout() {
    session.value = null
    sessionStorage.removeItem(STORAGE_KEY)
  }

  return { session, isAuthenticated, token, login, logout }
})
