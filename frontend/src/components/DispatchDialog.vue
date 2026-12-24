<script setup lang="ts">
// DLG-01 Điều phối đơn hàng (thiết kế 2.5.3, F-05, API-10)
import { ref } from 'vue'
import { ElMessage } from 'element-plus'

import { runDispatch } from '@/api/dispatch'
import type { DispatchResult } from '@/api/types'
import { formatError } from '@/constants/errorCodes'
import { getErrorMessage, isClientError } from '@/utils/apiError'

const visible = defineModel<boolean>({ required: true })
/** Đóng dialog sau khi đã gọi API → màn danh sách tìm lại. Hủy thì không phát. */
const emit = defineEmits<{ dispatched: [] }>()

const running = ref(false)
/** `null`: đang ở bước hỏi xác nhận; có giá trị: đang ở bước hiện kết quả. */
const result = ref<{ type: 'success' | 'error'; title: string; detail?: string } | null>(null)
let hasRun = false

function describe(r: DispatchResult): NonNullable<typeof result.value> {
  if (r.totalCount === 0) {
    return {
      type: 'success',
      title: formatError('SYSS-0001', 'Không có đơn hàng mới cần điều phối'),
    }
  }
  return {
    type: 'success',
    title: formatError('SYSS-0001', `Đã xếp kho ${r.assignedCount}/${r.totalCount} đơn.`),
    detail: r.skippedCount
      ? `${r.skippedCount} đơn chưa có kho trống, giữ trạng thái Đơn hàng mới.`
      : undefined,
  }
}

/** ① Chạy điều phối. */
async function onRun() {
  running.value = true
  hasRun = true
  try {
    result.value = describe(await runDispatch())
  } catch (error) {
    const message = getErrorMessage(error)
    if (isClientError(error)) {
      result.value = { type: 'error', title: message } // 409: lượt khác đang chạy
    } else {
      // 5xx / mất mạng (C-09). Mất mạng thì BE có thể vẫn chạy xong, nên đóng để danh sách tải lại.
      ElMessage.error(message)
      visible.value = false
    }
  } finally {
    running.value = false
  }
}

/** Đang chạy thì không cho đóng, để không bấm chạy lần nữa (NV-05) và luôn thấy kết quả. */
function beforeClose(done: () => void) {
  if (!running.value) done()
}

function onClosed() {
  result.value = null
  if (hasRun) {
    hasRun = false
    emit('dispatched')
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="result ? 'Kết quả điều phối' : 'Điều phối đơn hàng'"
    width="min(440px, 92vw)"
    :close-on-click-modal="false"
    :before-close="beforeClose"
    @closed="onClosed"
  >
    <!-- ② Kết quả -->
    <el-alert
      v-if="result"
      :type="result.type"
      :title="result.title"
      :description="result.detail"
      :closable="false"
      show-icon
      data-test="dispatch-result"
    />
    <template v-else>
      Hệ thống sẽ xếp tối đa 100 đơn "Đơn hàng mới" (cũ nhất trước) về kho còn trống gần bên nhận
      nhất. Tiếp tục?
    </template>

    <template #footer>
      <el-button v-if="result" type="primary" data-test="dispatch-close" @click="visible = false">
        Đóng
      </el-button>
      <template v-else>
        <el-button :disabled="running" data-test="dispatch-cancel" @click="visible = false">
          Hủy
        </el-button>
        <el-button type="warning" :loading="running" data-test="dispatch-run" @click="onRun">
          Chạy điều phối
        </el-button>
      </template>
    </template>
  </el-dialog>
</template>
