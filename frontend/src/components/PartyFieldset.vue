<script setup lang="ts">
// 1 khối NCC hoặc BNH của SCR-03 (item ①–⑥ / ⑦–⑫), dùng chung quy tắc 2.5.4.
import { LIMITS, type PartyFieldName, type PartyForm } from '@/utils/orderValidators'

defineProps<{
  title: string
  /** Tiền tố data-test và đường dẫn lỗi BE: `supplier` / `receiver`. */
  prefix: 'supplier' | 'receiver'
  errors: Partial<Record<PartyFieldName, string>>
}>()

const party = defineModel<PartyForm>({ required: true })

const emit = defineEmits<{ blur: [field: PartyFieldName] }>()
</script>

<template>
  <el-card shadow="never" class="party">
    <template #header>
      <strong>{{ title }}</strong>
    </template>
    <el-form-item label="Tên" required :error="errors.name">
      <el-input
        v-model="party.name"
        :maxlength="LIMITS.name"
        :data-test="`${prefix}-name`"
        @blur="emit('blur', 'name')"
      />
    </el-form-item>
    <el-form-item label="Địa chỉ" required :error="errors.address">
      <el-input
        v-model="party.address"
        :maxlength="LIMITS.address"
        :data-test="`${prefix}-address`"
        @blur="emit('blur', 'address')"
      />
    </el-form-item>
    <div class="row">
      <el-form-item label="Số điện thoại" required :error="errors.phone">
        <el-input
          v-model="party.phone"
          :maxlength="LIMITS.phone"
          inputmode="numeric"
          :data-test="`${prefix}-phone`"
          @blur="emit('blur', 'phone')"
        />
      </el-form-item>
      <!-- Không dùng type="email": trình duyệt tự kiểm và chặn submit bằng thông báo riêng của nó. -->
      <el-form-item label="Email" :error="errors.email">
        <el-input
          v-model="party.email"
          :maxlength="LIMITS.email"
          inputmode="email"
          :data-test="`${prefix}-email`"
          @blur="emit('blur', 'email')"
        />
      </el-form-item>
    </div>
    <div class="row">
      <!-- Tọa độ không đặt maxlength: độ dài hợp lệ phụ thuộc phần nguyên + tối đa 15 số lẻ. -->
      <el-form-item label="Vĩ độ" required :error="errors.latitude">
        <el-input
          v-model="party.latitude"
          inputmode="decimal"
          placeholder="-90 → 90"
          :data-test="`${prefix}-latitude`"
          @blur="emit('blur', 'latitude')"
        />
      </el-form-item>
      <el-form-item label="Kinh độ" required :error="errors.longitude">
        <el-input
          v-model="party.longitude"
          inputmode="decimal"
          placeholder="-180 → 180"
          :data-test="`${prefix}-longitude`"
          @blur="emit('blur', 'longitude')"
        />
      </el-form-item>
    </div>
  </el-card>
</template>

<style scoped>
.party {
  flex: 1;
  min-width: 360px;
}
.row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}
</style>
