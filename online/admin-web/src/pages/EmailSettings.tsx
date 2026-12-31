import { useEffect, useState, type FormEvent } from 'react'
import { messageOf, useApi, useLoad } from '../api/useApi'
import type { EmailSettings as Settings, EmailSettingsResponse, MailSecurity, UpdateEmailSettingsRequest } from '../api/types'
import { useSession } from '../auth/SessionContext'
import { EmailHeader } from '../components/EmailHeader'

const EMPTY: Settings = {
  host: '',
  port: 587,
  security: 'STARTTLS',
  username: '',
  passwordSet: false,
  fromName: 'Tranca-Bot',
  fromEmail: '',
  replyTo: '',
  dailyLimit: 100,
  intervalSeconds: 5,
  publicUrl: 'https://trancabotapi.funnyandplay.com.br',
  enabled: false,
}

const SECURITY_LABEL: Record<MailSecurity, string> = {
  STARTTLS: 'STARTTLS (porta 587)',
  SSL_TLS: 'SSL/TLS (porta 465)',
  NENHUMA: 'Nenhuma (só sem usuário e senha)',
}

/** Aba Configuração (docs/telas-admin-web.md): servidor SMTP, remetente e limites. Só administrador. */
export function EmailSettings() {
  const { session } = useSession()
  const api = useApi()
  const isAdmin = session?.role === 'ADMINISTRADOR'
  const { data, error, loading } = useLoad<EmailSettingsResponse>(isAdmin ? '/admin/email/settings' : null)
  const [form, setForm] = useState<Settings>(EMPTY)
  const [saved, setSaved] = useState<Settings | null>(null)
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [testing, setTesting] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [version, setVersion] = useState(0)

  useEffect(() => {
    if (data?.settings) {
      setForm(data.settings)
      setSaved(data.settings)
    }
  }, [data])

  function set<K extends keyof Settings>(key: K, value: Settings[K]) {
    setForm((f) => ({ ...f, [key]: value }))
  }

  // O servidor recusa reaproveitar a senha gravada em outro servidor; a tela já avisa antes.
  const sameServer =
    saved !== null &&
    saved.host === form.host.trim().toLowerCase() &&
    saved.port === form.port &&
    saved.security === form.security &&
    saved.username === form.username.trim()
  const needsPassword = form.username.trim() !== '' && !(sameServer && saved?.passwordSet)

  // O teste usa o que está salvo: com alteração pendente, testaria a configuração antiga.
  const dirty = password !== '' || (saved !== null && (Object.keys(form) as (keyof Settings)[]).some((k) => form[k] !== saved[k]))

  function setSecurity(security: MailSecurity) {
    setForm((f) => {
      const port = security === 'SSL_TLS' && f.port === 587 ? 465 : security === 'STARTTLS' && f.port === 465 ? 587 : f.port
      return { ...f, security, port }
    })
  }

  async function run(action: () => Promise<void>) {
    setBusy(true)
    setFormError(null)
    setNotice(null)
    try {
      await action()
    } catch (e) {
      setFormError(messageOf(e))
    } finally {
      setBusy(false)
      setVersion((v) => v + 1)
    }
  }

  function save(event: FormEvent) {
    event.preventDefault()
    void run(async () => {
      const { passwordSet: _ignored, ...rest } = form
      const body: UpdateEmailSettingsRequest = password ? { ...rest, password } : rest
      const r = await api<EmailSettingsResponse>('/admin/email/settings', { method: 'PUT', body })
      if (r.settings) {
        setForm(r.settings)
        setSaved(r.settings)
      }
      setPassword('')
      setNotice('Configuração salva.')
    })
  }

  const test = () => {
    setTesting(true)
    void run(async () => {
      const r = await api<{ sentTo: string }>('/admin/email/test', { method: 'POST', body: {} })
      setNotice(`E-mail de teste enviado para ${r.sentTo}.`)
    }).finally(() => setTesting(false))
  }

  return (
    <main className="accounts-page">
      <EmailHeader version={version} />
      {!isAdmin && <p role="alert">Só o administrador vê e altera a configuração do servidor de e-mail.</p>}
      {loading && <p>Carregando…</p>}
      {error && <p role="alert">{error}</p>}
      {isAdmin && data && (
        <section aria-label="Configuração do servidor de e-mail">
          <form onSubmit={save}>
            <h2>Servidor</h2>
            <div className="campo">
              <label htmlFor="smtp-servidor">Servidor SMTP</label>
              <input id="smtp-servidor" value={form.host} onChange={(e) => set('host', e.target.value)} placeholder="smtp.exemplo.com" required maxLength={253} />
            </div>
            <div className="campo">
              <label htmlFor="smtp-seguranca">Segurança</label>
              <select id="smtp-seguranca" value={form.security} onChange={(e) => setSecurity(e.target.value as MailSecurity)}>
                {(Object.keys(SECURITY_LABEL) as MailSecurity[]).map((s) => (
                  <option key={s} value={s}>
                    {SECURITY_LABEL[s]}
                  </option>
                ))}
              </select>
            </div>
            <div className="campo">
              <label htmlFor="smtp-porta">Porta</label>
              <input id="smtp-porta" type="number" min={1} max={65535} value={form.port} onChange={(e) => set('port', Number(e.target.value))} required />
            </div>
            <div className="campo">
              <label htmlFor="smtp-usuario">Usuário</label>
              <input id="smtp-usuario" value={form.username} onChange={(e) => set('username', e.target.value)} autoComplete="off" maxLength={254} />
            </div>
            <div className="campo">
              <label htmlFor="smtp-senha">Senha</label>
              <input
                id="smtp-senha"
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="new-password"
                required={needsPassword}
                maxLength={500}
                placeholder={needsPassword ? '' : saved?.passwordSet ? 'Gravada. Preencha só para trocar.' : ''}
              />
              <small>Fica cifrada no banco e nunca volta para esta tela. No Gmail e no Google Workspace, use uma senha de app.</small>
            </div>

            <h2>Remetente</h2>
            <div className="campo">
              <label htmlFor="remetente-nome">Nome</label>
              <input id="remetente-nome" value={form.fromName} onChange={(e) => set('fromName', e.target.value)} required maxLength={100} />
            </div>
            <div className="campo">
              <label htmlFor="remetente-email">E-mail</label>
              <input id="remetente-email" type="email" value={form.fromEmail} onChange={(e) => set('fromEmail', e.target.value)} required maxLength={254} />
            </div>
            <div className="campo">
              <label htmlFor="remetente-resposta">Responder para (opcional)</label>
              <input id="remetente-resposta" type="email" value={form.replyTo} onChange={(e) => set('replyTo', e.target.value)} maxLength={254} />
            </div>

            <h2>Envio</h2>
            <div className="campo">
              <label htmlFor="limite-diario">Limite diário (e-mails a cada 24 horas)</label>
              <input id="limite-diario" type="number" min={1} max={100000} value={form.dailyLimit} onChange={(e) => set('dailyLimit', Number(e.target.value))} required />
              <small>
                Nunca é ultrapassado: o que não couber sai quando houver vaga. 20% ficam guardados para os códigos de conta (confirmar
                e-mail e recuperar senha), que saem mesmo com o envio desligado. Se a mesma conta de e-mail é usada para outras coisas, deixe
                uma folga em relação ao limite do provedor.
              </small>
            </div>
            <div className="campo">
              <label htmlFor="intervalo">Intervalo entre e-mails (segundos)</label>
              <input id="intervalo" type="number" min={0} max={600} value={form.intervalSeconds} onChange={(e) => set('intervalSeconds', Number(e.target.value))} required />
            </div>
            <div className="campo">
              <label htmlFor="url-publica">Endereço público do link "Sair da lista"</label>
              <input id="url-publica" type="url" value={form.publicUrl} onChange={(e) => set('publicUrl', e.target.value)} required />
              <small>Só o domínio; o caminho /sair entra sozinho.</small>
            </div>
            <div className="campo-linha">
              <input id="envio-ligado" type="checkbox" checked={form.enabled} onChange={(e) => set('enabled', e.target.checked)} />
              <label htmlFor="envio-ligado">Envio ligado (desmarque para pausar todos os envios)</label>
            </div>

            {formError && <p role="alert">{formError}</p>}
            {notice && <p role="status">{notice}</p>}
            {testing && <p role="status">Enviando o teste. Pode levar até 30 segundos.</p>}
            {saved !== null && dirty && !busy && <p>Salve as alterações antes de enviar o teste: ele usa a configuração salva.</p>}
            <div className="dialogo-botoes">
              <button type="submit" disabled={busy}>
                Salvar
              </button>
              <button type="button" onClick={test} disabled={busy || saved === null || dirty}>
                {testing ? 'Enviando teste…' : 'Enviar teste para mim'}
              </button>
            </div>
          </form>
        </section>
      )}
    </main>
  )
}
