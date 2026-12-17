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
  return readJson(response, schema)
}

interface ChangeOptions {
  /** The session's (or registration's) CSRF token; the API requires it on changes. */
  csrfToken?: string
  signal?: AbortSignal
}

/**
 * POST a JSON body and validate the JSON answer against a schema.
 * The API accepts changes only as JSON from the shop's own origin, with the cookie it set.
 */
export function postJson<T>(
  path: string,
  payload: unknown,
  schema: Parser<T>,
  options: ChangeOptions = {},
): Promise<T> {
  return sendJson('POST', path, payload, schema, options)
}

/** Like {@link postJson}, for the changes the API takes as PATCH or PUT. */
export async function sendJson<T>(
  method: 'POST' | 'PATCH' | 'PUT' | 'DELETE',
  path: string,
  payload: unknown,
  schema: Parser<T>,
  { csrfToken, signal }: ChangeOptions = {},
): Promise<T> {
  const response = await fetch(path, {
    method,
    headers: {
      accept: 'application/json',
      'content-type': 'application/json',
      ...(csrfToken ? { 'x-csrf-token': csrfToken } : {}),
    },
    body: JSON.stringify(payload),
    credentials: 'same-origin',
    signal,
  })
  return readJson(response, schema)
}

async function readJson<T>(response: Response, schema: Parser<T>): Promise<T> {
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
