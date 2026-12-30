import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from '../App'
import { saveSession } from '../api/session'
import type { Campaign, EmailSettings, EmailTemplate } from '../api/types'

/** Telas de Comunicação (docs/telas-admin-web.md): Modelos, Envios e Configuração. */

const TEMPLATE: EmailTemplate = {
  id: 3,
  name: 'Atualização',
  subject: 'Oi {{nome}}',
  body: 'Atualize o jogo.',
  createdMs: 1_800_000_000_000,
  updatedMs: 1_800_000_000_000,
}

const CAMPAIGN: Campaign = {
  id: 9,
  templateName: 'Atualização',
  group: 'TESTADORES',
  scheduledMs: 1_800_000_000_000,
  status: 'ENVIANDO',
  createdBy: 'ana@exemplo.com',
  createdMs: 1_800_000_000_000,
  startedMs: 1_800_000_000_000,
  finishedMs: null,
  counts: { ENVIADO: 2, FALHOU: 1, PENDENTE: 4 },
}

const SETTINGS: EmailSettings = {
  host: 'smtp.exemplo.com',
  port: 587,
  security: 'STARTTLS',
  username: 'conta',
  passwordSet: true,
  fromName: 'Tranca-Bot',
  fromEmail: 'contato@exemplo.com',
  replyTo: '',
  dailyLimit: 100,
  intervalSeconds: 5,
  publicUrl: 'https://api.exemplo.com',
  enabled: true,
}

type Answer = { status?: number; body: unknown }
let routes: Record<string, Answer>
let calls: { key: string; body: any }[]

/** Responde por "MÉTODO /caminho" (sem a query). */
function mockApi(extra: Record<string, Answer>) {
  calls = []
  routes = {
    'GET /admin/email/status': {
      body: { configured: true, enabled: true, dailyLimit: 100, sentLast24h: 12, pausedUntilMs: null, lastError: null, lastErrorMs: null },
    },
    'GET /admin/email/templates': { body: { items: [TEMPLATE], total: 1, limit: 50, offset: 0 } },
    'GET /admin/email/campaigns': { body: { items: [CAMPAIGN], total: 1, limit: 20, offset: 0 } },
    'GET /admin/email/audience': { body: { total: 7, unsubscribed: 2 } },
    'GET /admin/email/settings': { body: { settings: SETTINGS } },
    ...extra,
  }
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: string, init?: RequestInit) => {
      const key = `${init?.method ?? 'GET'} ${String(input).split('?')[0]}`
      calls.push({ key, body: init?.body ? JSON.parse(String(init.body)) : undefined })
      const answer = routes[key] ?? { status: 404, body: { code: 'REQUISICAO_INVALIDA', message: `sem rota: ${key}` } }
      return new Response(JSON.stringify(answer.body), { status: answer.status ?? 200, headers: { 'Content-Type': 'application/json' } })
    }),
  )
}

function open(path: string, role: 'LEITOR' | 'OPERADOR' | 'ADMINISTRADOR') {
  saveSession({ token: 'tok-123', id: '1', email: 'ana@exemplo.com', role })
  render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  )
}

const sent = (key: string) => calls.filter((c) => c.key === key)

