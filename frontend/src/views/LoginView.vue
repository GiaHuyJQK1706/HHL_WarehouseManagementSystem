<script setup lang="ts">
// SCR-01 Đăng nhập (thiết kế 2.5.1, API-01)
import { onMounted, reactive, ref, useTemplateRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type InputInstance } from 'element-plus'

import { login } from '@/api/auth'
import { formatError } from '@/constants/errorCodes'
import { useAuthStore } from '@/stores/auth'
import { getErrorMessage, isClientError } from '@/utils/apiError'
import { safeRedirect } from '@/utils/redirect'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const form = reactive({ username: '', password: '', warehouseCode: '' })
const errors = reactive<Record<string, string>>({})
const loading = ref(false)
const errorMessage = ref('')

// ① Focus khi mở trang. Thuộc tính autofocus của HTML chỉ có tác dụng ở lần tải trang đầu, không
// có tác dụng khi quay về /login sau đăng xuất.
const usernameInput = useTemplateRef<InputInstance>('usernameInput')
onMounted(() => usernameInput.value?.focus())

/**
 * Validate phía client (SCR-01, F-01 bước FE validate): trống → SYSS-0011, hiện dưới field dạng
 * "SYSS-0011: Thông tin bắt buộc nhập" (C-01). Username/mã kho xét sau khi trim; mật khẩu
 * không trim nên chỉ chặn chuỗi rỗng. Độ dài tối đa đã chặn bằng maxlength của ô nhập.
 */
function validate(): boolean {
  const required = formatError('SYSS-0011')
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
    // Flow SCR-01: 401 SYSS-2000/2001 hiện ở alert ⑤ (không nói rõ sai mật khẩu hay sai kho);
    // 5xx / mất mạng hiện toast SYSS-0002.
    if (isClientError(error)) {
      errorMessage.value = getErrorMessage(error)
    } else {
      ElMessage.error(getErrorMessage(error))
    }
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login">
    <el-card class="card">
      <h1>WMS · Quản lý kho</h1>
      <p class="subtitle">Đăng nhập hệ thống</p>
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
        <el-form-item label="Tên tài khoản" prop="username" required :error="errors.username">
          <el-input
            ref="usernameInput"
            v-model="form.username"
            maxlength="50"
            autocomplete="username"
            data-test="username"
          />
        </el-form-item>
        <el-form-item label="Mật khẩu" prop="password" required :error="errors.password">
          <el-input
            v-model="form.password"
            type="password"
            maxlength="100"
            show-password
            autocomplete="current-password"
            data-test="password"
          />
        </el-form-item>
        <el-form-item label="Mã kho" prop="warehouseCode" required :error="errors.warehouseCode">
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
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  background: linear-gradient(135deg, var(--wms-navy), #457b9d);
}
.card {
  width: 400px;
  padding: 8px;
  border-radius: 8px;
}
h1 {
  margin: 0;
  font-size: 20px;
  text-align: center;
}
.subtitle {
  margin: 4px 0 16px;
  color: var(--el-text-color-secondary);
  text-align: center;
}
.alert {
  margin-bottom: 16px;
}
.submit {
  width: 100%;
}
</style>
