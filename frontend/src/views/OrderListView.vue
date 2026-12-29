<script setup lang="ts">
// SCR-02 Danh sách đơn hàng (thiết kế 2.5.2, F-02, API-04 / API-02)
import { computed, onMounted, reactive, ref } from 'vue'
import { storeToRefs } from 'pinia'
import { ElMessage, ElMessageBox } from 'element-plus'

import { exportLabels } from '@/api/labels'
import { fetchWarehouses } from '@/api/masterData'
import { searchOrders } from '@/api/orders'
import type { OrderListItem, Warehouse } from '@/api/types'
import DispatchDialog from '@/components/DispatchDialog.vue'
import ImportDialog from '@/components/ImportDialog.vue'
import OrderStatusTag from '@/components/OrderStatusTag.vue'
import { formatError } from '@/constants/errorCodes'
import { ORDER_STATUS_META, type OrderStatusValue } from '@/constants/orderStatus'
import { useAuthStore } from '@/stores/auth'
import {
  MAX_LABELS,
  PAGE_SIZES,
  copyFilter,
  isLabelable,
  useOrderSearchStore,
  type OrderFilter,
} from '@/stores/orderSearch'
import { getErrorMessage, isClientError, toFieldErrors } from '@/utils/apiError'
import { EMPTY, formatDateTime } from '@/utils/date'
import { saveBlob } from '@/utils/download'

const LIMITS = { orderCode: 15, phone: 11 } as const
const DIGITS = /^[0-9]*$/
/** C-03: SYSS-0010 thay tham số bằng giới hạn thực tế. */
const TOO_MANY = formatError('SYSS-0010', `Giá trị vượt quá quy định ${MAX_LABELS} đơn hàng`)

const auth = useAuthStore()
const search = useOrderSearchStore()
const { filter, page, size, selected, selectedCount } = storeToRefs(search)

const loginWarehouse = auth.session?.warehouseCode ?? ''
search.ensureDefaults(auth.token ?? '', loginWarehouse)

/** Nội dung đang gõ trên form ①–④; chỉ thành điều kiện tìm khi bấm ⑤ / Enter. */
const form = reactive<OrderFilter>(copyFilter(filter.value))
const errors = reactive({ orderCode: '', phone: '' })

const warehouses = ref<Warehouse[]>([])
const items = ref<OrderListItem[]>([])
const total = ref(0)
const loading = ref(false)

const statusOptions = Object.entries(ORDER_STATUS_META).map(([value, meta]) => ({
  value: Number(value),
  label: `${value} · ${meta.label}`,
}))

/**
 * FE validate theo flow SCR-02 trước khi gọi API: ① ≤ 15, ② chỉ số và ≤ 11. Ô nhập đã có
 * `maxlength` (C-04) nên lỗi độ dài chủ yếu đến từ dán chuỗi rồi trim; vẫn kiểm cho chắc.
 */
function validate(): boolean {
  const code = form.orderCode.trim()
  const phone = form.phone.trim()
  errors.orderCode = code.length > LIMITS.orderCode ? formatError('SYSS-0003') : ''
  errors.phone = !DIGITS.test(phone)
    ? formatError('SYSS-0004')
    : phone.length > LIMITS.phone
      ? formatError('SYSS-0003')
      : ''
  return !errors.orderCode && !errors.phone
}

/** Số thứ tự của lần tìm mới nhất. */
let latestLoad = 0

/**
 * Gọi API-04 với điều kiện đã áp dụng + trang hiện tại trong store. Đổi trang/điều kiện nhanh thì
 * response cũ có thể về sau response mới, nên chỉ nhận kết quả của lần gọi mới nhất.
 */
