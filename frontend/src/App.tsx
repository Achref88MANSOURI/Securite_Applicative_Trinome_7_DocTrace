import { useCallback, useEffect, useState, type FormEvent } from 'react'
import {
  ApiError,
  createGrant,
  downloadDocument,
  listDocuments,
  listGrants,
  loadSession,
  logout,
  publishDocument,
  revokeGrant,
  verifyDocument,
  type DocumentGrant,
  type DocumentSummary,
  type SessionProfile,
  type VerificationResult,
} from './api'
import './App.css'

function messageOf(error: unknown): string {
  return error instanceof Error ? error.message : 'The request could not be completed.'
}

function reportOperationError(error: unknown, onSessionExpired: () => void, setError: (message: string) => void) {
  if (error instanceof ApiError && error.status === 401) {
    onSessionExpired()
    return
  }
  setError(messageOf(error))
}

function App() {
  const [profile, setProfile] = useState<SessionProfile | null>(null)
  const [sessionError, setSessionError] = useState<string | null>(null)
  const [loadingSession, setLoadingSession] = useState(true)
  const [sessionAttempt, setSessionAttempt] = useState(0)
  const handleSessionExpired = useCallback(() => {
    setProfile(null)
    setLoadingSession(true)
    setSessionAttempt((attempt) => attempt + 1)
  }, [])

  useEffect(() => {
    let active = true
    loadSession()
      .then((session) => {
        if (!active) return
        setProfile(session)
        setSessionError(null)
      })
      .catch((error: unknown) => {
        if (active) setSessionError(messageOf(error))
      })
      .finally(() => {
        if (active) setLoadingSession(false)
      })
    return () => {
      active = false
    }
  }, [sessionAttempt])

  if (loadingSession) {
    return <main className="center-state"><p>Checking your DocTrace session…</p></main>
  }

  if (sessionError) {
    return (
      <main className="center-state">
        <div className="state-card">
          <span className="eyebrow">SESSION CHECK</span>
          <h1>We could not check your session</h1>
          <p className="error-message">{sessionError}</p>
          <button className="button button-primary" onClick={() => {
            setLoadingSession(true)
            setSessionAttempt((attempt) => attempt + 1)
          }}>
            Try again
          </button>
          <a className="text-link" href="/api/auth/login">Continue to sign in</a>
        </div>
      </main>
    )
  }

  if (!profile || window.location.pathname === '/login') {
    return <LoginPage />
  }

  return <Dashboard profile={profile} onSessionExpired={handleSessionExpired} />
}

function LoginPage() {
  return (
    <main className="login-layout">
      <section className="login-card">
        <div className="brand-mark" aria-hidden="true">D</div>
        <span className="eyebrow">SECURE DOCUMENT TRACEABILITY</span>
        <h1>Welcome to DocTrace</h1>
        <p>Sign in with your organization account to publish, access, or verify protected documents.</p>
        <a className="button button-primary button-wide" href="/api/auth/login">
          Sign in with Keycloak
        </a>
        <p className="login-note">Authentication is handled by your organization’s identity provider.</p>
      </section>
    </main>
  )
}

interface DashboardProps {
  profile: SessionProfile
  onSessionExpired: () => void
}

