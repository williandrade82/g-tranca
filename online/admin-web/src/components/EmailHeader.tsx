import { NavLink } from 'react-router-dom'
import { useLoad } from '../api/useApi'
import type { EmailStatus } from '../api/types'
import { useSession } from '../auth/SessionContext'
import { AppHeader } from './AppHeader'

export function formatDateTime(ms: number): string {
  return new Date(ms).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })
}

/** Topo das telas de Comunicação: abas e situação do envio (ligado, consumo das 24 horas, último erro). */
export function EmailHeader({ version = 0 }: { version?: number }) {
  const { session } = useSession()
  // `version` muda depois de salvar a configuração ou mandar um teste, para o quadro recarregar.
  const { data } = useLoad<EmailStatus>(`/admin/email/status?v=${version}`)

  return (
    <>
      <AppHeader title="Comunicação" />
      <nav className="sub-abas" aria-label="Comunicação">
        <NavLink to="/comunicacao/modelos">Modelos</NavLink>
        <NavLink to="/comunicacao/envios">Envios</NavLink>
        <NavLink to="/comunicacao/fora-da-lista">Fora da lista</NavLink>
        {session?.role === 'ADMINISTRADOR' && <NavLink to="/comunicacao/configuracao">Configuração</NavLink>}
      </nav>
      {data && (
        <section aria-label="Situação do envio">
          {!data.configured ? (
            <p>
              <strong>O servidor de e-mail ainda não foi configurado.</strong> Nada é enviado até um administrador preencher a
              Configuração.
            </p>
          ) : (
            <p>
              <strong className={data.enabled ? 'servico-verde' : 'servico-amarelo'}>
                {data.enabled ? 'Envio ligado' : 'Envio desligado'}
              </strong>
              {' · '}
              {data.sentLast24h} de {data.dailyLimit} e-mails nas últimas 24 horas
            </p>
          )}
          {data.lastError && (
            <p className="erro">
              Último problema{data.lastErrorMs ? ` (${formatDateTime(data.lastErrorMs)})` : ''}: {data.lastError}
              {data.pausedUntilMs ? ` Nova tentativa às ${formatDateTime(data.pausedUntilMs)}.` : ''}
            </p>
          )}
        </section>
      )}
    </>
  )
}
