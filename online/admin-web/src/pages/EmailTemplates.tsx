import { useState, type FormEvent } from 'react'
import { messageOf, useApi, useLoad } from '../api/useApi'
import type { EmailFormat, EmailPreview, EmailTemplate, EmailTemplatesPage } from '../api/types'
import { useSession } from '../auth/SessionContext'
import { EmailHeader, formatDateTime } from '../components/EmailHeader'
import { Pagination } from '../components/Pagination'
import { ReasonDialog } from '../components/ReasonDialog'

const LIMIT = 50
const FORMAT_LABEL: Record<EmailFormat, string> = { MARKDOWN: 'Markdown', HTML: 'HTML' }

/** Aba Modelos (docs/telas-admin-web.md): Markdown ou HTML, com {{nome}} e {{email}} trocados para cada destinatário. */
export function EmailTemplates() {
  const { session } = useSession()
  const api = useApi()
  const canEdit = session?.role === 'OPERADOR' || session?.role === 'ADMINISTRADOR'
  const [offset, setOffset] = useState(0)
  const { data, error, loading, reload } = useLoad<EmailTemplatesPage>(`/admin/email/templates?limit=${LIMIT}&offset=${offset}`)
  const [version, setVersion] = useState(0)

  // `editing`: null = fechado; 'novo' = modelo novo; senão, o modelo em edição.
  const [editing, setEditing] = useState<EmailTemplate | 'novo' | null>(null)
  const [name, setName] = useState('')
  const [subject, setSubject] = useState('')
  const [body, setBody] = useState('')
  const [format, setFormat] = useState<EmailFormat>('MARKDOWN')
  const [preview, setPreview] = useState<EmailPreview | null>(null)
  const [formError, setFormError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [testing, setTesting] = useState<number | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [deleting, setDeleting] = useState<EmailTemplate | null>(null)

  function open(template: EmailTemplate | 'novo') {
    setEditing(template)
    setName(template === 'novo' ? '' : template.name)
    setSubject(template === 'novo' ? '' : template.subject)
    setBody(template === 'novo' ? '' : template.body)
    setFormat(template === 'novo' ? 'MARKDOWN' : template.format)
    setPreview(null)
    setFormError(null)
    setNotice(null)
    setActionError(null)
  }

  async function run(action: () => Promise<void>, onError: (message: string) => void) {
    setBusy(true)
    setFormError(null)
    setActionError(null)
    setNotice(null)
    try {
      await action()
    } catch (e) {
      onError(messageOf(e))
    } finally {
      setBusy(false)
    }
  }

  function save(event: FormEvent) {
    event.preventDefault()
    void run(async () => {
      const path = editing === 'novo' || !editing ? '/admin/email/templates' : `/admin/email/templates/${editing.id}`
      await api<EmailTemplate>(path, { method: editing === 'novo' ? 'POST' : 'PUT', body: { name, subject, body, format } })
      setEditing(null)
      setNotice('Modelo salvo.')
      reload()
    }, setFormError)
  }

  const showPreview = () =>
    run(async () => setPreview(await api<EmailPreview>('/admin/email/preview', { method: 'POST', body: { subject, body, format } })), setFormError)

  const sendTest = (template: EmailTemplate) => {
    setTesting(template.id)
    void run(async () => {
      const r = await api<{ sentTo: string }>('/admin/email/test', { method: 'POST', body: { templateId: template.id } })
      setNotice(`Teste de "${template.name}" enviado para ${r.sentTo}.`)
      setVersion((v) => v + 1)
    }, setActionError).finally(() => setTesting(null))
  }

  return (
    <main className="accounts-page">
      <EmailHeader version={version} />
      {notice && <p role="status">{notice}</p>}
      {testing !== null && <p role="status">Enviando o teste. Pode levar até 30 segundos.</p>}
      {actionError && <p role="alert">{actionError}</p>}

      {editing ? (
        <section aria-label="Editar modelo">
          <h2>{editing === 'novo' ? 'Novo modelo' : `Editar "${editing.name}"`}</h2>
          <form onSubmit={save}>
            <div className="campo">
              <label htmlFor="modelo-nome">Nome do modelo (só a equipe vê)</label>
              <input id="modelo-nome" value={name} onChange={(e) => setName(e.target.value)} required maxLength={80} disabled={busy} />
            </div>
            <div className="campo">
              <label htmlFor="modelo-assunto">Assunto</label>
              <input id="modelo-assunto" value={subject} onChange={(e) => setSubject(e.target.value)} required maxLength={200} disabled={busy} />
            </div>
            <div className="campo">
              <label htmlFor="modelo-formato">Formato do texto</label>
              <select id="modelo-formato" value={format} onChange={(e) => setFormat(e.target.value as EmailFormat)} disabled={busy}>
                {(Object.keys(FORMAT_LABEL) as EmailFormat[]).map((f) => (
                  <option key={f} value={f}>
                    {FORMAT_LABEL[f]}
                  </option>
                ))}
              </select>
            </div>
            <div className="campo">
              <label htmlFor="modelo-texto">Texto</label>
              <textarea
                id="modelo-texto"
                className="texto-email"
                value={body}
                onChange={(e) => setBody(e.target.value)}
                required
                maxLength={20000}
                aria-describedby="modelo-ajuda"
                disabled={busy}
              />
              <small id="modelo-ajuda">
                {format === 'MARKDOWN' ? (
                  <>
                    <code>### Título</code>, <code>**negrito**</code>, <code>*itálico*</code>, <code>- lista</code> e{' '}
                    <code>[texto](https://…)</code>. Linha em branco separa parágrafos e endereços https:// viram links.
                  </>
                ) : (
                  <>
                    Escreva só o conteúdo, com o visual em <code>style</code> de cada elemento. Scripts, formulários, folhas de estilo e imagens
                    fora de https:// são retirados.
                  </>
                )}{' '}
                Use <code>{'{{nome}}'}</code> e <code>{'{{email}}'}</code> no assunto ou no texto. O cabeçalho do Tranca-Bot e o link para sair da
                lista entram sozinhos em todo e-mail.
              </small>
            </div>
            {formError && <p role="alert">{formError}</p>}
            <div className="dialogo-botoes">
              <button type="submit" disabled={busy}>
                Salvar
              </button>
              <button type="button" onClick={showPreview} disabled={busy || !subject.trim() || !body.trim()}>
                Ver prévia
              </button>
              <button type="button" onClick={() => setEditing(null)} disabled={busy}>
                Cancelar
              </button>
            </div>
          </form>
          {preview && (
            <div role="region" aria-label="Prévia">
              <h3>Prévia para "Maria da Silva"</h3>
              <p>
                <strong>Assunto:</strong> {preview.subject}
              </p>
              {/* sandbox vazio: sem scripts, sem formulários e sem acesso ao console. */}
              <iframe className="previa-html" title="E-mail" sandbox="" srcDoc={preview.html} />
              <details>
                <summary>Versão em texto simples (vai junto, para quem lê sem HTML)</summary>
                <pre className="previa-email">{preview.text}</pre>
              </details>
            </div>
          )}
        </section>
      ) : (
        <section aria-label="Lista de modelos">
          {canEdit && (
            <p>
              <button type="button" className="primario" onClick={() => open('novo')}>
                Novo modelo
              </button>
            </p>
          )}
          {loading && <p>Carregando…</p>}
          {error && <p role="alert">{error}</p>}
          {data && data.items.length === 0 && <p>Nenhum modelo ainda.</p>}
          {data && data.items.length > 0 && (
            <table className="accounts-tabela">
              <thead>
                <tr>
                  <th>Nome</th>
                  <th>Assunto</th>
                  <th>Formato</th>
                  <th>Alterado em</th>
                  {canEdit && <th></th>}
                </tr>
              </thead>
              <tbody>
                {data.items.map((t) => (
                  <tr key={t.id}>
                    <td data-label="Nome">{t.name}</td>
                    <td data-label="Assunto">{t.subject}</td>
                    <td data-label="Formato">{FORMAT_LABEL[t.format]}</td>
                    <td data-label="Alterado em">{formatDateTime(t.updatedMs)}</td>
                    {canEdit && (
                      <td>
                        <div className="acoes-futuras">
                        <button type="button" onClick={() => open(t)} aria-label={`Editar ${t.name}`}>
                          Editar
                        </button>
                        <button type="button" onClick={() => sendTest(t)} disabled={busy} aria-label={`Enviar teste de ${t.name} para mim`}>
                          {testing === t.id ? 'Enviando teste…' : 'Enviar teste para mim'}
                        </button>
                        <button type="button" className="perigo" onClick={() => setDeleting(t)} aria-label={`Excluir ${t.name}`}>
                          Excluir
                        </button>
                        </div>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          )}
          {data && <Pagination offset={offset} limit={LIMIT} total={data.total} onChange={setOffset} />}
        </section>
      )}

      {deleting && (
        <ReasonDialog
          title="Excluir modelo"
          confirmLabel="Excluir"
          onClose={() => setDeleting(null)}
          onConfirm={async (reason) => {
            await api(`/admin/email/templates/${deleting.id}`, { method: 'DELETE', body: { reason } })
            setDeleting(null)
            setNotice('Modelo excluído.')
            reload()
          }}
        >
          <p>O modelo "{deleting.name}" será apagado. Os envios já feitos continuam no histórico.</p>
        </ReasonDialog>
      )}
    </main>
  )
}
