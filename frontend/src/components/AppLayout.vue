<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

/** Menu sáng theo nhóm: /orders/new, /orders/DH-… vẫn thuộc "Đơn hàng". */
const activeMenu = computed(() => (route.path.startsWith('/reports') ? '/reports' : '/orders'))

/**
 * Chuyển trang trước rồi mới xóa phiên: form tạo đơn đang nhập dở có thể hỏi lại và người dùng chọn
 * ở lại (NV-07). `replace` trả về lỗi điều hướng khi bị chặn, lúc đó phải giữ nguyên phiên.
 */
async function logout() {
  const blocked = await router.replace('/login')
  if (!blocked) auth.logout()
}
</script>

<template>
  <el-container class="layout">
    <el-header class="header">
      <strong class="logo">WMS · Quản lý kho</strong>
      <el-menu mode="horizontal" router :default-active="activeMenu" :ellipsis="false" class="menu">
        <el-menu-item index="/orders">Đơn hàng</el-menu-item>
        <el-menu-item index="/reports">Báo cáo</el-menu-item>
      </el-menu>
      <!-- C-07: mã kho đăng nhập, username + họ tên -->
      <span class="pill" data-test="warehouse">Kho: {{ auth.session?.warehouseCode }}</span>
      <span data-test="who">
        {{ auth.session?.username
        }}<template v-if="auth.session?.fullName"> – {{ auth.session.fullName }}</template>
      </span>
      <el-button class="logout" data-test="logout" @click="logout">Đăng xuất</el-button>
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
  color: #fff;
  background: var(--wms-navy);
}
.logo {
  font-size: 18px;
}
.menu {
  --el-menu-bg-color: transparent;
  --el-menu-hover-bg-color: transparent;
  --el-menu-text-color: rgb(255 255 255 / 75%);
  --el-menu-hover-text-color: #fff;
  --el-menu-active-color: #fff;

  flex: 1;
  border-bottom: none;
}
.pill {
  padding: 4px 12px;
  background: #2f4b73;
  border-radius: 12px;
}
.logout {
  color: #fff;
  background: transparent;
  border-color: #6b84a8;
}

/* Điện thoại (mở chi tiết đơn từ mã QR): header xuống dòng thay vì tràn ngang. */
@media (width <= 768px) {
  .header {
    flex-wrap: wrap;
    gap: 8px 12px;
    height: auto;
    padding-block: 8px;
  }
  .menu {
    --el-menu-horizontal-height: 40px;

    flex-basis: 100%;
    order: 1;
  }
  .logout {
    margin-left: auto;
  }
}
</style>
