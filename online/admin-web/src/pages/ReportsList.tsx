import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import type { DecideReportRequest, PlayerReport, ReportReason, ReportsPageResponse, ReportStatus } from '../api/types'
import { useApi, useLoad } from '../api/useApi'
import { newOperationId } from '../api/uuid'
import { useSession } from '../auth/SessionContext'
import { AppHeader } from '../components/AppHeader'
import { Pagination } from '../components/Pagination'
import { ReasonDialog } from '../components/ReasonDialog'

const REASON_LABEL: Record<ReportReason, string> = {
  NOME: 'Nome ofensivo',
  FOTO: 'Foto imprópria',
  COMPORTAMENTO: 'Comportamento',
  OUTRO: 'Outro motivo',
}

function formatDate(ms: number): string {
  return new Date(ms).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })
}

function outcomeText(outcome: NonNullable<PlayerReport['outcome']>): string {
  const done = [
    outcome.nameRemoved && 'nome apagado',
    outcome.photoRemoved && 'foto apagada',
    outcome.blocked && 'conta bloqueada',
  ].filter(Boolean)
  return done.length > 0 ? done.join(', ') : 'arquivada, sem mudar nada'
}

const isAccount = (id: string) => id.startsWith('E_') || id.startsWith('G_')

/** Tela Denúncias (docs/telas-admin-web.md, §18.14). Leitor só vê; operador e administrador decidem, sempre com motivo. */
export function ReportsList() {
  const { session } = useSession()
  const canDecide = session?.role === 'OPERADOR' || session?.role === 'ADMINISTRADOR'
  const api = useApi()
  const [searchParams, setSearchParams] = useSearchParams()
  const status: ReportStatus = searchParams.get('status') === 'DECIDIDA' ? 'DECIDIDA' : 'ESPERANDO'
  const [offset, setOffset] = useState(0)
  const { data, error, loading, reload } = useLoad<ReportsPageResponse>(`/admin/reports?status=${status}&offset=${offset}`)

  // `archive` abre o mesmo diálogo sem as ações. O id da operação nasce com ele: repetir depois de um erro não duplica.
  const [open, setOpen] = useState<{ report: PlayerReport; archive: boolean; operationId: string } | null>(null)
  const [removeName, setRemoveName] = useState(false)
  const [removePhoto, setRemovePhoto] = useState(false)
  const [block, setBlock] = useState(false)

  function show(next: ReportStatus) {
    setSearchParams(next === 'DECIDIDA' ? { status: next } : {}, { replace: true })
    setOffset(0)
  }

  function start(report: PlayerReport, archive: boolean) {
    setRemoveName(!archive && report.reason === 'NOME')
    setRemovePhoto(!archive && report.reason === 'FOTO')
    setBlock(false)
    setOpen({ report, archive, operationId: newOperationId() })
  }

  async function decide(reason: string) {
    if (!open) return
    if (!open.archive && !removeName && !removePhoto && !block) throw new Error('Marque pelo menos uma ação, ou use Arquivar.')
    const body: DecideReportRequest = { removeName, removePhoto, block, reason, operationId: open.operationId }
    await api(`/admin/reports/${open.report.id}/decide`, { method: 'POST', body })
    setOpen(null)
    // A última da página saiu da fila: volta uma página em vez de mostrar uma vazia.
    if (data?.items.length === 1 && offset > 0) setOffset(Math.max(0, offset - data.limit))
    else reload()
  }

  return (
    <main className="accounts-page">
      <AppHeader title="Denúncias" />

      <section className="testadores-cartoes" aria-label="Situação">
        <button type="button" className="testadores-cartao" aria-pressed={status === 'ESPERANDO'} onClick={() => show('ESPERANDO')}>
          <span className="testadores-cartao-numero">{data?.waiting ?? '–'}</span>
          <span className="testadores-cartao-rotulo">Esperando</span>
        </button>
        <button type="button" className="testadores-cartao" aria-pressed={status === 'DECIDIDA'} onClick={() => show('DECIDIDA')}>
          <span className="testadores-cartao-numero">{status === 'DECIDIDA' && data ? data.total : '›'}</span>
          <span className="testadores-cartao-rotulo">Decididas</span>
        </button>
      </section>

      {loading && <p>Carregando…</p>}
      {error && <p role="alert">{error}</p>}

      {data && !error && (
        <section aria-label="Lista de denúncias">
          {data.items.length === 0 && (
            <p>{status === 'ESPERANDO' ? 'Nenhuma denúncia esperando.' : 'Nenhuma denúncia decidida nos últimos 90 dias.'}</p>
          )}
          <ul className="denuncias-lista">
            {data.items.map((r) => (
              <li key={r.id} className="denuncia">
                {r.photoBase64 ? (
                  <img src={`data:image/jpeg;base64,${r.photoBase64}`} width={96} height={96} alt={`Foto de ${r.playerName} na denúncia`} />
                ) : (
                  <span className="denuncia-sem-foto">sem foto</span>
                )}
                <div>
                  <h3>
                    <Link to={`/contas/${encodeURIComponent(r.playerId)}`}>{r.playerName}</Link>
                  </h3>
                  <p>
                    <strong>{REASON_LABEL[r.reason]}</strong> · {formatDate(r.createdMs)}
                    {!isAccount(r.playerId) && ' · convidado'}
                    {r.blocked && ' · conta bloqueada'}
                  </p>
                  {r.text && <p className="denuncia-texto">“{r.text}”</p>}
                  <p>
                    Agora: {r.currentName ?? 'o convidado não existe mais'}
                    {r.currentName && (r.hasPhoto ? ', com foto' : ', sem foto')}
                  </p>
                  <p>
                    Denunciado por{' '}
                    {r.reporterId ? <Link to={`/contas/${encodeURIComponent(r.reporterId)}`}>{r.reporterName}</Link> : r.reporterName}
                  </p>
                  {r.otherOpen > 0 && (
                    <p>{r.otherOpen === 1 ? 'Há outra denúncia esperando' : `Há outras ${r.otherOpen} denúncias esperando`} contra esta pessoa.</p>
                  )}
                  {r.outcome && r.decidedMs != null && (
                    <p>
                      Decidida em {formatDate(r.decidedMs)}: {outcomeText(r.outcome)}.
                    </p>
                  )}
                  {canDecide && r.decidedMs == null && (
                    <div className="dialogo-botoes">
                      <button type="button" onClick={() => start(r, false)} aria-label={`Decidir a denúncia contra ${r.playerName}`}>
                        Decidir
                      </button>
                      <button type="button" onClick={() => start(r, true)} aria-label={`Arquivar a denúncia contra ${r.playerName}`}>
                        Arquivar
                      </button>
                    </div>
                  )}
                </div>
              </li>
            ))}
          </ul>
          <Pagination offset={offset} limit={data.limit} total={data.total} onChange={setOffset} />
        </section>
      )}

      {open && (
        <ReasonDialog
          key={open.operationId}
          title={open.archive ? 'Arquivar denúncia' : 'Decidir denúncia'}
          confirmLabel={open.archive ? 'Arquivar' : 'Aplicar'}
          onConfirm={decide}
          onClose={() => setOpen(null)}
        >
          {open.archive ? (
            <p>A denúncia contra {open.report.playerName} sai da fila e nada muda para a pessoa.</p>
          ) : (
            <>
              <p>O que fazer com {open.report.playerName}? O nome e a foto apagados não podem ser usados de novo por esta pessoa.</p>
              <div className="campo-linha">
                <input id="apagar-nome" type="checkbox" checked={removeName} onChange={(e) => setRemoveName(e.target.checked)} />
                <label htmlFor="apagar-nome">Apagar o nome (vira “Jogador”)</label>
              </div>
              <div className="campo-linha">
                <input id="apagar-foto" type="checkbox" checked={removePhoto} onChange={(e) => setRemovePhoto(e.target.checked)} />
                <label htmlFor="apagar-foto">Apagar a foto</label>
              </div>
              {isAccount(open.report.playerId) ? (
                <div className="campo-linha">
                  <input id="bloquear-conta" type="checkbox" checked={block} onChange={(e) => setBlock(e.target.checked)} />
                  <label htmlFor="bloquear-conta">Bloquear a conta (não entra mais em mesas novas)</label>
                </div>
              ) : (
                <p>É um convidado: não há conta para bloquear, e ele some depois de 24 horas sem uso.</p>
              )}
            </>
          )}
        </ReasonDialog>
      )}
    </main>
  )
}
