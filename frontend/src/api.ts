export interface SessionProfile {
  subject: string
  roles: string[]
}

export interface DocumentSummary {
  documentId: string
  sizeBytes: number
  classification: number
  publishedAt: string
  owned: boolean
  downloadable: boolean
}

export interface PublishedDocument {
  documentId: string
  versionId: string
  sha256: string
  pages: number
  classification: number
}

export interface DocumentGrant {
  grantId: string
  grantee: string
  grantedAt: string
  expiresAt: string | null
  revokedAt: string | null
  active: boolean
}

export interface VerificationResult {
  verificationId: string
  suspectSha256: string
  verdict: string
  markReading: unknown
  unmatchedMarks: number
  matches: Array<Record<string, unknown>>
  alerts: Array<Record<string, unknown>>
  notice: string
}

export class ApiError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

function isAuthenticationRedirect(response: Response): boolean {
  return response.type === 'opaqueredirect' || response.status === 0 || response.status === 302
    || (response.redirected && new URL(response.url).pathname.startsWith('/auth/'))
}

async function failure(response: Response): Promise<ApiError> {
  let title = `Request failed (${response.status})`
  try {
    const body: unknown = await response.json()
    if (typeof body === 'object' && body !== null && 'title' in body && typeof body.title === 'string') {
      title = body.title
    }
  } catch {
    // Keep the status-only message when the server does not return Problem Details.
  }
  if (response.status === 403) title = 'Your DocTrace account is not allowed to perform this action.'
  if (response.status === 404) title = 'The document was not found or is not available to your account.'
  if (response.status === 503) title = 'DocTrace is not ready. Check its server-side key and scanner configuration.'
  return new ApiError(title, response.status)
}

async function json<T>(response: Response): Promise<T> {
  if (isAuthenticationRedirect(response)) {
    throw new ApiError('Your sign-in session has expired. Sign in again to continue.', 401)
  }
  if (!response.ok) throw await failure(response)
  return (await response.json()) as T
}

async function csrfToken(): Promise<string> {
  const response = await fetch('/api/auth/csrf', {
    credentials: 'same-origin',
    cache: 'no-store',
    headers: { Accept: 'application/json' },
  })
  const body = await json<{ csrfToken: string }>(response)
  return body.csrfToken
}

export async function loadSession(): Promise<SessionProfile | null> {
  const response = await fetch('/api/auth/me', {
    credentials: 'same-origin',
    cache: 'no-store',
    redirect: 'manual',
    headers: { Accept: 'application/json' },
  })
  if (response.type === 'opaqueredirect' || response.status === 0 || response.status === 302 || response.status === 401) {
    return null
  }
  return json<SessionProfile>(response)
}

export async function listDocuments(): Promise<DocumentSummary[]> {
  return json<DocumentSummary[]>(
    await fetch('/api/documents', {
      credentials: 'same-origin',
      cache: 'no-store',
      headers: { Accept: 'application/json' },
    }),
  )
}

export async function publishDocument(file: File, classification: number): Promise<PublishedDocument> {
  const csrf = await csrfToken()
  return json<PublishedDocument>(
    await fetch(`/api/documents?classification=${classification}`, {
      method: 'POST',
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/pdf',
        'X-DocTrace-CSRF': csrf,
      },
      body: file,
    }),
  )
}

export async function downloadDocument(documentId: string): Promise<Blob> {
  const response = await fetch(`/api/documents/${encodeURIComponent(documentId)}/download`, {
    credentials: 'same-origin',
    cache: 'no-store',
    headers: { Accept: 'application/pdf' },
  })
  if (isAuthenticationRedirect(response)) {
    throw new ApiError('Your sign-in session has expired. Sign in again to continue.', 401)
  }
  if (!response.ok) throw await failure(response)
  return response.blob()
}

export async function verifyDocument(file: File): Promise<VerificationResult> {
  const csrf = await csrfToken()
  return json<VerificationResult>(
    await fetch('/api/fingerprint/check', {
      method: 'POST',
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/pdf',
        'X-DocTrace-CSRF': csrf,
      },
      body: file,
    }),
  )
}

export async function listGrants(documentId: string): Promise<DocumentGrant[]> {
  return json<DocumentGrant[]>(
    await fetch(`/api/documents/${encodeURIComponent(documentId)}/grants`, {
      credentials: 'same-origin',
      cache: 'no-store',
      headers: { Accept: 'application/json' },
    }),
  )
}

export async function createGrant(
  documentId: string,
  grantee: string,
  expiresAt: string | null,
): Promise<DocumentGrant> {
  const csrf = await csrfToken()
  return json<DocumentGrant>(
    await fetch(`/api/documents/${encodeURIComponent(documentId)}/grants`, {
      method: 'POST',
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/json',
        'X-DocTrace-CSRF': csrf,
      },
      body: JSON.stringify({ grantee, expiresAt }),
    }),
  )
}

export async function revokeGrant(documentId: string, grantId: string): Promise<void> {
  const csrf = await csrfToken()
  const response = await fetch(
    `/api/documents/${encodeURIComponent(documentId)}/grants/${encodeURIComponent(grantId)}`,
    {
      method: 'DELETE',
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'application/json',
        'X-DocTrace-CSRF': csrf,
      },
    },
  )
  if (isAuthenticationRedirect(response)) {
    throw new ApiError('Your sign-in session has expired. Sign in again to continue.', 401)
  }
  if (!response.ok) throw await failure(response)
}

export async function logout(): Promise<void> {
  const csrf = await csrfToken()
  const body = await json<{ logoutUrl: string }>(
    await fetch('/api/auth/logout', {
      method: 'POST',
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'application/json',
        'X-DocTrace-CSRF': csrf,
      },
    }),
  )
  window.location.assign(body.logoutUrl)
}
