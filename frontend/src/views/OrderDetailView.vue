<script setup lang="ts">
// SCR-04 Chi tiết đơn hàng (thiết kế 2.5.6, F-06, API-06); cũng là trang mở từ mã QR trên nhãn
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'

import { fetchOrder } from '@/api/orders'
import type { OrderDetail, PartyDetail } from '@/api/types'
import DeliveryDialog from '@/components/DeliveryDialog.vue'
import OrderStatusTag from '@/components/OrderStatusTag.vue'
import { ORDER_STATUS_META } from '@/constants/orderStatus'
import { getErrorMessage, isClientError } from '@/utils/apiError'
import { EMPTY, formatDateTime } from '@/utils/date'

const props = defineProps<{ orderCode: string }>()

const order = ref<OrderDetail | null>(null)
const loading = ref(false)
/** Lỗi khi tải; `canRetry` = false với lỗi 4xx (SYSS-1100) vì tải lại cũng không khác. */
const failure = ref<{ message: string; canRetry: boolean } | null>(null)

const deliveryVisible = ref(false)

/** Số thứ tự lần tải mới nhất: đổi mã trên URL nhanh thì bỏ response của mã cũ. */
let latestLoad = 0

async function load() {
  const current = ++latestLoad
  loading.value = true
  try {
    const detail = await fetchOrder(props.orderCode)
    if (current !== latestLoad) return
    order.value = detail
    failure.value = null
  } catch (error) {
    if (current !== latestLoad) return
    const message = getErrorMessage(error)
    const canRetry = !isClientError(error)
    order.value = null
    failure.value = { message, canRetry }
    if (canRetry) ElMessage.error(message) // lỗi hệ thống: toast (C-09)
  } finally {
    if (current === latestLoad) loading.value = false
  }
}

// Vue Router dùng lại component khi chỉ đổi :orderCode, nên theo dõi prop thay cho onMounted.
watch(
  () => props.orderCode,
  () => {
    deliveryVisible.value = false // POP-02 đang mở là của đơn cũ, không để xác nhận nhầm đơn mới
    load()
  },
  { immediate: true },
)

interface InfoCard {
  title: string
  /** Rỗng thì hiện `empty`. */
  rows: [label: string, value: string | number][]
  empty?: string
}

const partyRows = (p: PartyDetail): InfoCard['rows'] => [
  ['Tên', p.name],
  ['Địa chỉ', p.address],
  ['Số điện thoại', p.phone],
  ['Email', p.email || EMPTY],
]

/** Nội dung 4 khối ③–⑥, cùng một kiểu trình bày nhãn – giá trị. */
const cards = computed<InfoCard[]>(() => {
  const o = order.value
  if (!o) return []
  return [
    {
      title: 'Thông tin đơn hàng',
      rows: [
        ['Mã đơn hàng', o.orderCode],
        ['Ngày tạo đơn', formatDateTime(o.createdAt)],
        ['Trạng thái', `${o.status} · ${ORDER_STATUS_META[o.status].label}`],
        ['Ngày giao hàng', formatDateTime(o.deliveredAt)],
        ['Số lần thất bại', o.failCount],
        ['Ngày hoàn hàng', formatDateTime(o.returnedAt)],
      ],
    },
    {
      title: 'Thông tin lưu kho',
      rows: o.warehouse
        ? [
            ['Mã kho', o.warehouse.code],
            ['Tên kho', o.warehouse.name],
            ['Địa chỉ kho', o.warehouse.address],
            ['Ngày lưu kho', formatDateTime(o.storedAt)],
          ]
        : [],
      empty: 'Chưa điều phối',
    },
    { title: 'Nhà cung cấp', rows: partyRows(o.supplier) },
    { title: 'Bên nhận hàng', rows: partyRows(o.receiver) },
  ]
})
</script>

<template>
  <section v-loading="loading" class="detail">
    <!-- Đơn không tồn tại (SYSS-1100) hoặc không tải được -->
    <el-result v-if="failure" icon="error" :title="failure.message" data-test="failure">
      <template #extra>
        <el-button v-if="failure.canRetry" type="primary" data-test="retry" @click="load">
          Thử lại
        </el-button>
        <el-button tag="router-link" to="/orders" data-test="to-list">Về danh sách</el-button>
      </template>
    </el-result>

    <template v-else-if="order">
      <div class="heading">
        <!-- ① Điều kiện tìm nằm trong store nên về danh sách vẫn giữ nguyên (NV-02) -->
        <el-button tag="router-link" to="/orders" data-test="back">‹ Quay lại</el-button>
        <h2>
          Chi tiết đơn hàng <span class="code">{{ order.orderCode }}</span>
        </h2>
        <OrderStatusTag :status="order.status" />
        <el-button
          type="primary"
          class="confirm"
          :disabled="!order.canConfirmDelivery"
          data-test="confirm"
          @click="deliveryVisible = true"
        >
          Xác nhận giao hàng
        </el-button>
      </div>

      <div class="grid">
        <el-card v-for="card in cards" :key="card.title" shadow="never" data-test="card">
          <h3>{{ card.title }}</h3>
          <dl v-if="card.rows.length">
            <template v-for="[label, value] in card.rows" :key="label">
              <dt>{{ label }}</dt>
              <dd>{{ value }}</dd>
            </template>
          </dl>
          <span v-else class="empty">{{ card.empty }}</span>
        </el-card>
      </div>

      <el-card shadow="never">
        <h3>Lịch sử đơn hàng (mới nhất trước)</h3>
        <el-table :data="order.histories" data-test="histories">
          <el-table-column label="Thời gian" min-width="150">
            <template #default="{ row }">{{ formatDateTime(row.performedAt, 'short') }}</template>
          </el-table-column>
          <el-table-column label="Trạng thái" min-width="160">
            <template #default="{ row }"><OrderStatusTag :status="row.status" /></template>
          </el-table-column>
          <el-table-column label="Mã kho" prop="warehouseCode" min-width="90" />
          <el-table-column label="Lý do giao thất bại" min-width="320">
            <template #default="{ row }">
              <template v-if="row.failReason">
                {{ row.failReason.code }} – {{ row.failReason.description }}
              </template>
            </template>
          </el-table-column>
          <el-table-column label="Người thực hiện" prop="performedBy" min-width="140" />
        </el-table>
      </el-card>

      <!-- ② POP-02. key: mỗi đơn 1 popup riêng, request của đơn cũ về muộn không đụng đơn mới -->
      <DeliveryDialog
        :key="order.orderCode"
        v-model="deliveryVisible"
        :order-code="order.orderCode"
        @changed="load"
      />
    </template>
  </section>
</template>

<style scoped>
.detail {
  min-height: 240px; /* chỗ cho vòng xoay khi chưa có dữ liệu */
}
.detail a {
  text-decoration: none;
}
.heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
h2 {
  margin: 0;
}
.code {
  color: var(--el-color-primary);
}
.confirm {
  margin-left: auto;
}
/* Trang mở từ điện thoại khi quét QR: màn hẹp thì xếp 1 cột. */
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 420px), 1fr));
  gap: 16px;
  margin-bottom: 16px;
}
h3 {
  margin: 0 0 12px;
  font-size: 16px;
}
dl {
  display: grid;
  grid-template-columns: 130px 1fr;
  gap: 8px 12px;
  margin: 0;
  font-size: 14px;
}
dt,
.empty {
  color: var(--el-text-color-secondary);
}
dd {
  margin: 0;
  overflow-wrap: anywhere;
}
</style>
