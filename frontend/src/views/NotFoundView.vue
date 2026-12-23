<script setup lang="ts">
// Trang 404 dùng chung (thiết kế 2.4.1)
</script>

<template>
  <el-result icon="warning" title="404" sub-title="Không tìm thấy trang">
    <template #extra>
      <RouterLink to="/orders">Về danh sách đơn hàng</RouterLink>
    </template>
  </el-result>
</template>
