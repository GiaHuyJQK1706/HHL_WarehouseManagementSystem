/** Lưu file BE trả về bằng thẻ `<a download>` tạm (nhãn, report, file lỗi import đều dùng). */
export function saveBlob(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
  // Thu hồi muộn: một số trình duyệt đọc URL sau khi click() đã trả về.
  setTimeout(() => URL.revokeObjectURL(url), 10_000)
}

/** Tên file trong `Content-Disposition: attachment; filename="..."`; không có thì dùng `fallback`. */
export function fileNameFrom(contentDisposition: unknown, fallback: string): string {
  const match = /filename="([^"]+)"/.exec(String(contentDisposition ?? ''))
  return match?.[1] ?? fallback
}
