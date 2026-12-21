/**
 * Ngày giờ theo C-05: `dd/MM/yyyy HH:mm:ss` (danh sách rút gọn `dd/MM/yyyy HH:mm`), luôn theo giờ
 * Việt Nam dù máy người dùng đặt múi giờ khác; ô trống hiển thị "–".
 */
const ZONE = 'Asia/Ho_Chi_Minh'
export const EMPTY = '–'

const formatters = {
  short: new Intl.DateTimeFormat('en-GB', {
    timeZone: ZONE,
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }),
  full: new Intl.DateTimeFormat('en-GB', {
    timeZone: ZONE,
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23',
  }),
}

/** Chuỗi ISO-8601 từ BE → chuỗi hiển thị; `null` hoặc không parse được → "–". */
export function formatDateTime(
  iso: string | null | undefined,
  style: keyof typeof formatters = 'full',
): string {
  if (!iso) return EMPTY
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return EMPTY
  // en-GB cho "30/11/2026, 15:02" → bỏ dấu phẩy.
  return formatters[style].format(date).replace(',', '')
}
