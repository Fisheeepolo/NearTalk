export interface Capabilities {
  service: string
  version: string
  relay: {
    enabled: boolean
    inviteTtlSec: number
    sessionMaxSec: number
    idleTimeoutSec: number
    maxFrameBytes: number
  }
  translation: {
    enabled: boolean
    available: boolean
    engine: string
    provider: string
    languages: string[]
    maxTextBytes: number
    timeoutMs: number
  }
}

export interface TranslationResponse {
  requestId: string
  text: string
  source: string
  target: string
  engine: string
  elapsedMs: number
}

export interface ApiErrorBody {
  code: string
  message: string
  retryable: boolean
  requestId?: string
}

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    public readonly retryable: boolean,
    message?: string
  ) {
    super(message || code)
    this.name = 'ApiError'
  }
}

export function resolveApiBase(): string {
  const configured = (import.meta.env.VITE_API_BASE as string | undefined)?.trim()
  if (configured) return configured.replace(/\/$/, '')
  // Same-origin deployment under /neartalk/ -> /neartalk/api
  const basePath = location.pathname.replace(/\/[^/]*$/, '')
  return `${location.origin}${basePath}/api`
}

export function resolveRelayWsUrl(apiBase = resolveApiBase()): string {
  const url = new URL(`${apiBase}/v1/relay`, location.href)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.toString()
}

export async function fetchCapabilities(
  apiBase = resolveApiBase(),
  timeoutMs = 5000
): Promise<Capabilities> {
  const ctrl = new AbortController()
  const timer = setTimeout(() => ctrl.abort(), timeoutMs)
  try {
    const res = await fetch(`${apiBase}/v1/capabilities`, {
      method: 'GET',
      cache: 'no-store',
      signal: ctrl.signal,
    })
    if (!res.ok) throw new ApiError(res.status, 'CAPABILITIES_ERROR', true)
    return (await res.json()) as Capabilities
  } finally {
    clearTimeout(timer)
  }
}

export async function translateOnline(params: {
  apiBase?: string
  serviceToken?: string
  samePhone?: boolean
  requestId: string
  source: string
  target: string
  text: string
  consent: boolean
  timeoutMs?: number
  signal?: AbortSignal
}): Promise<TranslationResponse> {
  const apiBase = params.apiBase || resolveApiBase()
  const ctrl = new AbortController()
  const onAbort = () => ctrl.abort()
  params.signal?.addEventListener('abort', onAbort)
  const timer = setTimeout(() => ctrl.abort(), params.timeoutMs ?? 9000)
  try {
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
    }
    if (params.serviceToken) {
      headers['Authorization'] = `Bearer ${params.serviceToken}`
    } else if (params.samePhone) {
      headers['X-NearTalk-Mode'] = 'same-phone'
    }
    const res = await fetch(`${apiBase}/v1/translations`, {
      method: 'POST',
      cache: 'no-store',
      headers,
      body: JSON.stringify({
        requestId: params.requestId,
        source: params.source,
        target: params.target,
        text: params.text,
        consent: params.consent,
      }),
      signal: ctrl.signal,
    })
    const data = await res.json().catch(() => null)
    if (!res.ok) {
      const err = (data || {}) as Partial<ApiErrorBody>
      throw new ApiError(
        res.status,
        err.code || 'TRANSLATION_ERROR',
        Boolean(err.retryable ?? res.status >= 500),
        err.message
      )
    }
    return data as TranslationResponse
  } catch (err) {
    if (err instanceof ApiError) throw err
    if (err instanceof DOMException && err.name === 'AbortError') {
      if (params.signal?.aborted) throw err
      throw new ApiError(504, 'TRANSLATION_TIMEOUT', true, 'Translation request timed out')
    }
    throw new ApiError(503, 'NETWORK_ERROR', true, 'Network error')
  } finally {
    clearTimeout(timer)
    params.signal?.removeEventListener('abort', onAbort)
  }
}
