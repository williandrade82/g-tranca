import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { messageOf, useApi, useLoad } from '../api/useApi'
import type { Campaign, CampaignsPage, EmailAudience, EmailGroup, EmailTemplatesPage, RecipientStatus } from '../api/types'
import { newOperationId } from '../api/uuid'
import { useSession } from '../auth/SessionContext'
import { EmailHeader, formatDateTime } from '../components/EmailHeader'
import { Pagination } from '../components/Pagination'
import { CAMPAIGN_LABEL, GROUP_LABEL, groupRule, toLocalInput } from './emailLabels'

const LIMIT = 20

export function campaignProgress(c: Campaign): string {
  const n = (s: RecipientStatus) => c.counts[s] ?? 0
  const total = Object.values(c.counts).reduce((sum, v) => sum + (v ?? 0), 0)
  if (total === 0) return c.status === 'AGENDADO' ? '—' : 'Ninguém no grupo'
  const parts = [`${n('ENVIADO')} de ${total} enviados`]
  if (n('FALHOU')) parts.push(`${n('FALHOU')} com falha`)
  if (n('DESCADASTRADO')) parts.push(`${n('DESCADASTRADO')} fora da lista`)
  return parts.join(', ')
}

/** Aba Envios (docs/telas-admin-web.md): agendar um modelo para um grupo e acompanhar. Só administrador agenda. */
export function EmailCampaigns() {
  const { session } = useSession()
  const isAdmin = session?.role === 'ADMINISTRADOR'
  const [offset, setOffset] = useState(0)
  const { data, error, loading, reload } = useLoad<CampaignsPage>(`/admin/email/campaigns?limit=${LIMIT}&offset=${offset}`)
  const [scheduling, setScheduling] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)

  return (
    <main className="accounts-page">
      <EmailHeader />
      {notice && <p role="status">{notice}</p>}
      {scheduling ? (
        <ScheduleForm
          onClose={() => setScheduling(false)}
          onDone={(c) => {
            setScheduling(false)
            setNotice(`Envio de "${c.templateName}" agendado para ${formatDateTime(c.scheduledMs)}.`)
            reload()
          }}
        />
      ) : (
        <section aria-label="Lista de envios">
          <p className="acoes-futuras">
            {isAdmin && (
              <button
                type="button"
                onClick={() => {
                  setNotice(null)
                  setScheduling(true)
                }}
              >
                Agendar envio
              </button>
            )}
            <button type="button" onClick={reload}>
              Atualizar
            </button>
          </p>
          {loading && <p>Carregando…</p>}
          {error && <p role="alert">{error}</p>}
          {data && data.items.length === 0 && <p>Nenhum envio ainda.</p>}
          {data && data.items.length > 0 && (
            <table className="accounts-tabela">
              <thead>
                <tr>
                  <th>Modelo</th>
                  <th>Grupo</th>
                  <th>Data e hora</th>
                  <th>Situação</th>
                  <th>Andamento</th>
                </tr>
              </thead>
              <tbody>
                {data.items.map((c) => (
                  <tr key={c.id}>
                    <td>
                      <Link to={`/comunicacao/envios/${c.id}`}>{c.templateName}</Link>
                    </td>
                    <td>{GROUP_LABEL[c.group]}</td>
                    <td>{formatDateTime(c.scheduledMs)}</td>
                    <td>{CAMPAIGN_LABEL[c.status]}</td>
                    <td>{campaignProgress(c)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
          {data && <Pagination offset={offset} limit={LIMIT} total={data.total} onChange={setOffset} />}
        </section>
      )}
    </main>
  )
}

function ScheduleForm({ onClose, onDone }: { onClose: () => void; onDone: (campaign: Campaign) => void }) {
  const api = useApi()
  const templates = useLoad<EmailTemplatesPage>('/admin/email/templates?limit=100')
  const [templateId, setTemplateId] = useState('')
  const [group, setGroup] = useState<EmailGroup | ''>('')
  const audience = useLoad<EmailAudience>(group ? `/admin/email/audience?group=${group}` : null)
  const [when, setWhen] = useState(() => toLocalInput(Date.now() + 3_600_000))
  const [now, setNow] = useState(false)
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  // Uma chave por formulário: tentar de novo depois de um erro de rede nunca agenda dois envios.
  const [operationId] = useState(newOperationId)

  const template = templates.data?.items.find((t) => String(t.id) === templateId)
  const count = audience.data && !audience.loading ? audience.data.total - audience.data.unsubscribed : null

  function review(event: FormEvent) {
    event.preventDefault()
    setError(null)
    setConfirming(true)
  }

  async function confirm() {
    setBusy(true)
    setError(null)
    try {
      const scheduledMs = now ? Date.now() : new Date(when).getTime()
      onDone(
        await api<Campaign>('/admin/email/campaigns', {
          method: 'POST',
          body: { templateId: Number(templateId), group, scheduledMs, operationId },
        }),
      )
    } catch (e) {
      setError(messageOf(e))
      setBusy(false)
    }
  }

  return (
    <section aria-label="Agendar envio">
      <h2>Agendar envio</h2>
      {templates.error && <p role="alert">{templates.error}</p>}
      {templates.data?.items.length === 0 && (
        <p>
          Crie primeiro um <Link to="/comunicacao/modelos">modelo de e-mail</Link>.
        </p>
      )}
      <form onSubmit={review}>
        <div className="campo">
          <label htmlFor="envio-modelo">Modelo</label>
          <select id="envio-modelo" value={templateId} onChange={(e) => setTemplateId(e.target.value)} required>
            <option value="">Escolha…</option>
            {templates.data?.items.map((t) => (
              <option key={t.id} value={t.id}>
                {t.name}
              </option>
            ))}
          </select>
        </div>
        <div className="campo">
          <label htmlFor="envio-grupo">Enviar para</label>
          <select id="envio-grupo" value={group} onChange={(e) => setGroup(e.target.value as EmailGroup | '')} required>
            <option value="">Escolha…</option>
            {(Object.keys(GROUP_LABEL) as EmailGroup[]).map((g) => (
              <option key={g} value={g}>
                {GROUP_LABEL[g]}
              </option>
            ))}
          </select>
          {group && <small>{groupRule(group)}</small>}
          {group && audience.loading && <small>Contando…</small>}
          {audience.error && <small role="alert">{audience.error}</small>}
          {count !== null && audience.data && (
            <small>
              {count} {count === 1 ? 'pessoa recebe' : 'pessoas recebem'} hoje
              {audience.data.unsubscribed > 0 ? ` (${audience.data.unsubscribed} já saíram da lista)` : ''}. A lista final é fechada na hora
              do envio.
            </small>
          )}
        </div>
        <div className="campo-linha">
          <input id="envio-agora" type="checkbox" checked={now} onChange={(e) => setNow(e.target.checked)} />
          <label htmlFor="envio-agora">Enviar agora</label>
        </div>
        {!now && (
          <div className="campo">
            <label htmlFor="envio-quando">Data e hora</label>
            <input id="envio-quando" type="datetime-local" value={when} onChange={(e) => setWhen(e.target.value)} required />
          </div>
        )}
        <div className="dialogo-botoes">
          <button type="submit" disabled={count === null}>
            Continuar
          </button>
          <button type="button" onClick={onClose}>
            Cancelar
          </button>
        </div>
      </form>

      {confirming && group && (
        <div role="dialog" aria-modal="true" aria-label="Confirmar envio" className="dialogo-confirmacao">
          <div className="dialogo-caixa">
            <h3>Confirmar envio</h3>
            <p>
              O modelo <strong>{template?.name}</strong> será enviado para <strong>{GROUP_LABEL[group]}</strong>
              {count !== null ? ` (${count} hoje)` : ''}, {now ? <strong>agora</strong> : <>em <strong>{formatDateTime(new Date(when).getTime())}</strong></>}.
            </p>
            <p>Um e-mail enviado não pode ser desfeito.</p>
            {error && <p role="alert">{error}</p>}
            <div className="dialogo-botoes">
              <button type="button" onClick={confirm} disabled={busy} autoFocus>
                Agendar
              </button>
              <button type="button" onClick={() => setConfirming(false)} disabled={busy}>
                Voltar
              </button>
            </div>
          </div>
        </div>
      )}
    </section>
  )
}
