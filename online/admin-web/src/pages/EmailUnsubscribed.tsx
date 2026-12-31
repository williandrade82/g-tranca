import { useState } from 'react'
import { useApi, useLoad } from '../api/useApi'
import type { Unsubscribed, UnsubscribedPage } from '../api/types'
import { useSession } from '../auth/SessionContext'
import { EmailHeader, formatDateTime } from '../components/EmailHeader'
import { Pagination } from '../components/Pagination'
import { ReasonDialog } from '../components/ReasonDialog'

const LIMIT = 50

/** Aba Fora da lista (docs/telas-admin-web.md): quem saiu da lista de e-mails, com Reativar (operador e administrador). */
export function EmailUnsubscribed() {
  const { session } = useSession()
  const api = useApi()
  const canReactivate = session?.role === 'OPERADOR' || session?.role === 'ADMINISTRADOR'
  const [offset, setOffset] = useState(0)
  const { data, error, loading, reload } = useLoad<UnsubscribedPage>(`/admin/email/unsubscribed?limit=${LIMIT}&offset=${offset}`)
  const [target, setTarget] = useState<Unsubscribed | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  return (
    <main className="accounts-page">
      <EmailHeader />
      {notice && <p role="status">{notice}</p>}
      <section aria-label="Fora da lista">
        <p>Jogadores e testadores que saíram da lista e não recebem nenhum envio.</p>
        {loading && !data && <p>Carregando…</p>}
        {error && <p role="alert">{error}</p>}
        {data && data.total === 0 && <p>Ninguém está fora da lista.</p>}
        {data && data.items.length > 0 && (
          <table className="accounts-tabela">
            <thead>
              <tr>
                <th>Nome</th>
                <th>E-mail</th>
                <th>Saiu em</th>
                {canReactivate && <th>Ações</th>}
              </tr>
            </thead>
            <tbody>
              {data.items.map((u) => (
                <tr key={u.email}>
                  <td data-label="Nome">{u.name}</td>
                  <td data-label="E-mail">{u.email}</td>
                  <td data-label="Saiu em">{formatDateTime(u.leftMs)}</td>
                  {canReactivate && (
                    <td>
                      <button
                        type="button"
                        aria-label={`Reativar ${u.email}`}
                        onClick={() => {
                          setNotice(null)
                          setTarget(u)
                        }}
                      >
                        Reativar
                      </button>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {data && <Pagination offset={offset} limit={LIMIT} total={data.total} onChange={setOffset} />}
      </section>
      {target && (
        <ReasonDialog
          title="Reativar e-mail"
          confirmLabel="Reativar"
          onClose={() => setTarget(null)}
          onConfirm={async (reason) => {
            await api('/admin/email/unsubscribed/reactivate', { method: 'POST', body: { email: target.email, reason } })
            setNotice(`${target.email} voltou para a lista e recebe os próximos envios.`)
            setTarget(null)
            // Era o último desta página: volta uma, para não mostrar uma página vazia.
            if (data?.items.length === 1 && offset > 0) setOffset(offset - LIMIT)
            else reload()
          }}
        >
          <p>
            <strong>{target.email}</strong> volta a receber os próximos envios. Os que já começaram não são refeitos.
          </p>
          <p>Esta pessoa escolheu sair da lista: só reative se ela pediu para voltar.</p>
        </ReasonDialog>
      )}
    </main>
  )
}
