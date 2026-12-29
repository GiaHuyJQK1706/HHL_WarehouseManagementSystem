import { fileNameFrom } from '@/utils/download'
import { withJsonBody } from './blob'
import http from './http'
import type { LabelRequest } from './types'

export interface LabelFile {
  file: Blob
  fileName: string
}

/** API-11 `POST /api/labels`: file nhãn, mỗi đơn 1 sheet theo đúng thứ tự `orderCodes`. */
export async function exportLabels(orderCodes: string[]): Promise<LabelFile> {
  const body: LabelRequest = { orderCodes }
  try {
    const res = await http.post<Blob>('/labels', body, { responseType: 'blob' })
    return {
      file: res.data,
      fileName: fileNameFrom(res.headers['content-disposition'], 'Labels.xlsx'),
    }
  } catch (error) {
    throw await withJsonBody(error)
  }
}