async function load() {
  const current = ++latestLoad
  loading.value = true
  try {
    const res = await searchOrders({
      orderCode: filter.value.orderCode,
      phone: filter.value.phone,
      statuses: filter.value.statuses,
      warehouseCodes: filter.value.warehouseCodes,
      page: page.value,
      size: size.value,
    })
    if (current !== latestLoad) return
    // Số đơn khớp điều kiện đã giảm (vd. vừa điều phối, hoặc quay lại từ màn khác) nên trang đang
    // đứng không còn đơn nào: về trang cuối còn đơn, thay vì hiện bảng trống khi tổng vẫn > 0.
    if (!res.items.length && res.totalPages > 0) {
      page.value = res.totalPages
      await load()
      return
    }
    items.value = res.items
    // Đơn đã chọn mà nay được giao / hoàn thì không in nhãn được nữa. Phải bỏ chọn giúp người dùng,
    // vì checkbox của đơn đó đã bị khóa.
    search.unselect(res.items.filter((i) => !isLabelable(i.status)).map((i) => i.orderCode))
    total.value = res.totalItems
  } catch (error) {
    if (current !== latestLoad) return
    // 400: lỗi field BE trả về (SYSS-0003/0004 cho ①②) gắn dưới field; còn lại → toast (C-09).
    const fieldErrors = toFieldErrors(error)
    if (isClientError(error) && (fieldErrors.orderCode || fieldErrors.phone)) {
      errors.orderCode = fieldErrors.orderCode ?? ''
      errors.phone = fieldErrors.phone ?? ''
    } else {
      ElMessage.error(getErrorMessage(error))
    }
  } finally {
    if (current === latestLoad) loading.value = false
  }
}

/** ⑤ Tìm kiếm / Enter trong ①② (Enter tự submit form): áp dụng form, về trang 1. */
function onSearch() {
  if (!validate()) return
  search.apply({ ...form, orderCode: form.orderCode.trim(), phone: form.phone.trim() })
  load()
}

/** ⑥ Xóa điều kiện: form và điều kiện về mặc định (kho đăng nhập), tìm lại. */
function onReset() {
  search.reset(loginWarehouse)
  Object.assign(form, copyFilter(filter.value))
  errors.orderCode = ''
  errors.phone = ''
  load()
}

function onPageChange(p: number) {
  page.value = p
  load()
}

function onSizeChange(s: number) {
  size.value = s
  page.value = 1
  load()
}

// ⑪ Chọn đơn: checkbox tự vẽ (không dùng selection của el-table) để giữ lựa chọn qua các trang
// và chặn được đơn thứ 11 trước khi nó được tick.
const selectableOnPage = computed(() => items.value.filter((i) => isLabelable(i.status)))
const pageAllChecked = computed(
  () =>
    selectableOnPage.value.length > 0 &&
    selectableOnPage.value.every((i) => selected.value.has(i.orderCode)),
)
const pageSomeChecked = computed(
  () =>
    !pageAllChecked.value && selectableOnPage.value.some((i) => selected.value.has(i.orderCode)),
)

function onToggle(item: OrderListItem, checked: boolean) {
  if (!search.toggle(item, checked)) ElMessage.error(TOO_MANY)
}

function onToggleAll(checked: boolean) {
  if (!checked) {
    search.unselect(items.value.map((i) => i.orderCode))
  } else if (!search.selectAll(items.value)) {
    ElMessage.error(TOO_MANY)
  }
}

/** ⑩ Bật khi đã chọn 1–10 đơn (NV-03). */
const canExportLabels = computed(() => selectedCount.value > 0 && selectedCount.value <= MAX_LABELS)
const exporting = ref(false)

/**
 * ⑩ Xuất nhãn các đơn đã chọn, theo thứ tự chọn. Tải xong thì bỏ chọn để chọn tiếp lượt sau; chỉ bỏ
 * các đơn vừa xuất, vì trong lúc chờ người dùng có thể đã chọn thêm đơn khác.
 */
async function onExportLabels() {
  const codes = [...selected.value.keys()]
  exporting.value = true
  try {
    const { file, fileName } = await exportLabels(codes)
    saveBlob(file, fileName)
    search.unselect(codes)
    ElMessage.success(`Đã xuất nhãn ${codes.length} đơn`)
  } catch (error) {
    onExportFailed(error, codes)
  } finally {
    exporting.value = false
  }
}

/**
 * BE từ chối cả lần xuất nếu có đơn không tồn tại hoặc sai trạng thái (Q-11), thường do người khác
 * vừa giao đơn đó. Báo rõ đơn nào và bỏ chọn chúng: đơn lỗi có thể nằm ở trang khác nên người dùng
 * khó tự tìm; các đơn còn lại vẫn được chọn để bấm xuất lại.
 */
