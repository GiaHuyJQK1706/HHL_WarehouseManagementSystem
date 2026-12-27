<script setup lang="ts">
// POP-02 Xác nhận giao hàng (thiết kế 2.5.7, F-08, API-03 / API-07)
import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

import { fetchFailReasons } from '@/api/masterData'
import { confirmDelivery } from '@/api/orders'
import type { DeliveryResult, FailReason } from '@/api/types'
import { formatError } from '@/constants/errorCodes'
import { getErrorMessage, isClientError, toFieldErrors } from '@/utils/apiError'
import { formatDateTime } from '@/utils/date'

const props = defineProps<{ orderCode: string }>()
const visible = defineModel<boolean>({ required: true })
/** Đơn có thể đã đổi trạng thái (xác nhận xong, hoặc BE từ chối) → SCR-04 tải lại. */
const emit = defineEmits<{ changed: [] }>()

const RESULT_TEXT: Record<DeliveryResult, string> = {
  SUCCESS: 'giao hàng thành công',
  FAILED: 'giao hàng thất bại',
}

/** Khoảng thời gian tối đa giữa 2 lần bấm của 1 lần bấm đúp (mặc định của Windows). */
const DOUBLE_CLICK_MS = 500

const now = ref('')
const form = reactive({ result: '' as DeliveryResult | '', failReasonCode: '' })
/** Lỗi dưới từng field; tên field trùng với API-07 để gắn thẳng `errors[]` của BE. */
const errors = ref<Record<string, string>>({})
const reasons = ref<FailReason[]>([])
const loadingReasons = ref(false)
const submitting = ref(false)

/** ① Đồng hồ chỉ để hiển thị; giờ giao do server ghi nhận. */
let timer: ReturnType<typeof setInterval> | undefined

function tick() {
  now.value = formatDateTime(new Date().toISOString())
}

function stopClock() {
  clearInterval(timer)
  timer = undefined
}

async function loadReasons() {
  loadingReasons.value = true
  try {
    reasons.value = await fetchFailReasons()
  } catch (error) {
    ElMessage.error(getErrorMessage(error))
  } finally {
    loadingReasons.value = false
  }
}

watch(
  visible,
  (open, wasOpen) => {
    stopClock()
    if (!open) {
      if (wasOpen) ElMessageBox.close() // hộp ⑥ không được ở lại sau khi popup đóng
      return
    }
    Object.assign(form, { result: '', failReasonCode: '' })
    errors.value = {}
    tick()
    timer = setInterval(tick, 1000)
    loadReasons()
  },
  { immediate: true },
)

// Rời trang khi hộp ⑥ đang mở (vd. bấm Back): đóng luôn, nếu không vẫn bấm "Đồng ý" được.
onBeforeUnmount(() => {
  stopClock()
  if (visible.value) ElMessageBox.close()
})

/** ② Đổi kết quả thì bỏ lý do đã chọn (NV-06). */
function onResultChange() {
  form.failReasonCode = ''
  errors.value = {}
  // Lần tải lúc mở popup bị lỗi: chọn lại "Thất bại" là thử tải lại, không phải đóng popup.
  if (form.result === 'FAILED' && !reasons.value.length && !loadingReasons.value) loadReasons()
}

function validate(): boolean {
  const required = formatError('SYSS-0011')
  errors.value = {}
  if (!form.result) errors.value.result = required
  if (form.result === 'FAILED' && !form.failReasonCode) errors.value.failReasonCode = required
  return !Object.keys(errors.value).length
}

/**
 * ⑥ Hỏi lại trước khi gửi. Bấm "Không" thì quay về popup, giữ nguyên lựa chọn.
 *
 * Hộp hỏi hiện đè lên chỗ nút ④, nên bấm đúp nút ④ thì lần bấm thứ hai rơi đúng vào "Đồng ý" và
 * gửi luôn khi người dùng chưa kịp đọc. Vì vậy bỏ qua các lần bấm ngay sau khi hộp hiện.
 */
async function askConfirm(result: DeliveryResult): Promise<boolean> {
  const openedAt = Date.now()
  try {
    await ElMessageBox.confirm(`Xác nhận ${RESULT_TEXT[result]}?`, 'Xác nhận', {
      confirmButtonText: 'Đồng ý',
      cancelButtonText: 'Không',
      closeOnClickModal: false,
      beforeClose: (_action, _box, done) => {
        if (Date.now() - openedAt >= DOUBLE_CLICK_MS) done()
      },
    })
    return true
  } catch {
    return false
  }
}

/** ④ Xác nhận. */
async function onSubmit() {
  if (submitting.value || !validate()) return
  const result = form.result as DeliveryResult
  if (!(await askConfirm(result))) return

  submitting.value = true
  try {
    await confirmDelivery(props.orderCode, {
      result,
      failReasonCode: result === 'FAILED' ? form.failReasonCode : null,
    })
    ElMessage.success(formatError('SYSS-0001', `Đã xác nhận ${RESULT_TEXT[result]}`))
    finish()
  } catch (error) {
    const fieldErrors = toFieldErrors(error)
    if (isClientError(error) && Object.keys(fieldErrors).length) {
      errors.value = fieldErrors
      return
    }
    ElMessage.error(getErrorMessage(error))
    // SYSS-1100 / 1101: đơn đã khác với lúc mở popup. 5xx / mất mạng: BE có thể đã ghi xong, gửi
    // lại "thất bại" sẽ bị tính thành 2 lần. Cả hai đều đóng popup để xem trạng thái thật.
    finish()
  } finally {
    submitting.value = false
  }
}

function finish() {
  visible.value = false
  emit('changed')
}

/** Đang gửi thì không cho đóng, để người dùng luôn thấy kết quả (C-08). */
function beforeClose(done: () => void) {
  if (!submitting.value) done()
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="Xác nhận giao hàng"
    width="min(520px, 92vw)"
    :close-on-click-modal="false"
    :before-close="beforeClose"
  >
    <dl>
      <dt>Mã đơn hàng</dt>
      <dd>{{ orderCode }}</dd>
      <dt>Ngày giờ hiện tại</dt>
      <dd data-test="delivery-now">{{ now }}</dd>
    </dl>

    <el-form label-position="top" :disabled="submitting" @submit.prevent>
      <el-form-item label="Kết quả giao hàng" required :error="errors.result">
        <el-radio-group v-model="form.result" data-test="delivery-result" @change="onResultChange">
          <el-radio value="SUCCESS">Giao hàng thành công</el-radio>
          <el-radio value="FAILED">Giao hàng thất bại</el-radio>
        </el-radio-group>
      </el-form-item>

      <el-form-item
        v-if="form.result === 'FAILED'"
        label="Lý do giao thất bại"
        required
        :error="errors.failReasonCode"
      >
        <el-select
          v-model="form.failReasonCode"
          :loading="loadingReasons"
          placeholder="Chọn lý do"
          data-test="delivery-reason"
          @change="errors = {}"
        >
          <el-option
            v-for="r in reasons"
            :key="r.code"
            :value="r.code"
            :label="`${r.code} – ${r.description}`"
          />
        </el-select>
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button :disabled="submitting" data-test="delivery-cancel" @click="visible = false">
        Hủy
      </el-button>
      <el-button type="primary" :loading="submitting" data-test="delivery-submit" @click="onSubmit">
        Xác nhận
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
dl {
  display: grid;
  grid-template-columns: 150px 1fr;
  gap: 8px 12px;
  margin: 0 0 16px;
}
dt {
  color: var(--el-text-color-secondary);
}
dd {
  margin: 0;
}
</style>
