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

/** 1 bên (NCC hoặc BNH) trên form, giữ dạng chuỗi như BE `PartyInput` để không mất số 0 đầu/độ chính xác. */
export interface PartyForm {
  name: string
  address: string
  phone: string
  email: string
  latitude: string
  longitude: string
}

export type PartyFieldName = keyof PartyForm

export const PARTY_FIELDS: readonly PartyFieldName[] = [
  'name',
  'address',
  'phone',
  'email',
  'latitude',
  'longitude',
]

/** Kiểm 1 field, trả mã SYSS hoặc `null`. */
export function checkPartyField(field: PartyFieldName, value: Value): string | null {
  switch (field) {
    case 'name':
      return checkText(value, LIMITS.name)
    case 'address':
      return checkText(value, LIMITS.address)
    case 'phone':
      return checkPhone(value)
    case 'email':
      return checkEmail(value)
    case 'latitude':
      return checkCoordinate(value, 90)
    case 'longitude':
      return checkCoordinate(value, 180)
  }
}

/**
 * Kiểm cả 1 bên như BE `OrderInputValidator.validateParty`: trả `{ field: "SYSS-xxxx: nội dung" }`
 * cho các field lỗi (C-01), rỗng nếu hợp lệ.
 */
export function validateParty(party: PartyForm): Partial<Record<PartyFieldName, string>> {
  const errors: Partial<Record<PartyFieldName, string>> = {}
  for (const field of PARTY_FIELDS) {
    const code = checkPartyField(field, party[field])
    if (code) errors[field] = formatError(code)
  }
  return errors
}
