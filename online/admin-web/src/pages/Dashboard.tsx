import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { useLoad } from '../api/useApi'
import type { DashboardResponse, Role, ServiceStatusLevel } from '../api/types'
import { useSession } from '../auth/SessionContext'
import { AppHeader } from '../components/AppHeader'
import { formatDateTime } from '../components/EmailHeader'
import { KIND_LABEL } from './AccountsList'
import { auditLabel, auditPath } from './auditLabels'
import { CAMPAIGN_LABEL } from './emailLabels'
import { PREVIEW_STATUSES, PREVIEW_STATUS_LABEL } from './PreviewTestersList'
import { labelField } from './ShopConfig'
import { TABLE_MODE_LABEL, TABLE_STATE_LABEL } from './tableLabels'

const STATUS_LABEL: Record<ServiceStatusLevel, string> = {
  VERDE: 'Operando normalmente',
  AMARELO: 'Lento ou instável',
  VERMELHO: 'Fora do ar',
}

const STATUS_CLASS: Record<ServiceStatusLevel, string> = {
  VERDE: 'servico-verde',
  AMARELO: 'servico-amarelo',
  VERMELHO: 'servico-vermelho',
}

const ROLES: [Role, string][] = [
  ['ADMINISTRADOR', 'Administradores'],
  ['OPERADOR', 'Operadores'],
  ['LEITOR', 'Leitores'],
]

const testersPath = (status: string) => `/testadores?status=${status}`

function Contagem({ rotulo, valor, to }: { rotulo: string; valor: number | null; to?: string }) {
  const content = (
    <>
      <span className="contagem-rotulo">{rotulo}</span>
      <strong>{valor == null ? 'indisponível' : valor}</strong>
    </>
  )
  return to ? (
    <Link className="contagem" to={to}>
      {content}
    </Link>
  ) : (
    <div className="contagem">{content}</div>
  )
}

/** Resumo de uma aba: o título leva a ela. `data` nulo = a origem não respondeu. */
function Bloco<T>({ titulo, to, data, children }: { titulo: string; to: string; data: T | null | undefined; children: (data: T) => ReactNode }) {
  return (
    <section aria-label={titulo}>
      <h2>
        <Link to={to}>{titulo}</Link>
      </h2>
      {data == null ? <p>Indisponível agora.</p> : children(data)}
    </section>
  )
}

function Linha({ to, titulo, children }: { to: string; titulo: string; children: ReactNode }) {
  return (
    <li>
      <Link to={to}>{titulo}</Link>
      <span className="painel-detalhe">{children}</span>
    </li>
  )
}

const plural = (n: number, um: string, varios: string) => `${n} ${n === 1 ? um : varios}`

/** O que pede uma ação da equipe agora, cada item com o link de onde resolver. */
function pendencias(data: DashboardResponse, isAdmin: boolean): { to: string; texto: string }[] {
  const list: { to: string; texto: string }[] = []
  const pendentes = data.testers?.PENDENTE ?? 0
  const verificar = data.testers?.VERIFICAR ?? 0
  const denuncias = data.reportsWaiting ?? 0
  if (denuncias > 0) list.push({ to: '/denuncias', texto: plural(denuncias, 'denúncia esperando', 'denúncias esperando') })
  if (pendentes > 0) list.push({ to: testersPath('PENDENTE'), texto: plural(pendentes, 'testador pendente', 'testadores pendentes') })
  if (verificar > 0) list.push({ to: testersPath('VERIFICAR'), texto: plural(verificar, 'testador a verificar', 'testadores a verificar') })
  if (data.email?.status.pausedUntilMs != null) {
    list.push({
      to: isAdmin ? '/comunicacao/configuracao' : '/comunicacao/envios',
      texto: `Envio de e-mails em pausa até ${formatDateTime(data.email.status.pausedUntilMs)} por erro do servidor`,
    })
  }
  for (const c of data.email?.campaigns ?? []) {
    const falhas = c.counts.FALHOU ?? 0
    if (falhas > 0) {
      list.push({ to: `/comunicacao/envios/${c.id}`, texto: `${plural(falhas, 'e-mail falhou', 'e-mails falharam')} no envio "${c.templateName}"` })
    }
  }
  return list
}