function onExportFailed(error: unknown, codes: string[]) {
  const fieldErrors = toFieldErrors(error)
  const rejected = codes.filter((_, i) => fieldErrors[`orderCodes[${i}]`])
  if (!rejected.length) {
    // Lỗi cả danh sách (SYSS-0010/0011) nằm ở field orderCodes; còn lại là lỗi hệ thống.
    ElMessage.error(fieldErrors.orderCodes ?? getErrorMessage(error))
    return
  }
  search.unselect(rejected)
  load()
  ElMessageBox.alert(
    `Chưa xuất nhãn đơn nào. Đã bỏ chọn ${rejected.length} đơn không hợp lệ: ${rejected.join(', ')}.`,
    getErrorMessage(error),
    { type: 'error', confirmButtonText: 'Đóng' },
  ).catch(() => {}) // đóng bằng phím Esc hoặc nút X
}

/** ⑧ Popup import POP-01. */
const importVisible = ref(false)

/** Đơn vừa import là mới nhất nên về trang 1; bộ lọc giữ nguyên (NV-02). */
function onImported() {
  onPageChange(1)
}

/** ⑨ Dialog điều phối DLG-01. Chạy xong thì tìm lại với điều kiện và trang đang có. */
const dispatchVisible = ref(false)

const dash = (v: string | null | undefined) => v || EMPTY

onMounted(async () => {
  // Flow SCR-02: nạp 20 kho cho ④ rồi mới tìm; lỗi nạp kho không chặn danh sách.
  const [whResult] = await Promise.allSettled([fetchWarehouses(), load()])
  if (whResult.status === 'fulfilled') {
    warehouses.value = whResult.value
  } else {
    ElMessage.error(getErrorMessage(whResult.reason))
  }
})
</script>

