import { describe, expect, it } from 'vitest'

import { checkCoordinate, checkEmail, checkPhone, checkText, partyRules } from '../orderValidators'

describe('orderValidators (cùng quy tắc với BE OrderInputValidator)', () => {
  it('tên/địa chỉ: bắt buộc và giới hạn độ dài', () => {
    expect(checkText('  ', 50)).toBe('SYSS-0011')
    expect(checkText('a'.repeat(50), 50)).toBeNull()
    expect(checkText('a'.repeat(51), 50)).toBe('SYSS-0003')
    expect(checkText('😀'.repeat(50), 50)).toBeNull()
  })

  it('SĐT: chỉ số, tối đa 11, giữ số 0 đầu', () => {
    expect(checkPhone('')).toBe('SYSS-0011')
    expect(checkPhone('09a1234567')).toBe('SYSS-0004')
    expect(checkPhone('012345678901')).toBe('SYSS-0003')
    expect(checkPhone('09123456789')).toBeNull()
  })

  it('email: không bắt buộc, đúng định dạng, tối đa 50', () => {
    expect(checkEmail('')).toBeNull()
    expect(checkEmail('abc.gmail.com')).toBe('SYSS-0005')
    expect(checkEmail('a'.repeat(41) + '@mail.com')).toBeNull()
    expect(checkEmail('a'.repeat(42) + '@mail.com')).toBe('SYSS-0003')
  })

  it('tọa độ: biên ±90/±180 chính xác tới 15 chữ số thập phân', () => {
    expect(checkCoordinate('', 90)).toBe('SYSS-0011')
    expect(checkCoordinate('abc', 90)).toBe('SYSS-0005')
    expect(checkCoordinate('-90.000000000000000', 90)).toBeNull()
    expect(checkCoordinate('-90.000000000000001', 90)).toBe('SYSS-0006')
    expect(checkCoordinate('90.000000000000001', 90)).toBe('SYSS-0007')
    expect(checkCoordinate('180', 180)).toBeNull()
    expect(checkCoordinate('-180.000000000000001', 180)).toBe('SYSS-0006')
    expect(checkCoordinate('21.0000000000000001', 90)).toBe('SYSS-0005')
    expect(checkCoordinate(105.8133, 180)).toBeNull()
  })

  it('rule Element Plus trả message theo mã SYSS', () => {
    const validator = partyRules().phone[0]!.validator!
    const errors: (Error | undefined)[] = []
    validator({}, '09a', (e?: string | Error) => errors.push(e as Error | undefined), {}, {})
    validator({}, '0912', (e?: string | Error) => errors.push(e as Error | undefined), {}, {})

    expect(errors[0]?.message).toBe('SYSS-0004: Chuỗi chỉ bao gồm số')
    expect(errors[1]).toBeUndefined()
  })
})
