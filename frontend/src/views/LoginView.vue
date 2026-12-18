<script setup lang="ts">
// SCR-01 Đăng nhập (thiết kế 2.5.1, API-01)
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { login } from '@/api/auth'
import { ERROR_MESSAGES } from '@/constants/errorCodes'
import { useAuthStore } from '@/stores/auth'
import { getErrorMessage } from '@/utils/apiError'
import { safeRedirect } from '@/utils/redirect'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const form = reactive({ username: '', password: '', warehouseCode: '' })
const errors = reactive<Record<string, string>>({})
const loading = ref(false)
const errorMessage = ref('')

/**
 * Validate phía client (SCR-01): trống → SYSS-0011. Username/mã kho xét sau khi trim; mật khẩu
 * không trim nên chỉ chặn chuỗi rỗng. Độ dài tối đa đã chặn bằng maxlength của ô nhập.
 */
function validate(): boolean {
  const required = ERROR_MESSAGES['SYSS-0011']!
  errors.username = form.username.trim() ? '' : required
  errors.password = form.password ? '' : required
  errors.warehouseCode = form.warehouseCode.trim() ? '' : required
  return !errors.username && !errors.password && !errors.warehouseCode
}

/** Mã kho tự chuyển chữ hoa khi gõ (k-ttt → K-TTT). */
function onWarehouseInput(value: string) {
  form.warehouseCode = value.toUpperCase()
}

async function submit() {
  errorMessage.value = ''
  if (!validate()) return

  loading.value = true
  try {
    const res = await login({
      username: form.username.trim(),
      password: form.password,
      warehouseCode: form.warehouseCode.trim(),
    })
    auth.login({
      accessToken: res.accessToken,
      username: res.user.username,
      fullName: res.user.fullName,
      warehouseCode: res.warehouse.code,
      warehouseName: res.warehouse.name,
      managedWarehouseCodes: res.managedWarehouseCodes,
    })
    await router.replace(safeRedirect(route.query.redirect))
  } catch (error) {
    // Không phân biệt sai mật khẩu hay sai mã kho: BE trả chung SYSS-2001.
    errorMessage.value = getErrorMessage(error)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login">
    <el-card header="Đăng nhập WMS" class="card">
      <el-alert
        v-if="errorMessage"
        :title="errorMessage"
        type="error"
        show-icon
        :closable="false"
        class="alert"
        data-test="login-error"
      />
      <el-form label-position="top" :model="form" @submit.prevent="submit">
        <el-form-item label="Tên tài khoản" prop="username" :error="errors.username">
          <el-input
            v-model="form.username"
            maxlength="50"
            autocomplete="username"
            autofocus
            data-test="username"
          />
        </el-form-item>
        <el-form-item label="Mật khẩu" prop="password" :error="errors.password">
          <el-input
            v-model="form.password"
            type="password"
            maxlength="100"
            show-password
            autocomplete="current-password"
            data-test="password"
          />
        </el-form-item>
        <el-form-item label="Mã kho" prop="warehouseCode" :error="errors.warehouseCode">
          <el-input
            :model-value="form.warehouseCode"
            maxlength="10"
            placeholder="Ví dụ K-TTT"
            data-test="warehouse"
            @update:model-value="onWarehouseInput"
          />
        </el-form-item>
        <!-- native-type submit: Enter ở bất kỳ ô nào cũng gửi form -->
        <el-button
          type="primary"
          native-type="submit"
          :loading="loading"
          class="submit"
          data-test="submit"
        >
          Đăng nhập
        </el-button>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.login {
  display: flex;
  justify-content: center;
  padding-top: 10vh;
}
.card {
  width: 380px;
}
.alert {
  margin-bottom: 16px;
}
.submit {
  width: 100%;
}
</style>
