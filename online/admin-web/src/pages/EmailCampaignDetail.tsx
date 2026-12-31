import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useApi, useLoad } from '../api/useApi'
import type { Campaign, CampaignDetail } from '../api/types'
import { useSession } from '../auth/SessionContext'
import { EmailHeader, formatDateTime } from '../components/EmailHeader'
import { Pagination } from '../components/Pagination'
import { ReasonDialog } from '../components/ReasonDialog'
import { campaignProgress } from './EmailCampaigns'
import { CAMPAIGN_LABEL, RECIPIENT_LABEL, campaignTarget, triggerWhen } from './emailLabels'

const LIMIT = 50

export function EmailCampaignDetail() {
  const { id } = useParams()
  const { session } = useSession()
  const api = useApi()
  const [offset, setOffset] = useState(0)
  const { data, error, loading, reload } = useLoad<CampaignDetail>(
    `/admin/email/campaigns/${encodeURIComponent(id ?? '')}?limit=${LIMIT}&offset=${offset}`,
  )
  const [cancelling, setCancelling] = useState(false)
  const c = data?.campaign
  const canCancel = c && session?.role !== 'LEITOR' && (c.status === 'AGENDADO' || c.status === 'ENVIANDO' || c.status === 'ATIVO')

  return (
    <main className="accounts-page">
      <EmailHeader />
      <p>
        <Link to="/comunicacao/envios">← Voltar para Envios</Link>
      </p>
      {loading && !data && <p>Carregando…</p>}
      {error && <p role="alert">{error}</p>}
      {c && (
        <section aria-label="Envio">
          <h2>{c.templateName}</h2>
          <p>
            {CAMPAIGN_LABEL[c.status]} · {campaignTarget(c)} · {c.trigger ? `Envio ${triggerWhen(c.time)}` : formatDateTime(c.scheduledMs)}
          </p>
          <p>
            {campaignProgress(c)}. Agendado por {c.createdBy}.
          </p>
          <p className="acoes-futuras">
            <button type="button" onClick={reload}>
              Atualizar
            </button>
            {canCancel && (
              <button type="button" className="perigo" onClick={() => setCancelling(true)}>
                Cancelar envio
              </button>
            )}
          </p>
        </section>
      )}
      {data && data.total > 0 && (
        <section aria-label="Destinatários">
          <table className="accounts-tabela">
            <thead>
              <tr>
                <th>Nome</th>
                <th>E-mail</th>
                <th>Situação</th>
              </tr>
            </thead>
            <tbody>
              {data.recipients.map((r, i) => (
                <tr key={`${r.email}-${i}`}>
                  <td data-label="Nome">{r.name}</td>
                  <td data-label="E-mail">{r.email}</td>
                  <td data-label="Situação">
                    {RECIPIENT_LABEL[r.status]}
                    {r.error && <small className="detalhe-erro">{r.error}</small>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <Pagination offset={offset} limit={LIMIT} total={data.total} onChange={setOffset} />
        </section>
      )}
      {cancelling && c && (
        <ReasonDialog
          title="Cancelar envio"
          confirmLabel="Cancelar envio"
          onClose={() => setCancelling(false)}
          onConfirm={async (reason) => {
            await api<Campaign>(`/admin/email/campaigns/${c.id}/cancel`, { method: 'POST', body: { reason } })
            setCancelling(false)
            reload()
          }}
        >
          <p>
            Quem ainda está na fila não vai receber. O que já saiu não pode ser desfeito.
            {c.trigger && ' O gatilho para de mandar e-mails e fica livre para outro modelo.'}
          </p>
        </ReasonDialog>
      )}
    </main>
  )
}
