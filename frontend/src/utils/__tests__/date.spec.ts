import { describe, expect, it } from 'vitest'

import { formatDateTime } from '../date'

describe('formatDateTime (C-05)', () => {
  it('hiển thị theo giờ Việt Nam dù BE trả offset khác', () => {
    expect(formatDateTime('2026-11-30T08:02:05Z')).toBe('30/11/2026 15:02:05')
    expect(formatDateTime('2026-11-30T15:02:05+07:00', 'short')).toBe('30/11/2026 15:02')
  })

  it('giờ 0 hiển thị 00, không phải 24', () => {
    expect(formatDateTime('2026-12-01T00:05:00+07:00', 'short')).toBe('01/12/2026 00:05')
  })

  it('trống hoặc sai định dạng → "–"', () => {
    expect(formatDateTime(null)).toBe('–')
    expect(formatDateTime('')).toBe('–')
    expect(formatDateTime('abc')).toBe('–')
  })
})
