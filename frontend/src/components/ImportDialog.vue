<script setup lang="ts">
// POP-01 Import đơn hàng (thiết kế 2.5.5, F-04, API-08 / API-09)
import { ref, useTemplateRef } from 'vue'
import {
  ElMessage,
  genFileId,
  type UploadFile,
  type UploadInstance,
  type UploadRawFile,
} from 'element-plus'

import { TEMPLATE_NAME, downloadImportTemplate, importOrders } from '@/api/imports'
import { formatError } from '@/constants/errorCodes'
import { getErrorMessage, isClientError, toFieldErrors } from '@/utils/apiError'
import { saveBlob } from '@/utils/download'

const MAX_BYTES = 5 * 1024 * 1024

const visible = defineModel<boolean>({ required: true })
/** Đóng popup sau khi đã import thành công → màn danh sách tìm lại. */
const emit = defineEmits<{ imported: [] }>()

const upload = useTemplateRef<UploadInstance>('upload')
const file = ref<File | null>(null)
const importing = ref(false)
const result = ref<{ type: 'success' | 'error'; title: string; detail?: string } | null>(null)
let hasImported = false

/** ① Tải file mẫu. */
async function onDownloadTemplate() {
  try {
    saveBlob(await downloadImportTemplate(), TEMPLATE_NAME)
  } catch (error) {
    ElMessage.error(getErrorMessage(error))
  }
}

function checkFile(f: File): string | null {
  if (!f.name.toLowerCase().endsWith('.xlsx')) return formatError('SYSS-0012')
  if (f.size > MAX_BYTES) return formatError('SYSS-0010', 'Giá trị vượt quá quy định 5 MB')
  return null
}

/** ② Chọn / kéo thả file: kiểm đuôi và dung lượng ngay, sai thì không nhận file. */
function onSelect(selected: UploadFile) {
  const raw = selected.raw!
  const error = checkFile(raw)
  if (error) {
    clearFile()
    result.value = { type: 'error', title: error }
    return
  }
  file.value = raw
  result.value = null
}

/** Chọn file thứ hai thì thay file cũ (el-upload `limit=1` mặc định sẽ bỏ qua file mới). */
function onExceed(files: File[]) {
  upload.value!.clearFiles()
  const next = files[0] as UploadRawFile
  next.uid = genFileId()
  upload.value!.handleStart(next)
}

function clearFile() {
  upload.value?.clearFiles()
  file.value = null
}

/** ③ Import. */
async function onImport() {
  if (!file.value) return
  importing.value = true
  result.value = null
  try {
    const outcome = await importOrders(file.value)
    if (outcome.kind === 'saved') {
      hasImported = true
      const message = `Import thành công ${outcome.result.createdCount} đơn hàng`
      result.value = { type: 'success', title: formatError('SYSS-0001', message) }
    } else {
      saveBlob(outcome.file, outcome.fileName)
      const message = `File có ${outcome.errorRows}/${outcome.totalRows} dòng lỗi. Không đơn nào được lưu.`
      result.value = {
        type: 'error',
        title: formatError('SYSS-0002', message),
        detail: `Đã tải về ${outcome.fileName} (cột "Thông tin lỗi").`,
      }
    }
    // Bỏ file đã gửi: tránh bấm Import lần nữa tạo trùng đơn, và buộc chọn lại file sau khi sửa
    // (trình duyệt không đọc lại nội dung mới của file đã chọn trước đó).
    clearFile()
  } catch (error) {
    if (isClientError(error)) {
      const title = toFieldErrors(error).file ?? getErrorMessage(error)
      result.value = { type: 'error', title }
    } else {
      ElMessage.error(getErrorMessage(error)) // 5xx / mất mạng (C-09)
    }
  } finally {
    importing.value = false
  }
}

/** Đang import thì không cho đóng, để người dùng luôn thấy kết quả. */
function beforeClose(done: () => void) {
  if (!importing.value) done()
}

function onClosed() {
  clearFile()
  result.value = null
  if (hasImported) {
    hasImported = false
    emit('imported')
  }
}

function sizeText(bytes: number): string {
  return bytes < 1024 * 1024
    ? `${Math.ceil(bytes / 1024)} KB`
    : `${(bytes / 1024 / 1024).toFixed(1)} MB`
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="Import đơn hàng"
    width="560px"
    :close-on-click-modal="false"
    :before-close="beforeClose"
    @closed="onClosed"
  >
    <el-button link type="primary" data-test="template" @click="onDownloadTemplate">
      Tải file mẫu {{ TEMPLATE_NAME }}
    </el-button>

    <!-- auto-upload=false: el-upload chỉ dùng để chọn file, gửi bằng axios ở onImport. -->
    <el-upload
      ref="upload"
      drag
      action="#"
      accept=".xlsx"
      :auto-upload="false"
      :limit="1"
      :show-file-list="false"
      :disabled="importing"
      :on-change="onSelect"
      :on-exceed="onExceed"
      class="upload"
    >
      <div>Kéo thả hoặc <em>chọn file</em></div>
      <div class="hint">Chỉ nhận .xlsx, tối đa 5 MB, tối đa 1.000 dòng</div>
    </el-upload>

    <div v-if="file" class="file" data-test="file">
      <span class="file-name">{{ file.name }} · {{ sizeText(file.size) }}</span>
      <el-button link type="danger" :disabled="importing" data-test="remove" @click="clearFile">
        Xóa file
      </el-button>
    </div>

    <el-alert
      v-if="result"
      :type="result.type"
      :title="result.title"
      :description="result.detail"
      :closable="false"
      show-icon
      data-test="result"
    />

    <template #footer>
      <el-button :disabled="importing" data-test="close" @click="visible = false">Đóng</el-button>
      <el-button
        type="primary"
        :disabled="!file"
        :loading="importing"
        data-test="submit"
        @click="onImport"
      >
        Import
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.upload {
  margin: 12px 0;
}
.upload em {
  color: var(--el-color-primary);
  font-style: normal;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.file {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 4px 12px;
  margin-bottom: 12px;
  background: var(--el-fill-color-light);
  border-radius: 4px;
}
.file-name {
  overflow-wrap: anywhere;
}
</style>
