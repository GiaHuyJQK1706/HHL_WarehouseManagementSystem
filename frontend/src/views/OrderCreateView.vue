<script setup lang="ts">
// SCR-03 Tạo đơn hàng (thiết kế 2.5.4, F-03, API-05)
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'

import { createOrder } from '@/api/orders'
import type { PartyRequest } from '@/api/types'
import PartyFieldset from '@/components/PartyFieldset.vue'
import { formatError } from '@/constants/errorCodes'
import { useAuthStore } from '@/stores/auth'
import { useOrderSearchStore } from '@/stores/orderSearch'
import { getErrorMessage, isClientError, toFieldErrors } from '@/utils/apiError'
import {
  PARTY_FIELDS,
  checkPartyField,
  validateParty,
  type PartyFieldName,
  type PartyForm,
} from '@/utils/orderValidators'

type Side = 'supplier' | 'receiver'
type PartyErrors = Partial<Record<PartyFieldName, string>>

const router = useRouter()
const search = useOrderSearchStore()
const auth = useAuthStore()

const emptyParty = (): PartyForm => ({
  name: '',
  address: '',
  phone: '',
  email: '',
  latitude: '',
  longitude: '',
})

const form = reactive<Record<Side, PartyForm>>({ supplier: emptyParty(), receiver: emptyParty() })
const errors = reactive<Record<Side, PartyErrors>>({ supplier: {}, receiver: {} })
const saving = ref(false)
/** Lỗi chung từ BE (vd. SYSS-0010 vượt 99.999 đơn/ngày) hiện ở alert, theo flow SCR-03. */
const alertMessage = ref('')
/** Đã lưu thành công: rời trang không cần hỏi nữa. */
let saved = false

/** NV-07: chỉ hỏi khi đã gõ gì đó (bỏ qua khoảng trắng). */
const dirty = computed(() =>
  (['supplier', 'receiver'] as const).some((side) =>
    PARTY_FIELDS.some((f) => form[side][f].trim() !== ''),
  ),
)

/** Rời ô nào kiểm ô đó, để người dùng thấy lỗi sớm; bấm Lưu vẫn kiểm lại toàn bộ. */
function onBlur(side: Side, field: PartyFieldName) {
  const code = checkPartyField(field, form[side][field])
  errors[side][field] = code ? formatError(code) : undefined
}

function validate(): boolean {
  errors.supplier = validateParty(form.supplier)
  errors.receiver = validateParty(form.receiver)
  return !Object.keys(errors.supplier).length && !Object.keys(errors.receiver).length
}

function toRequest(p: PartyForm): PartyRequest {
  return {
    name: p.name.trim(),
    address: p.address.trim(),
    phone: p.phone.trim(),
    email: p.email.trim() || null,
    latitude: p.latitude.trim(),
    longitude: p.longitude.trim(),
  }
}

/**
 * Lỗi field BE trả dạng `supplier.phone` / `receiver.latitude` (A-06) → tách theo bên. Trả `false`
 * nếu không có lỗi field nào (lỗi chung).
 */
function applyServerErrors(error: unknown): boolean {
  const next: Record<Side, PartyErrors> = { supplier: {}, receiver: {} }
  let found = false
  for (const [path, message] of Object.entries(toFieldErrors(error))) {
    const [side, field] = path.split('.') as [Side, PartyFieldName]
    if (side in next && PARTY_FIELDS.includes(field)) {
      next[side][field] = message
      found = true
    }
  }
  errors.supplier = next.supplier
  errors.receiver = next.receiver
  return found
}

/** ⑭ Lưu đơn hàng. */
async function save() {
  alertMessage.value = ''
  if (!validate()) return

  saving.value = true
  try {
    const res = await createOrder({
      supplier: toRequest(form.supplier),
      receiver: toRequest(form.receiver),
    })
    saved = true
    // Về trang 1 để đơn mới (mới nhất) nằm đầu danh sách; bộ lọc giữ nguyên (NV-02).
    search.page = 1
    ElMessage.success(formatError('SYSS-0001', `Tạo đơn ${res.orderCode} thành công`))
    await router.push('/orders')
  } catch (error) {
    if (isClientError(error)) {
      if (!applyServerErrors(error)) alertMessage.value = getErrorMessage(error)
    } else {
      ElMessage.error(getErrorMessage(error)) // 5xx / mất mạng (C-09)
    }
  } finally {
    saving.value = false
  }
}

/** ⑬ Hủy: về SCR-02; hỏi xác nhận nằm ở guard bên dưới để bấm menu/Back cũng được hỏi. */
function cancel() {
  router.push('/orders')
}

// NV-07: có dữ liệu chưa lưu mà rời trang trong app → hỏi xác nhận.
onBeforeRouteLeave(async () => {
  // Phiên đã hết hạn (401) thì về /login luôn: ở lại trang cũng không lưu được nữa.
  if (saved || !dirty.value || !auth.isAuthenticated) return true
  try {
    await ElMessageBox.confirm('Dữ liệu đã nhập sẽ mất', 'Hủy tạo đơn?', {
      confirmButtonText: 'Đồng ý',
      cancelButtonText: 'Không',
      type: 'warning',
    })
    return true
  } catch {
    return false // bấm "Không" hoặc đóng hộp thoại: ở lại trang
  }
})

/** Đóng tab / tải lại trang: trình duyệt tự hiện hộp thoại mặc định của nó. */
function onBeforeUnload(event: BeforeUnloadEvent) {
  if (!saved && dirty.value) event.preventDefault()
}
onMounted(() => window.addEventListener('beforeunload', onBeforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', onBeforeUnload))
</script>

<template>
  <section>
    <h2>Tạo đơn hàng</h2>
    <p class="hint">
      Mã đơn, ngày tạo và trạng thái "0 · Đơn hàng mới" do hệ thống tự sinh khi lưu. (<span
        class="req"
        >*</span
      >) bắt buộc nhập.
    </p>

    <el-alert
      v-if="alertMessage"
      :title="alertMessage"
      type="error"
      show-icon
      :closable="false"
      class="alert"
      data-test="alert"
    />

    <el-form label-position="top" @submit.prevent="save">
      <div class="parties">
        <PartyFieldset
          v-model="form.supplier"
          title="Thông tin nhà cung cấp (NCC)"
          prefix="supplier"
          :errors="errors.supplier"
          @blur="(f) => onBlur('supplier', f)"
        />
        <PartyFieldset
          v-model="form.receiver"
          title="Thông tin bên nhận hàng (BNH)"
          prefix="receiver"
          :errors="errors.receiver"
          @blur="(f) => onBlur('receiver', f)"
        />
      </div>
      <div class="actions">
        <el-button :disabled="saving" data-test="cancel" @click="cancel">Hủy</el-button>
        <el-button type="primary" native-type="submit" :loading="saving" data-test="save">
          Lưu đơn hàng
        </el-button>
      </div>
    </el-form>
  </section>
</template>

<style scoped>
.hint {
  color: var(--el-text-color-secondary);
  margin: -8px 0 12px;
}
.req {
  color: var(--el-color-danger);
}
.alert {
  margin-bottom: 16px;
}
.parties {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
}
.actions {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
