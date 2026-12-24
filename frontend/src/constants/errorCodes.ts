/** Bảng mã SYSS (thiết kế 2.6.3), dùng khi BE không trả message hoặc mất kết nối. */
export const ERROR_MESSAGES: Record<string, string> = {
  'SYSS-0001': 'Thành công',
  'SYSS-0002': 'Thất bại',
  'SYSS-0003': 'Chuỗi vượt quá số ký tự',
  'SYSS-0004': 'Chuỗi chỉ bao gồm số',
  'SYSS-0005': 'Thông tin không đúng định dạng',
  'SYSS-0006': 'Số nhỏ hơn giá trị tối thiểu',
  'SYSS-0007': 'Số vượt quá giá trị tối đa',
  'SYSS-0008': 'Thiếu thông tin thời gian bắt đầu',
  'SYSS-0009': 'Thiếu thông tin thời gian kết thúc',
  'SYSS-0010': 'Giá trị vượt quá quy định',
  'SYSS-0011': 'Thông tin bắt buộc nhập',
  'SYSS-0012': 'File không đúng định dạng/mẫu',
  'SYSS-0013': 'Thời gian bắt đầu lớn hơn thời gian kết thúc',
  'SYSS-0014': 'Đơn hàng không ở trạng thái cho phép xuất nhãn',
  'SYSS-1100': 'Đơn hàng không tồn tại trong hệ thống',
  'SYSS-1101': 'Đơn hàng không ở trạng thái xác nhận',
  'SYSS-2000': 'Tên tài khoản không tồn tại trong hệ thống',
  'SYSS-2001': 'Thông tin đăng nhập chưa chính xác',
}

/**
 * Chuỗi hiển thị theo C-01: `SYSS-xxxx: <nội dung>`. Dùng `message` của BE nếu có (SYSS-0010 đã
 * thay tham số), không thì lấy từ bảng mã.
 */
export function formatError(code: string, message?: string | null): string {
  const text = message || ERROR_MESSAGES[code] || ERROR_MESSAGES['SYSS-0002']!
  return `${code}: ${text}`
}
