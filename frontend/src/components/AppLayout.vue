<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

/** Menu sáng theo nhóm: /orders/new, /orders/DH-… vẫn thuộc "Đơn hàng". */
const activeMenu = computed(() => (route.path.startsWith('/reports') ? '/reports' : '/orders'))

function logout() {
  auth.logout()
  router.replace('/login')
}
</script>

<template>
  <el-container class="layout">
    <el-header class="header">
      <strong>WMS</strong>
      <el-menu mode="horizontal" router :default-active="activeMenu" class="menu">
        <el-menu-item index="/orders">Đơn hàng</el-menu-item>
        <el-menu-item index="/reports">Báo cáo</el-menu-item>
      </el-menu>
      <!-- C-07: mã kho đăng nhập, username + họ tên -->
      <span data-test="who">
        {{ auth.session?.warehouseCode }} · {{ auth.session?.username }}
        <template v-if="auth.session?.fullName">({{ auth.session.fullName }})</template>
      </span>
      <el-button link @click="logout">Đăng xuất</el-button>
    </el-header>
    <el-main>
      <RouterView />
    </el-main>
  </el-container>
</template>

<style scoped>
.header {
  display: flex;
  align-items: center;
  gap: 16px;
  border-bottom: 1px solid var(--el-border-color);
}
.menu {
  flex: 1;
  border-bottom: none;
}
</style>
