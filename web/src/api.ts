import { getState, setState } from './store'

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string, public extra: Record<string, unknown> = {}) {
    super(message)
  }
}

type Opts = { method?: string; body?: unknown; form?: FormData; raw?: boolean }

/** Calls the server. Throws ApiError (status 0 = network). A 401 signs the user out. */
export async function api<T = any>(path: string, opts: Opts = {}): Promise<T> {
  const { token, lang } = getState()
  const headers: Record<string, string> = { 'Accept-Language': lang }
  if (token) headers.Authorization = `Bearer ${token}`
  let body: BodyInit | undefined
  if (opts.form) body = opts.form
  else if (opts.body !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(opts.body)
  }
  let r: Response
  try {
    r = await fetch(path, { method: opts.method || (body ? 'POST' : 'GET'), headers, body })
  } catch {
    throw new ApiError(0, 'network', lang === 'fa' ? 'ارتباط با سرور برقرار نشد.' : 'Could not reach the server.')
  }
  if (r.status === 401 && token && path !== '/api/auth/login') {
    setState({ token: null, user: null })
  }
  if (!r.ok) {
    let data: any = {}
    try { data = await r.json() } catch { /* not JSON */ }
    throw new ApiError(r.status, data.code || 'error', data.message || r.statusText, data)
  }
  if (opts.raw) return r as unknown as T
  return r.status === 204 ? (undefined as T) : r.json()
}
