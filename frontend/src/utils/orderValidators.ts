import type { FormItemRule } from 'element-plus'

import { formatError } from '@/constants/errorCodes'

/**
 * Quy tắc validate NCC/BNH (thiết kế 2.5.4), giống hệt BE `OrderInputValidator` để form báo lỗi
 * trước khi gọi API. BE vẫn kiểm tra lại; mỗi hàm trả mã SYSS hoặc `null` nếu hợp lệ.
 */

export const LIMITS = { name: 50, address: 200, phone: 11, email: 50, scale: 15 } as const

const DIGITS = /^[0-9]+$/
const EMAIL = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+$/
/** Số thập phân dấu chấm, có thể có dấu; tách nhóm: dấu, phần nguyên, phần lẻ. */
const DECIMAL = /^([+-]?)([0-9]+)(?:\.([0-9]+))?$/

type Value = string | number | null | undefined

const text = (v: Value): string => (v == null ? '' : String(v).trim())

/** Đếm theo ký tự (code point) như VARCHAR của PostgreSQL, không theo UTF-16. */
const length = (s: string): number => [...s].length

export function checkText(value: Value, max: number): string | null {
  const v = text(value)
  if (!v) return 'SYSS-0011'
  return length(v) > max ? 'SYSS-0003' : null
}

export function checkPhone(value: Value): string | null {
  const v = text(value)
  if (!v) return 'SYSS-0011'
  if (!DIGITS.test(v)) return 'SYSS-0004'
  return v.length > LIMITS.phone ? 'SYSS-0003' : null
}

/** Email không bắt buộc. */
export function checkEmail(value: Value): string | null {
  const v = text(value)
  if (!v) return null
  if (!EMAIL.test(v)) return 'SYSS-0005'
  return length(v) > LIMITS.email ? 'SYSS-0003' : null
}

/**
 * Vĩ độ (limit 90) / kinh độ (limit 180). So sánh trên chuỗi, không qua `Number`, vì
 * `Number('90.000000000000001') === 90` sẽ bỏ lọt lỗi vượt biên.
 */
export function checkCoordinate(value: Value, limit: 90 | 180): string | null {
  const v = text(value)
  if (!v) return 'SYSS-0011'
  const m = DECIMAL.exec(v)
  if (!m) return 'SYSS-0005'
  const [, sign, intPart = '', fraction = ''] = m
  if (fraction.length > LIMITS.scale) return 'SYSS-0005'
  const int = Number(intPart) // phần nguyên ngắn, Number đủ chính xác
  const beyond = int > limit || (int === limit && /[1-9]/.test(fraction))
  if (!beyond) return null
  return sign === '-' ? 'SYSS-0006' : 'SYSS-0007'
}

/** Bọc 1 hàm kiểm tra thành rule Element Plus, message dạng "SYSS-0011: Thông tin bắt buộc nhập" (C-01). */
function rule(check: (v: Value) => string | null): FormItemRule {
  return {
    trigger: 'blur',
    validator: (_rule, value: Value, callback) => {
      const code = check(value)
      callback(code ? new Error(formatError(code)) : undefined)
    },
  }
}

/** Rule cho 1 bên (NCC hoặc BNH), dùng: `rules = { supplier: ..., ... }` theo `prop` của form. */
export function partyRules(): Record<
  'name' | 'address' | 'phone' | 'email' | 'latitude' | 'longitude',
  FormItemRule[]
> {
  return {
    name: [rule((v) => checkText(v, LIMITS.name))],
    address: [rule((v) => checkText(v, LIMITS.address))],
    phone: [rule(checkPhone)],
    email: [rule(checkEmail)],
    latitude: [rule((v) => checkCoordinate(v, 90))],
    longitude: [rule((v) => checkCoordinate(v, 180))],
  }
}
