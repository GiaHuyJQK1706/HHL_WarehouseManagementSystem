<script setup lang="ts">
import { computed } from 'vue'

import { ORDER_STATUS_META, type OrderStatusValue } from '@/constants/orderStatus'

const props = defineProps<{ status: OrderStatusValue }>()

const meta = computed(() => ORDER_STATUS_META[props.status])
</script>

<template>
  <el-tag :type="meta.tagType" effect="light" disable-transitions
    >{{ status }} · {{ meta.label }}</el-tag
  >
</template>
