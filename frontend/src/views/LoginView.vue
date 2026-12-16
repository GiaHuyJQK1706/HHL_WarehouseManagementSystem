<script setup lang="ts">
// Đăng nhập - SCR-01 (skeleton bước 4; gọi API-01 ở bước 5)
import { reactive } from 'vue'

const form = reactive({ username: '', password: '', warehouseCode: '' })
</script>

<template>
  <div class="login">
    <el-card header="Đăng nhập WMS" class="card">
      <el-form label-position="top" :model="form">
        <el-form-item label="Tên đăng nhập">
          <el-input v-model="form.username" maxlength="50" />
        </el-form-item>
        <el-form-item label="Mật khẩu">
          <el-input v-model="form.password" type="password" show-password />
        </el-form-item>
        <el-form-item label="Mã kho">
          <el-input v-model="form.warehouseCode" maxlength="10" />
        </el-form-item>
        <el-button type="primary" disabled>Đăng nhập</el-button>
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
</style>
