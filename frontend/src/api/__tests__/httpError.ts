import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'

/** Body JSON của BE khi request đặt `responseType: 'blob'`. */
export const json = (body: unknown) =>
  new Blob([JSON.stringify(body)], { type: 'application/json' })

/** Lỗi axios có response, giống lúc BE trả 4xx / 5xx. */
export function httpError(status: number, data: unknown, headers: Record<string, string> = {}) {
  const config = { headers: new AxiosHeaders() }
  const response = { status, data, headers, config, statusText: '' } as AxiosResponse
  return new AxiosError(String(status), undefined, undefined, undefined, response)
}
