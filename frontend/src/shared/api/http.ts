/** Error returned by the API or raised when a response does not match its contract. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string

  constructor(status: number, code: string, message = code) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

interface Parser<T> {
  parse(value: unknown): T
}

/**
 * GET a JSON resource and validate it against a schema.
 * Every response crosses this boundary, so the rest of the app can trust its types.
 */
export async function getJson<T>(
  path: string,
  schema: Parser<T>,
  signal?: AbortSignal,
): Promise<T> {
  const response = await fetch(path, {
    headers: { accept: 'application/json' },
    credentials: 'same-origin',
    signal,
  })
  const body: unknown = await response.json().catch(() => null)
  if (!response.ok) {
    const code = readErrorCode(body) ?? 'REQUEST_FAILED'
    throw new ApiError(response.status, code)
  }
  try {
    return schema.parse(body)
  } catch {
    throw new ApiError(response.status, 'INVALID_RESPONSE')
  }
}

function readErrorCode(body: unknown): string | null {
  if (typeof body !== 'object' || body === null) return null
  const error = (body as { error?: unknown }).error
  if (typeof error === 'string') return error
  if (typeof error === 'object' && error !== null) {
    const code = (error as { code?: unknown }).code
    if (typeof code === 'string') return code
  }
  return null
}