<template>
  <section class="orders">
    <h2>Danh sách đơn hàng</h2>

    <el-card shadow="never" class="block">
      <el-form label-position="top" class="filters" @submit.prevent="onSearch">
        <el-form-item label="Mã đơn hàng" :error="errors.orderCode" class="f-code">
          <el-input
            v-model="form.orderCode"
            :maxlength="LIMITS.orderCode"
            clearable
            placeholder="VD: DH-2612"
            data-test="order-code"
          />
        </el-form-item>
        <el-form-item label="SĐT NCC / BNH" :error="errors.phone" class="f-phone">
          <el-input
            v-model="form.phone"
            :maxlength="LIMITS.phone"
            clearable
            inputmode="numeric"
            data-test="phone"
          />
        </el-form-item>
        <el-form-item label="Trạng thái" class="f-status">
          <el-select
            v-model="form.statuses"
            multiple
            collapse-tags
            collapse-tags-tooltip
            clearable
            placeholder="Tất cả"
            data-test="statuses"
          >
            <el-option
              v-for="o in statusOptions"
              :key="o.value"
              :value="o.value"
              :label="o.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="Mã kho" class="f-wh">
          <el-select
            v-model="form.warehouseCodes"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            :max-collapse-tags="2"
            clearable
            placeholder="Tất cả kho"
            data-test="warehouses"
          >
            <el-option
              v-for="w in warehouses"
              :key="w.code"
              :value="w.code"
              :label="`${w.code} · ${w.name}`"
            />
          </el-select>
        </el-form-item>
        <el-form-item label=" " class="f-actions">
          <el-button type="primary" native-type="submit" :loading="loading" data-test="search">
            Tìm kiếm
          </el-button>
          <el-button :disabled="loading" data-test="reset" @click="onReset"
            >Xóa điều kiện</el-button
          >
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="block">
      <div class="toolbar">
        <el-button type="success" tag="router-link" to="/orders/new" data-test="create">
          + Tạo đơn
        </el-button>
        <el-button data-test="import" @click="importVisible = true">Import</el-button>
        <el-button type="warning" data-test="dispatch" @click="dispatchVisible = true">
          Điều phối
        </el-button>
        <el-button
          :disabled="!canExportLabels"
          :loading="exporting"
          data-test="labels"
          @click="onExportLabels"
        >
          Xuất nhãn ({{ selectedCount }}/{{ MAX_LABELS }})
        </el-button>
        <span class="total" data-test="total">Tổng: {{ total }} đơn</span>
      </div>

      <el-table
        v-loading="loading"
        :data="items"
        row-key="orderCode"
        empty-text="Không có đơn hàng phù hợp"
        data-test="table"
      >
        <el-table-column width="48" align="center">
          <template #header>
            <el-checkbox
              :model-value="pageAllChecked"
              :indeterminate="pageSomeChecked"
              :disabled="!selectableOnPage.length"
              aria-label="Chọn tất cả trên trang"
              data-test="check-all"
              @change="(v: boolean | string | number) => onToggleAll(Boolean(v))"
            />
          </template>
          <template #default="{ row }: { row: OrderListItem }">
            <el-checkbox
              :model-value="selected.has(row.orderCode)"
              :disabled="!isLabelable(row.status)"
              :aria-label="`Chọn ${row.orderCode}`"
              :data-test="`check-${row.orderCode}`"
              @change="(v: boolean | string | number) => onToggle(row, Boolean(v))"
            />
          </template>
        </el-table-column>
        <el-table-column label="Mã đơn" min-width="150">
          <template #default="{ row }: { row: OrderListItem }">
            <RouterLink :to="`/orders/${row.orderCode}`" class="code">{{
              row.orderCode
            }}</RouterLink>
          </template>
        </el-table-column>
        <el-table-column label="Ngày tạo" min-width="100">
          <template #default="{ row }">{{ formatDateTime(row.createdAt, 'short') }}</template>
        </el-table-column>
        <el-table-column label="Trạng thái" min-width="140">
          <template #default="{ row }">
            <OrderStatusTag :status="row.status as OrderStatusValue" />
          </template>
        </el-table-column>
        <el-table-column label="Mã kho" min-width="70">
          <template #default="{ row }">{{ dash(row.warehouse?.code) }}</template>
        </el-table-column>
        <el-table-column label="Tên kho" min-width="110">
          <template #default="{ row }">{{ dash(row.warehouse?.name) }}</template>
        </el-table-column>
        <el-table-column
          v-for="side in ['supplier', 'receiver'] as const"
          :key="side"
          :label="side === 'supplier' ? 'Nhà cung cấp' : 'Bên nhận hàng'"
          min-width="190"
        >
          <template #default="{ row }: { row: OrderListItem }">
            <div class="party">
              <strong>{{ row[side].name }}</strong>
              <span>{{ row[side].address }}</span>
              <span
                >{{ row[side].phone
                }}<template v-if="row[side].email"> · {{ row[side].email }}</template></span
              >
            </div>
          </template>
        </el-table-column>
        <el-table-column label="Ngày lưu kho" min-width="100">
          <template #default="{ row }">{{ formatDateTime(row.storedAt, 'short') }}</template>
        </el-table-column>
        <el-table-column label="Ngày giao" min-width="100">
          <template #default="{ row }">{{ formatDateTime(row.deliveredAt, 'short') }}</template>
        </el-table-column>
        <el-table-column label="Số lần thất bại" prop="failCount" width="80" align="center" />
        <el-table-column label="Ngày hoàn" min-width="100">
          <template #default="{ row }">{{ formatDateTime(row.returnedAt, 'short') }}</template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pager"
        background
        layout="total, sizes, prev, pager, next"
        :total="total"
        :current-page="page"
        :page-size="size"
        :page-sizes="[...PAGE_SIZES]"
        data-test="pager"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </el-card>

    <ImportDialog v-model="importVisible" @imported="onImported" />
    <DispatchDialog v-model="dispatchVisible" @dispatched="load" />
  </section>
</template>

<style scoped>
.block {
  margin-bottom: 16px;
}
.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 0 16px;
  align-items: flex-end;
}
.f-code,
.f-phone {
  width: 200px;
}
.f-status {
  width: 280px;
}
.f-wh {
  width: 320px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.toolbar a {
  text-decoration: none;
}
.total {
  margin-left: auto;
  color: var(--el-text-color-secondary);
}
.party {
  display: flex;
  flex-direction: column;
  line-height: 1.4;
}
.code {
  color: var(--el-color-primary);
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
</style>