describe('Comunicação', () => {
  beforeEach(() => sessionStorage.clear())
  afterEach(() => vi.unstubAllGlobals())

  it('leitor vê os modelos e a situação do envio, sem botões nem a aba Configuração', async () => {
    mockApi({})
    open('/comunicacao/modelos', 'LEITOR')
    expect(await screen.findByText('Atualização')).toBeInTheDocument()
    expect(await screen.findByText('Envio ligado')).toBeInTheDocument()
    expect(screen.getByText(/12 de 100 e-mails nas últimas 24 horas/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Novo modelo' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Excluir/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Configuração' })).not.toBeInTheDocument()
  })

  it('operador cria um modelo, vê a prévia e o erro do servidor aparece sem perder o texto', async () => {
    mockApi({
      'POST /admin/email/preview': { body: { subject: 'Oi Maria da Silva', text: 'Texto\nPara sair da lista de e-mails: https://x' } },
      'POST /admin/email/templates': { status: 400, body: { code: 'REQUISICAO_INVALIDA', message: 'Variável desconhecida: {{x}}.' } },
    })
    const user = userEvent.setup()
    open('/comunicacao/modelos', 'OPERADOR')
    await user.click(await screen.findByRole('button', { name: 'Novo modelo' }))
    await user.type(screen.getByLabelText(/Nome do modelo/), 'Novo')
    await user.type(screen.getByLabelText('Assunto'), 'Oi')
    await user.type(screen.getByLabelText('Texto'), 'Olá {{{{nome}}')
    await user.click(screen.getByRole('button', { name: 'Ver prévia' }))
    expect(await screen.findByText(/Para sair da lista/)).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Salvar' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Variável desconhecida')
    expect(screen.getByLabelText('Texto')).toHaveValue('Olá {{nome}}')

    routes['POST /admin/email/templates'] = { status: 201, body: TEMPLATE }
    await user.click(screen.getByRole('button', { name: 'Salvar' }))
    expect(await screen.findByText('Modelo salvo.')).toBeInTheDocument()
    expect(sent('POST /admin/email/templates')[1].body).toEqual({ name: 'Novo', subject: 'Oi', body: 'Olá {{nome}}' })
  })

  it('excluir modelo pede motivo', async () => {
    mockApi({ 'DELETE /admin/email/templates/3': { body: { status: 'ok' } } })
    const user = userEvent.setup()
    open('/comunicacao/modelos', 'OPERADOR')
    await user.click(await screen.findByRole('button', { name: 'Excluir Atualização' }))
    const dialog = screen.getByRole('dialog', { name: 'Excluir modelo' })
    expect(within(dialog).getByRole('button', { name: 'Excluir' })).toBeDisabled()
    await user.type(within(dialog).getByLabelText('Motivo'), 'texto antigo')
    await user.click(within(dialog).getByRole('button', { name: 'Excluir' }))
    expect(await screen.findByText('Modelo excluído.')).toBeInTheDocument()
    expect(sent('DELETE /admin/email/templates/3')[0].body).toEqual({ reason: 'texto antigo' })
  })

  it('operador acompanha os envios mas não agenda', async () => {
    mockApi({})
    open('/comunicacao/envios', 'OPERADOR')
    expect(await screen.findByText('2 de 7 enviados, 1 com falha')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Agendar envio' })).not.toBeInTheDocument()
  })

  it('administrador agenda: vê quantas pessoas recebem, confirma, e repetir após erro usa a mesma operação', async () => {
    mockApi({ 'POST /admin/email/campaigns': { status: 503, body: { code: 'SERVICO_INDISPONIVEL', message: 'Fora do ar.' } } })
    const user = userEvent.setup()
    open('/comunicacao/envios', 'ADMINISTRADOR')
    await user.click(await screen.findByRole('button', { name: 'Agendar envio' }))
    await screen.findByRole('option', { name: 'Atualização' })
    await user.selectOptions(screen.getByLabelText('Modelo'), '3')
    expect(screen.getByRole('button', { name: 'Continuar' })).toBeDisabled()
    await user.selectOptions(screen.getByLabelText('Enviar para'), 'TESTADORES')
    expect(await screen.findByText(/5 pessoas recebem hoje \(2 já saíram da lista\)/)).toBeInTheDocument()
    // §18.7: a tela lembra o que a política de privacidade permite mandar ao grupo.
    expect(screen.getByText(/Testadores aceitaram receber só mensagens sobre o teste/)).toBeInTheDocument()
    const when = screen.getByLabelText('Data e hora') as HTMLInputElement
    const expected = new Date(when.value).getTime()
    await user.click(screen.getByRole('button', { name: 'Continuar' }))

    // Nada é agendado antes da confirmação.
    expect(sent('POST /admin/email/campaigns')).toHaveLength(0)
    const dialog = screen.getByRole('dialog', { name: 'Confirmar envio' })
    await user.click(within(dialog).getByRole('button', { name: 'Agendar' }))
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Fora do ar.')
    routes['POST /admin/email/campaigns'] = { status: 201, body: { ...CAMPAIGN, status: 'AGENDADO', counts: {} } }
    await user.click(within(dialog).getByRole('button', { name: 'Agendar' }))
    expect(await screen.findByText(/Envio de "Atualização" agendado/)).toBeInTheDocument()

    const [first, second] = sent('POST /admin/email/campaigns')
    expect(first.body).toMatchObject({ templateId: 3, group: 'TESTADORES', scheduledMs: expected })
    expect(second.body.operationId).toBe(first.body.operationId)
  })

  it('detalhe mostra o erro de cada destinatário e cancela com motivo', async () => {
    mockApi({
      'GET /admin/email/campaigns/9': {
        body: {
          campaign: CAMPAIGN,
          recipients: [{ email: 'bia@x.com', name: 'Bia', status: 'FALHOU', error: '550 não existe', updatedMs: 1 }],
          total: 1,
          limit: 50,
          offset: 0,
        },
      },
      'POST /admin/email/campaigns/9/cancel': { body: { ...CAMPAIGN, status: 'CANCELADO' } },
    })
    const user = userEvent.setup()
    open('/comunicacao/envios/9', 'OPERADOR')
    expect(await screen.findByText('550 não existe')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Cancelar envio' }))
    const dialog = screen.getByRole('dialog', { name: 'Cancelar envio' })
    await user.type(within(dialog).getByLabelText('Motivo'), 'texto errado')
    await user.click(within(dialog).getByRole('button', { name: 'Cancelar envio' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(sent('POST /admin/email/campaigns/9/cancel')[0].body).toEqual({ reason: 'texto errado' })
  })

  it('configuração: mantém a senha gravada, mas trocar o servidor exige digitá-la de novo', async () => {
    mockApi({ 'PUT /admin/email/settings': { body: { settings: { ...SETTINGS, dailyLimit: 50 } } } })
    const user = userEvent.setup()
    open('/comunicacao/configuracao', 'ADMINISTRADOR')
    const limit = await screen.findByLabelText(/Limite diário/)
    await waitFor(() => expect(limit).toHaveValue(100))
    expect(screen.getByLabelText('Senha')).toHaveValue('')
    expect(screen.getByLabelText('Senha')).not.toBeRequired()
    await user.clear(limit)
    await user.type(limit, '50')
    await user.click(screen.getByRole('button', { name: 'Salvar' }))
    expect(await screen.findByText('Configuração salva.')).toBeInTheDocument()
    const body = sent('PUT /admin/email/settings')[0].body
    expect(body.dailyLimit).toBe(50)
    expect(body).not.toHaveProperty('password')
    expect(body).not.toHaveProperty('passwordSet')

    await user.type(screen.getByLabelText('Servidor SMTP'), '.br')
    expect(screen.getByLabelText('Senha')).toBeRequired()
  })

  it('teste de envio: avisa enquanto corre, mostra o erro do servidor e só testa o que está salvo', async () => {
    mockApi({ 'POST /admin/email/test': { status: 502, body: { code: 'SERVICO_INDISPONIVEL', message: 'O servidor de e-mail não respondeu a tempo.' } } })
    const answer = globalThis.fetch
    let release = () => {}
    const gate = new Promise<void>((resolve) => (release = resolve))
    vi.stubGlobal('fetch', async (input: string, init?: RequestInit) => {
      if (String(input) === '/admin/email/test') await gate
      return answer(input, init)
    })
    const user = userEvent.setup()
    open('/comunicacao/configuracao', 'ADMINISTRADOR')
    await waitFor(() => expect(screen.getByRole('button', { name: 'Enviar teste para mim' })).toBeEnabled())
    await user.click(screen.getByRole('button', { name: 'Enviar teste para mim' }))
    expect(screen.getByRole('button', { name: 'Enviando teste…' })).toBeDisabled()
    expect(screen.getByText(/Pode levar até 30 segundos/)).toBeInTheDocument()
    release()
    expect(await screen.findByRole('alert')).toHaveTextContent('não respondeu a tempo')
    expect(screen.queryByText(/Pode levar até 30 segundos/)).not.toBeInTheDocument()

    // A segurança ajusta a porta, e o teste espera a alteração ser salva.
    await user.selectOptions(screen.getByLabelText('Segurança'), 'SSL_TLS')
    expect(screen.getByLabelText('Porta')).toHaveValue(465)
    expect(screen.getByRole('button', { name: 'Enviar teste para mim' })).toBeDisabled()
    expect(screen.getByText(/Salve as alterações antes/)).toBeInTheDocument()
  })

  it('configuração não é carregada para quem não é administrador', async () => {
    mockApi({})
    open('/comunicacao/configuracao', 'OPERADOR')
    expect(await screen.findByRole('alert')).toHaveTextContent('Só o administrador')
    expect(sent('GET /admin/email/settings')).toHaveLength(0)
  })
})
