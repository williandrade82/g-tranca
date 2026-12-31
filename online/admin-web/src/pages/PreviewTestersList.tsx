import { useEffect, useState, type FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { apiFetch } from '../api/client'
import {
  ApiRequestError,
  type PreviewTester,
  type PreviewTesterStatus,
  type PreviewTestersPageResponse,
  type UpdatePreviewTesterRequest,
} from '../api/types'
import { newOperationId } from '../api/uuid'
import { useSession } from '../auth/SessionContext'
import { AppHeader } from '../components/AppHeader'

const LIMIT = 50

export const PREVIEW_STATUSES: PreviewTesterStatus[] = ['PENDENTE', 'CADASTRADO', 'VERIFICAR', 'EXCLUIDO']

export const PREVIEW_STATUS_LABEL: Record<PreviewTesterStatus, string> = {
  PENDENTE: 'Pendente',
  CADASTRADO: 'Cadastrado',
  VERIFICAR: 'Verificar',
  EXCLUIDO: 'Excluído',
}

function formatDate(ms: number): string {
  return new Date(ms).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })
}

/**
 * Tela Testadores (docs/telas-admin-web.md): inscrições do teste fechado da Google Play, feitas pela página
 * pública do site. Cartões no topo com a quantidade em cada situação; clicar num cartão filtra a lista (clicar de
 * novo, ou em "Todas", tira o filtro). Operador e administrador editam nome, e-mail e situação; leitor só vê.
 */
