import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'

import OrderStatusTag from '../OrderStatusTag.vue'

describe('OrderStatusTag', () => {
  it('hiển thị mã, tên trạng thái và màu đỏ cho đơn giao thất bại', () => {
    const wrapper = mount(OrderStatusTag, {
      props: { status: 3 },
      global: { plugins: [ElementPlus] },
    })

    expect(wrapper.text()).toBe('3 · Giao thất bại')
    expect(wrapper.find('.el-tag--danger').exists()).toBe(true)
  })
})
