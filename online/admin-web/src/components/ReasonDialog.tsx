import { useState, type FormEvent, type ReactNode } from 'react'
import { messageOf } from '../api/useApi'

/** Confirmação com motivo obrigatório (docs/telas-admin-web.md: "ação destrutiva pede confirmação e motivo"). */
export function ReasonDialog({
  title,
  confirmLabel,
  children,
  onConfirm,
  onClose,
}: {
  title: string
  confirmLabel: string
  children: ReactNode
  onConfirm: (reason: string) => Promise<void>
  onClose: () => void
}) {
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await onConfirm(reason.trim())
    } catch (e) {
      setError(messageOf(e))
      setBusy(false)
    }
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={title}
      className="dialogo-confirmacao"
      onKeyDown={(e) => e.key === 'Escape' && !busy && onClose()}
    >
      <form onSubmit={submit}>
        <h3>{title}</h3>
        {children}
        <div className="campo">
          <label htmlFor="motivo">Motivo</label>
          <textarea
            id="motivo"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            required
            minLength={3}
            maxLength={500}
            autoFocus
            disabled={busy}
          />
        </div>
        {error && <p role="alert">{error}</p>}
        <div className="dialogo-botoes">
          <button type="submit" disabled={busy || reason.trim().length < 3}>
            {confirmLabel}
          </button>
          <button type="button" onClick={onClose} disabled={busy}>
            Voltar
          </button>
        </div>
      </form>
    </div>
  )
}