function Dashboard({ profile, onSessionExpired }: DashboardProps) {
  const [documents, setDocuments] = useState<DocumentSummary[]>([])
  const [documentsLoading, setDocumentsLoading] = useState(true)
  const [documentsError, setDocumentsError] = useState<string | null>(null)
  const [operationError, setOperationError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [classification, setClassification] = useState(2)
  const [publishFile, setPublishFile] = useState<File | null>(null)
  const [verifyFile, setVerifyFile] = useState<File | null>(null)
  const [verification, setVerification] = useState<VerificationResult | null>(null)
  const [accessDocumentId, setAccessDocumentId] = useState<string | null>(null)
  const [grants, setGrants] = useState<DocumentGrant[]>([])
  const [grantee, setGrantee] = useState('')
  const [grantExpiry, setGrantExpiry] = useState('')

  const roles = new Set(profile.roles)
  const canPublish = roles.has('PUBLISHER')
  const canVerify = roles.has('AUDITOR')
  const canDownload = roles.has('READER') || canPublish

  const refreshDocuments = useCallback(async () => {
    setDocumentsLoading(true)
    setDocumentsError(null)
    try {
      setDocuments(await listDocuments())
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        onSessionExpired()
        return
      }
      setDocumentsError(messageOf(error))
    } finally {
      setDocumentsLoading(false)
    }
  }, [onSessionExpired])

  useEffect(() => {
    let active = true
    listDocuments()
      .then((items) => {
        if (active) setDocuments(items)
      })
      .catch((error: unknown) => {
        if (!active) return
        if (error instanceof ApiError && error.status === 401) {
          onSessionExpired()
          return
        }
        setDocumentsError(messageOf(error))
      })
      .finally(() => {
        if (active) setDocumentsLoading(false)
      })
    return () => {
      active = false
    }
  }, [onSessionExpired])

  async function handlePublish(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!publishFile) {
      setOperationError('Choose a PDF to publish.')
      return
    }
    setBusy(true)
    setOperationError(null)
    setNotice(null)
    try {
      const published = await publishDocument(publishFile, classification)
      setNotice(`Published document ${published.documentId}. Give yourself or another configured user an explicit grant before downloading a marked copy.`)
      setPublishFile(null)
      await refreshDocuments()
    } catch (error) {
      reportOperationError(error, onSessionExpired, setOperationError)
    } finally {
      setBusy(false)
    }
  }

  async function handleVerify(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!verifyFile) {
      setOperationError('Choose a suspect PDF to verify.')
      return
    }
    setBusy(true)
    setOperationError(null)
    setNotice(null)
    setVerification(null)
    try {
      setVerification(await verifyDocument(verifyFile))
    } catch (error) {
      reportOperationError(error, onSessionExpired, setOperationError)
    } finally {
      setBusy(false)
    }
  }

  async function handleDownload(document: DocumentSummary) {
    setBusy(true)
    setOperationError(null)
    try {
      const file = await downloadDocument(document.documentId)
      const url = URL.createObjectURL(file)
      const link = window.document.createElement('a')
      link.href = url
      link.download = `doctrace-${document.documentId.slice(0, 8)}.pdf`
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (error) {
      reportOperationError(error, onSessionExpired, setOperationError)
    } finally {
      setBusy(false)
    }
  }

  async function openAccessManager(documentId: string) {
    if (accessDocumentId === documentId) {
      setAccessDocumentId(null)
      setGrants([])
      return
    }
    setAccessDocumentId(documentId)
    setGrants([])
    setOperationError(null)
    try {
      setGrants(await listGrants(documentId))
    } catch (error) {
      reportOperationError(error, onSessionExpired, setOperationError)
    }
  }

  async function handleGrant(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!accessDocumentId || !grantee.trim()) {
      setOperationError('Enter the OIDC subject of a configured reader or publisher.')
      return
    }
    setBusy(true)
    setOperationError(null)
    setNotice(null)
    try {
      const expiry = grantExpiry ? new Date(grantExpiry).toISOString() : null
      await createGrant(accessDocumentId, grantee.trim(), expiry)
      setGrantee('')
      setGrantExpiry('')
      setNotice('Document access granted.')
      setGrants(await listGrants(accessDocumentId))
      await refreshDocuments()
    } catch (error) {
      reportOperationError(error, onSessionExpired, setOperationError)
    } finally {
      setBusy(false)
    }
  }

  async function handleRevoke(documentId: string, grantId: string) {
    setBusy(true)
    setOperationError(null)
    try {
      await revokeGrant(documentId, grantId)
      setGrants(await listGrants(documentId))
      await refreshDocuments()
      setNotice('Document grant revoked.')
    } catch (error) {
      reportOperationError(error, onSessionExpired, setOperationError)
    } finally {
      setBusy(false)
    }
  }

  async function handleLogout() {
    setBusy(true)
    setOperationError(null)
    try {
      await logout()
    } catch (error) {
      reportOperationError(error, onSessionExpired, setOperationError)
      setBusy(false)
    }
  }

  return (
    <div className="app-shell">
      <header className="topbar">
        <a className="wordmark" href="/" aria-label="DocTrace home">
          <span className="brand-mark brand-mark-small" aria-hidden="true">D</span>
          <span>DocTrace</span>
        </a>
        <div className="identity">
          <span className="identity-subject" title={profile.subject}>{profile.subject}</span>
          <button className="button button-quiet" onClick={handleLogout} disabled={busy}>Sign out</button>
        </div>
      </header>

      <main className="dashboard">
        <section className="welcome-row">
          <div>
            <span className="eyebrow">YOUR WORKSPACE</span>
            <h1>Document dashboard</h1>
            <p>Manage protected documents using your assigned DocTrace permissions.</p>
          </div>
          <div className="role-list" aria-label="Your roles">
            {profile.roles.length > 0
              ? profile.roles.map((role) => <span className="role-chip" key={role}>{role}</span>)
              : <span className="role-chip role-chip-muted">No DocTrace roles</span>}
          </div>
        </section>

        {operationError && <div className="notice notice-error" role="alert">{operationError}</div>}
        {notice && <div className="notice notice-success" role="status">{notice}</div>}

        <div className="action-grid">
          {canPublish && (
            <section className="panel">
              <div className="panel-heading">
                <span className="panel-icon" aria-hidden="true">+</span>
                <div><h2>Publish a document</h2><p>Upload an admitted PDF and choose its classification.</p></div>
              </div>
              <form className="action-form" onSubmit={handlePublish}>
                <label>
                  PDF document
                  <input type="file" accept="application/pdf,.pdf" onChange={(event) => setPublishFile(event.target.files?.[0] ?? null)} />
                </label>
                <label>
                  Classification level
                  <select value={classification} onChange={(event) => setClassification(Number(event.target.value))}>
                    {Array.from({ length: 9 }, (_, index) => index + 1).map((level) => (
                      <option value={level} key={level}>Level {level}</option>
                    ))}
                  </select>
                </label>
                <button className="button button-primary" disabled={busy}>{busy ? 'Working…' : 'Publish PDF'}</button>
              </form>
            </section>
          )}

          {canVerify && (
            <section className="panel">
              <div className="panel-heading">
                <span className="panel-icon panel-icon-blue" aria-hidden="true">✓</span>
                <div><h2>Verify a suspect document</h2><p>Check a PDF for DocTrace marks and integrity signals.</p></div>
              </div>
              <form className="action-form" onSubmit={handleVerify}>
                <label>
                  Suspect PDF
                  <input type="file" accept="application/pdf,.pdf" onChange={(event) => setVerifyFile(event.target.files?.[0] ?? null)} />
                </label>
                <button className="button button-secondary" disabled={busy}>{busy ? 'Working…' : 'Verify PDF'}</button>
              </form>
              {verification && (
                <div className="result-card" role="status">
                  <div className="result-title">Verification result: {verification.verdict}</div>
                  <p>{verification.notice}</p>
                  <details>
                    <summary>Technical details</summary>
                    <pre>{JSON.stringify(verification, null, 2)}</pre>
                  </details>
                </div>
              )}
            </section>
          )}
        </div>

        {!canPublish && !canVerify && (
          <div className="notice notice-info">
            Your session is authenticated, but this account has no publishing or auditor role. Available documents appear below when you have reader access.
          </div>
        )}

        <section className="panel documents-panel">
          <div className="panel-heading documents-heading">
            <div><h2>Documents</h2><p>Owned documents and documents explicitly shared with you.</p></div>
            <button className="button button-quiet" onClick={() => void refreshDocuments()} disabled={documentsLoading}>
              {documentsLoading ? 'Refreshing…' : 'Refresh'}
            </button>
          </div>
          {documentsError && <p className="error-message" role="alert">{documentsError}</p>}
          {documentsLoading ? <p className="muted">Loading your documents…</p>
            : documents.length === 0 ? <p className="empty-state">No documents are available to this account yet.</p>
              : (
                <div className="table-scroll">
                  <table>
                    <thead><tr><th>Document</th><th>Classification</th><th>Published</th><th>Access</th><th>Actions</th></tr></thead>
                    <tbody>
                      {documents.map((document) => (
                        <tr key={document.documentId}>
                          <td><code>{document.documentId}</code><span className="file-size">{formatBytes(document.sizeBytes)}</span></td>
                          <td><span className="classification">Level {document.classification}</span></td>
                          <td>{formatDate(document.publishedAt)}</td>
                          <td>{document.owned ? 'Owner' : 'Shared with you'}</td>
                          <td>
                            <div className="row-actions">
                              {canDownload && document.downloadable
                                ? <button className="button button-small button-secondary" onClick={() => void handleDownload(document)} disabled={busy}>Download copy</button>
                                : document.owned
                                  ? <span className="muted">Grant access to download</span>
                                  : <span className="muted">Not downloadable</span>}
                              {document.owned && canPublish && (
                                <button className="button button-small button-quiet" onClick={() => void openAccessManager(document.documentId)}>
                                  {accessDocumentId === document.documentId ? 'Close access' : 'Manage access'}
                                </button>
                              )}
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}

          {accessDocumentId && (
            <div className="access-manager">
              <h3>Access grants</h3>
              <p>Only configured, active readers or publishers whose clearance covers this document can receive access.</p>
              <form className="grant-form" onSubmit={handleGrant}>
                <label>
                  Recipient OIDC subject
                  <input value={grantee} onChange={(event) => setGrantee(event.target.value)} required maxLength={255} />
                </label>
                <label>
                  Optional expiry
                  <input type="datetime-local" value={grantExpiry} onChange={(event) => setGrantExpiry(event.target.value)} />
                </label>
                <button className="button button-primary button-small" disabled={busy}>Grant access</button>
              </form>
              {grants.length === 0 ? <p className="muted">No grants have been issued for this document.</p> : (
                <ul className="grant-list">
                  {grants.map((grant) => (
                    <li key={grant.grantId}>
                      <span><code>{grant.grantee}</code><small>{grant.active ? 'Active' : 'Inactive'}{grant.expiresAt ? ` · expires ${formatDate(grant.expiresAt)}` : ''}</small></span>
                      {grant.active && <button className="button button-small button-danger" onClick={() => void handleRevoke(accessDocumentId, grant.grantId)} disabled={busy}>Revoke</button>}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
        </section>
      </main>
    </div>
  )
}

function formatDate(value: string): string {
  return new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' }).format(new Date(value))
}

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

export default App