export function PreviewTestersList() {
  const { session, forceLogout } = useSession()
  const canEdit = session?.role === 'OPERADOR' || session?.role === 'ADMINISTRADOR'
  // O filtro mora no endereço (?status=PENDENTE): o Painel leva direto à situação certa.
  const [searchParams, setSearchParams] = useSearchParams()
  const filter = PREVIEW_STATUSES.find((s) => s === searchParams.get('status')) ?? null
  const [offset, setOffset] = useState(0)
  const [reload, setReload] = useState(0)
  const [data, setData] = useState<PreviewTestersPageResponse | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)

  const [editing, setEditing] = useState<PreviewTester | null>(null)
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [status, setStatus] = useState<PreviewTesterStatus>('PENDENTE')
  const [reason, setReason] = useState('')
  // Gerado uma vez ao abrir o dialogo: uma nova tentativa depois de erro de rede reaproveita o mesmo id e a
  // auditoria nao duplica (mesmo padrao das acoes da ficha da conta).
  const [operationId, setOperationId] = useState('')
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    async function load() {
      setLoading(true)
      setError(null)
      try {
        const params = new URLSearchParams({ limit: String(LIMIT), offset: String(offset) })
        if (filter) params.set('status', filter)
        const response = await apiFetch<PreviewTestersPageResponse>(`/admin/preview-testers?${params}`, { token: session?.token })
        if (!cancelled) setData(response)
      } catch (e) {
        if (cancelled) return
        if (e instanceof ApiRequestError && e.status === 401) {
          forceLogout()
          return
        }
        setError(e instanceof ApiRequestError ? e.message : 'Algo deu errado. Tente novamente.')
      } finally {
        if (!cancelled) setLoading(false)
      }
    }
    void load()
    return () => {
      cancelled = true
    }
  }, [session?.token, forceLogout, offset, filter, reload])

  function chooseFilter(next: PreviewTesterStatus | null) {
    setSearchParams(next && next !== filter ? { status: next } : {}, { replace: true })
    setOffset(0)
  }

  function openEdit(tester: PreviewTester) {
    setEditing(tester)
    setName(tester.name)
    setEmail(tester.email)
    setStatus(tester.status)
    setReason('')
    setSaveError(null)
    setOperationId(newOperationId())
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!editing) return
    setSaving(true)
    setSaveError(null)
    const body: UpdatePreviewTesterRequest = { name, email, status, operationId }
    if (reason.trim()) body.reason = reason.trim()
    try {
      await apiFetch<PreviewTester>(`/admin/preview-testers/${editing.id}`, { method: 'PUT', body, token: session?.token })
      setEditing(null)
      setReload((n) => n + 1)
    } catch (e) {
      if (e instanceof ApiRequestError && e.status === 401) {
        forceLogout()
        return
      }
      setSaveError(e instanceof ApiRequestError ? e.message : 'Algo deu errado. Tente novamente.')
    } finally {
      setSaving(false)
    }
  }

  const totalAll = data ? PREVIEW_STATUSES.reduce((sum, s) => sum + (data.counts[s] ?? 0), 0) : 0
  const hasPrev = offset > 0
  const hasNext = data != null && offset + LIMIT < data.total

  return (
    <main className="accounts-page">
      <AppHeader title="Testadores" />

      {data && (
        <section className="testadores-cartoes" aria-label="Inscrições por situação">
          <button type="button" className="testadores-cartao" aria-pressed={filter === null} onClick={() => chooseFilter(null)}>
            <span className="testadores-cartao-numero">{totalAll}</span>
            <span className="testadores-cartao-rotulo">Todas</span>
          </button>
          {PREVIEW_STATUSES.map((s) => (
            <button
              key={s}
              type="button"
              className="testadores-cartao"
              aria-pressed={filter === s}
              onClick={() => chooseFilter(s)}
            >
              <span className="testadores-cartao-numero">{data.counts[s] ?? 0}</span>
              <span className="testadores-cartao-rotulo">{PREVIEW_STATUS_LABEL[s]}</span>
            </button>
          ))}
        </section>
      )}

      {loading && <p>Carregando…</p>}
      {error && <p role="alert">{error}</p>}

      {data && (
        <section aria-label="Lista de inscrições">
          {data.items.length === 0 ? (
            <p>{filter ? `Nenhuma inscrição em "${PREVIEW_STATUS_LABEL[filter]}".` : 'Nenhuma inscrição ainda.'}</p>
          ) : (
            <table className="accounts-tabela">
              <thead>
                <tr>
                  <th>Nome</th>
                  <th>E-mail</th>
                  <th>Situação</th>
                  <th>Inscrito em</th>
                  {canEdit && <th></th>}
                </tr>
              </thead>
              <tbody>
                {data.items.map((tester) => (
                  <tr key={tester.id}>
                    <td data-label="Nome">{tester.name}</td>
                    <td data-label="E-mail">{tester.email}</td>
                    <td data-label="Situação">{PREVIEW_STATUS_LABEL[tester.status]}</td>
                    <td data-label="Inscrito em">{formatDate(tester.createdMs)}</td>
                    {canEdit && (
                      <td>
                        <button type="button" onClick={() => openEdit(tester)} aria-label={`Editar ${tester.name}`}>
                          Editar
                        </button>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          )}

          <div className="paginacao">
            <button type="button" disabled={!hasPrev} onClick={() => setOffset((o) => Math.max(0, o - LIMIT))}>
              Anterior
            </button>
            <span>
              {data.total === 0 ? '0' : `${offset + 1}–${Math.min(offset + LIMIT, data.total)}`} de {data.total}
            </span>
            <button type="button" disabled={!hasNext} onClick={() => setOffset((o) => o + LIMIT)}>
              Próxima
            </button>
          </div>
        </section>
      )}

      {editing && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Editar inscrição"
          className="dialogo-confirmacao"
          onKeyDown={(e) => {
            if (e.key === 'Escape' && !saving) setEditing(null)
          }}
        >
          <form onSubmit={save}>
            <h3>Editar inscrição</h3>
            <div className="campo">
              <label htmlFor="testador-nome">Nome completo</label>
              {/* Mesmos limites de PreviewTesterLimits (online/contracts): o servidor recusa fora disso. */}
              <input
                id="testador-nome"
                type="text"
                value={name}
                onChange={(e) => setName(e.target.value)}
                required
                minLength={3}
                maxLength={100}
                autoFocus
                disabled={saving}
              />
            </div>
            <div className="campo">
              <label htmlFor="testador-email">E-mail</label>
              <input
                id="testador-email"
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                required
                maxLength={254}
                disabled={saving}
              />
            </div>
            <div className="campo">
              <label htmlFor="testador-situacao">Situação</label>
              <select
                id="testador-situacao"
                value={status}
                onChange={(e) => setStatus(e.target.value as PreviewTesterStatus)}
                disabled={saving}
              >
                {PREVIEW_STATUSES.map((s) => (
                  <option key={s} value={s}>
                    {PREVIEW_STATUS_LABEL[s]}
                  </option>
                ))}
              </select>
            </div>
            <div className="campo">
              <label htmlFor="testador-motivo">Observação (opcional, vai para a auditoria)</label>
              <textarea id="testador-motivo" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={500} disabled={saving} />
            </div>
            {saveError && <p role="alert">{saveError}</p>}
            <div className="dialogo-botoes">
              <button type="submit" disabled={saving}>
                Salvar
              </button>
              <button type="button" onClick={() => setEditing(null)} disabled={saving}>
                Cancelar
              </button>
            </div>
          </form>
        </div>
      )}
    </main>
  )
}
