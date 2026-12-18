import { describe, expect, it } from 'vitest'

import { safeRedirect } from '../redirect'

describe('safeRedirect', () => {
  it('giữ đường dẫn nội bộ', () => {
    expect(safeRedirect('/orders/DH-261207-00001?tab=1')).toBe('/orders/DH-261207-00001?tab=1')
  })

  it('chặn open redirect và vòng lặp về /login', () => {
    for (const bad of ['//evil.com', 'https://evil.com', '/\\evil.com', '/login', undefined]) {
      expect(safeRedirect(bad)).toBe('/orders')
    }
  })
})
