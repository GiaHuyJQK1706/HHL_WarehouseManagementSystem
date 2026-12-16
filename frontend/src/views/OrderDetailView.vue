<script setup lang="ts">
// Chi tiết đơn hàng - SCR-04 (skeleton bước 4, hiện thực ở bước 5)
defineProps<{ orderCode: string }>()
</script>

<template>
  <section>
    <h2>Chi tiết đơn hàng {{ orderCode }}</h2>
    <el-empty description="Đang xây dựng" />
  </section>
</template>