/** Tela Painel (docs/telas-admin-web.md): números do jogo, o que pede atenção e o resumo de cada aba, com links. */
export function Dashboard() {
  const { session } = useSession()
  const isAdmin = session?.role === 'ADMINISTRADOR'
  const { data, error, loading, reload } = useLoad<DashboardResponse>('/admin/dashboard')
  const atencao = data ? pendencias(data, isAdmin) : []

  return (
    <main className="dashboard-page">
      <AppHeader title="Painel" />

      <p>
        <button type="button" onClick={reload} disabled={loading}>
          {loading ? 'Carregando…' : 'Atualizar'}
        </button>
      </p>
      {error && <p role="alert">{error}</p>}

      {data && (
        <>
          <section aria-label="Contagens">
            <Contagem rotulo="Jogadores online" valor={data.playersOnline} to="/contas" />
            <Contagem rotulo="Mesas abertas" valor={data.tablesOpen} to="/mesas" />
            <Contagem rotulo="Mesas em jogo" valor={data.tablesInGame} to="/mesas" />
            <Contagem rotulo="Partidas na última hora" valor={data.matchesEndedLastHour} />
          </section>

          {atencao.length > 0 && (
            <section aria-label="Precisa de atenção" className="painel-atencao">
              <h2>Precisa de atenção</h2>
              <ul>
                {atencao.map((item) => (
                  <li key={item.to + item.texto}>
                    <Link to={item.to}>{item.texto}</Link>
                  </li>
                ))}
              </ul>
            </section>
          )}

          <div className="painel-blocos">
            <Bloco titulo="Contas" to="/contas" data={data.accounts}>
              {({ total, recent }) => (
                <>
                  <p>{plural(total, 'conta', 'contas')}, com os convidados conectados. As mais recentes:</p>
                  <ul className="painel-lista">
                    {recent.map((a) => (
                      <Linha key={a.id} to={`/contas/${encodeURIComponent(a.id)}`} titulo={a.name || '(sem nome)'}>
                        {KIND_LABEL[a.kind]}
                        {a.createdMs != null && ` · ${formatDateTime(a.createdMs)}`}
                        {a.blocked && ' · Bloqueada'}
                      </Linha>
                    ))}
                  </ul>
                </>
              )}
            </Bloco>

            <Bloco titulo="Mesas" to="/mesas" data={data.tables}>
              {(tables) =>
                tables.length === 0 ? (
                  <p>Nenhuma mesa agora.</p>
                ) : (
                  <ul className="painel-lista">
                    {tables.map((t) => (
                      <Linha key={t.id} to={`/mesas/${encodeURIComponent(t.id)}`} titulo={t.name || t.id}>
                        {TABLE_STATE_LABEL[t.state]} · {TABLE_MODE_LABEL[t.rules.mode]} · anfitrião {t.hostName}
                      </Linha>
                    ))}
                  </ul>
                )
              }
            </Bloco>

            <Bloco titulo="Testadores" to="/testadores" data={data.testers}>
              {(counts) => (
                <ul className="painel-lista">
                  {PREVIEW_STATUSES.map((s) => (
                    <Linha key={s} to={testersPath(s)} titulo={PREVIEW_STATUS_LABEL[s]}>
                      {counts[s] ?? 0}
                    </Linha>
                  ))}
                </ul>
              )}
            </Bloco>

            <Bloco titulo="Comunicação" to="/comunicacao/envios" data={data.email}>
              {({ status, templates, campaigns }) => (
                <>
                  <p>
                    {status.configured ? (
                      <>
                        <span className={status.enabled ? 'servico-verde' : 'servico-amarelo'}>
                          {status.enabled ? 'Envio ligado' : 'Envio desligado'}
                        </span>
                        {` · ${status.sentLast24h} de ${status.dailyLimit} e-mails em 24 horas`}
                      </>
                    ) : (
                      'Servidor de e-mail não configurado'
                    )}
                    {' · '}
                    <Link to="/comunicacao/modelos">{plural(templates, 'modelo', 'modelos')}</Link>
                    {' · '}
                    <Link to="/comunicacao/fora-da-lista">Fora da lista</Link>
                  </p>
                  {campaigns.length === 0 ? (
                    <p>Nenhum envio ainda.</p>
                  ) : (
                    <ul className="painel-lista">
                      {campaigns.map((c) => (
                        <Linha key={c.id} to={`/comunicacao/envios/${c.id}`} titulo={c.templateName}>
                          {CAMPAIGN_LABEL[c.status]} · {c.trigger ? 'por gatilho' : formatDateTime(c.scheduledMs)} ·{' '}
                          {plural(c.counts.ENVIADO ?? 0, 'enviado', 'enviados')}
                        </Linha>
                      ))}
                    </ul>
                  )}
                </>
              )}
            </Bloco>

            <Bloco titulo="Loja" to="/loja" data={data.shop}>
              {({ offers, adjustedOffers, dailyGain, lastChange }) => (
                <ul className="painel-lista">
                  <li>
                    Ofertas ajustadas<span className="painel-detalhe">{`${adjustedOffers} de ${offers}`}</span>
                  </li>
                  <li>
                    Ganho diário<span className="painel-detalhe">{plural(dailyGain.value, 'moeda', 'moedas')}</span>
                  </li>
                  <li>
                    Última mudança
                    <span className="painel-detalhe">
                      {lastChange
                        ? `${labelField(lastChange.field, [])}: ${lastChange.previousValue ?? 'padrão'} → ${lastChange.value}, em ${formatDateTime(lastChange.createdMs)}`
                        : 'nenhuma, tudo no padrão do jogo'}
                    </span>
                  </li>
                </ul>
              )}
            </Bloco>

            <Bloco titulo="Migrações" to="/migracoes" data={data.migrations}>
              {({ total, recent }) => (
                <>
                  <p>{plural(total, 'carteira migrada', 'carteiras migradas')}.</p>
                  <ul className="painel-lista">
                    {recent.map((m) => (
                      <Linha key={m.accountId} to={`/contas/${encodeURIComponent(m.accountId)}`} titulo={m.accountId}>
                        {plural(m.coins, 'moeda', 'moedas')} · {formatDateTime(m.createdMs)}
                      </Linha>
                    ))}
                  </ul>
                </>
              )}
            </Bloco>

            <Bloco titulo="Auditoria" to="/auditoria" data={data.audit}>
              {(entries) =>
                entries.length === 0 ? (
                  <p>Nenhuma ação registrada ainda.</p>
                ) : (
                  <ul className="painel-lista">
                    {entries.map((e) => (
                      <Linha key={e.id} to={auditPath(e, isAdmin)} titulo={auditLabel(e.action)}>
                        {e.actorEmail} · {formatDateTime(e.whenMs)}
                      </Linha>
                    ))}
                  </ul>
                )
              }
            </Bloco>

            {isAdmin && (
              <Bloco titulo="Equipe" to="/equipe" data={data.team}>
                {(team) => (
                  <ul className="painel-lista">
                    {ROLES.map(([role, label]) => (
                      <li key={role}>
                        {label}
                        <span className="painel-detalhe">{team[role] ?? 0}</span>
                      </li>
                    ))}
                  </ul>
                )}
              </Bloco>
            )}

            <section aria-label="Saúde dos serviços">
              <h2>Saúde dos serviços</h2>
              {data.services.length === 0 ? (
                <p>Nenhum serviço configurado para sondagem.</p>
              ) : (
                <ul className="painel-lista">
                  {data.services.map((service) => (
                    <li key={service.name} className={STATUS_CLASS[service.status]}>
                      <strong>{service.name}</strong>: {STATUS_LABEL[service.status]}
                      {service.latencyMs != null && ` (${service.latencyMs} ms)`}
                    </li>
                  ))}
                </ul>
              )}
              {data.grafanaUrl && (
                <p>
                  <a href={data.grafanaUrl} target="_blank" rel="noreferrer">
                    Grafana
                  </a>
                </p>
              )}
              {data.lokiUrl && (
                <p>
                  <a href={data.lokiUrl} target="_blank" rel="noreferrer">
                    Loki
                  </a>
                </p>
              )}
            </section>
          </div>
        </>
      )}
    </main>
  )
}
