/**
 * Đích sau đăng nhập từ `?redirect=`. Chỉ nhận đường dẫn nội bộ ("/orders?x=1"); "//evil.com",
 * URL tuyệt đối hay "/login" quay về mặc định để tránh open redirect và vòng lặp.
 */
export function safeRedirect(value: unknown, fallback = '/orders'): string {
  if (typeof value !== 'string' || !value.startsWith('/') || value.startsWith('//')) {
    return fallback
  }
  if (value.startsWith('/\\') || value === '/login' || value.startsWith('/login?')) {
    return fallback
  }
  return value
}
