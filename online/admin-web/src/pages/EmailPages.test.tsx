import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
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
  format: 'MARKDOWN',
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
  trigger: null,
  time: null,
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
    'GET /admin/email/triggers': { body: { available: ['CONTA_CRIADA', 'TESTADOR_CADASTRADO'] } },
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
      'POST /admin/email/preview': { body: { subject: 'Oi Maria da Silva', text: 'Texto\nPara sair da lista de e-mails: https://x', html: '<h3>Oi</h3>' } },
      'POST /admin/email/templates': { status: 400, body: { code: 'REQUISICAO_INVALIDA', message: 'Variável desconhecida: {{x}}.' } },
    })
    const user = userEvent.setup()
    open('/comunicacao/modelos', 'OPERADOR')
    await user.click(await screen.findByRole('button', { name: 'Novo modelo' }))
    await user.type(screen.getByLabelText(/Nome do modelo/), 'Novo')
    await user.type(screen.getByLabelText('Assunto'), 'Oi')
    await user.type(screen.getByLabelText('Texto'), 'Olá {{{{nome}}')
    await user.selectOptions(screen.getByLabelText('Formato do texto'), 'HTML')
    await user.click(screen.getByRole('button', { name: 'Ver prévia' }))
    // A prévia é HTML do operador: isolada do console (sandbox vazio, sem scripts).
    const frame = await screen.findByTitle('E-mail')
    expect(frame).toHaveAttribute('sandbox', '')
    expect(frame).toHaveAttribute('srcdoc', '<h3>Oi</h3>')
    expect(sent('POST /admin/email/preview')[0].body.format).toBe('HTML')

    await user.click(screen.getByRole('button', { name: 'Salvar' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Variável desconhecida')
    expect(screen.getByLabelText('Texto')).toHaveValue('Olá {{nome}}')

    routes['POST /admin/email/templates'] = { status: 201, body: TEMPLATE }
    await user.click(screen.getByRole('button', { name: 'Salvar' }))
    expect(await screen.findByText('Modelo salvo.')).toBeInTheDocument()
    expect(sent('POST /admin/email/templates')[1].body).toEqual({ name: 'Novo', subject: 'Oi', body: 'Olá {{nome}}', format: 'HTML' })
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

  it('gatilho: só os disponíveis, hora ativa só sem "Enviar no gatilho", e sem grupo', async () => {
    const active = { ...CAMPAIGN, group: null, status: 'ATIVO', trigger: 'TESTADOR_CADASTRADO', time: '08:15', counts: {} }
    mockApi({ 'POST /admin/email/campaigns': { status: 201, body: active } })
    const user = userEvent.setup()
    open('/comunicacao/envios', 'ADMINISTRADOR')
    await user.click(await screen.findByRole('button', { name: 'Agendar envio' }))
    await screen.findByRole('option', { name: 'Atualização' })
    await user.selectOptions(screen.getByLabelText('Modelo'), '3')
    await screen.findByRole('option', { name: 'Testador mudou para Cadastrado' })
    expect(screen.queryByRole('option', { name: 'Testador mudou para Pendente' })).not.toBeInTheDocument()
    expect(screen.getByLabelText('Enviar agora')).not.toBeChecked()

    await user.selectOptions(screen.getByLabelText('Gatilho'), 'TESTADOR_CADASTRADO')
    expect(screen.queryByLabelText('Enviar para')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Enviar agora')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Enviar no gatilho')).toBeChecked()
    expect(screen.getByLabelText('Hora')).toBeDisabled()
    await user.click(screen.getByLabelText('Enviar no gatilho'))
    expect(screen.getByLabelText('Hora')).toBeEnabled()
    fireEvent.change(screen.getByLabelText('Hora'), { target: { value: '08:15' } })
    await user.click(screen.getByRole('button', { name: 'Continuar' }))
    const dialog = screen.getByRole('dialog', { name: 'Confirmar envio' })
    expect(dialog).toHaveTextContent('no dia seguinte, às 08:15 (horário de Brasília)')
    routes['GET /admin/email/campaigns'] = { body: { items: [active], total: 1, limit: 20, offset: 0 } }
    await user.click(within(dialog).getByRole('button', { name: 'Ligar gatilho' }))
    expect(await screen.findByText(/Gatilho ligado/)).toBeInTheDocument()
    expect(await screen.findByText('Dia seguinte, 08:15')).toBeInTheDocument()
    const body = sent('POST /admin/email/campaigns')[0].body
    expect(body).toMatchObject({ templateId: 3, trigger: 'TESTADOR_CADASTRADO', time: '08:15' })
    expect(body).not.toHaveProperty('group')
    expect(body).not.toHaveProperty('scheduledMs')
  })

  it('gatilho com "Enviar no gatilho" manda sem hora', async () => {
    mockApi({ 'POST /admin/email/campaigns': { status: 201, body: { ...CAMPAIGN, group: null, trigger: 'CONTA_CRIADA', status: 'ATIVO', counts: {} } } })
    const user = userEvent.setup()
    open('/comunicacao/envios', 'ADMINISTRADOR')
    await user.click(await screen.findByRole('button', { name: 'Agendar envio' }))
    await screen.findByRole('option', { name: 'Atualização' })
    await user.selectOptions(screen.getByLabelText('Modelo'), '3')
    await screen.findByRole('option', { name: 'Jogador criou uma conta de e-mail' })
    await user.selectOptions(screen.getByLabelText('Gatilho'), 'CONTA_CRIADA')
    await user.click(screen.getByRole('button', { name: 'Continuar' }))
    await user.click(screen.getByRole('button', { name: 'Ligar gatilho' }))
    expect(await screen.findByText(/será enviado na hora em que acontecer/)).toBeInTheDocument()
    expect(sent('POST /admin/email/campaigns')[0].body).toMatchObject({ trigger: 'CONTA_CRIADA', time: null })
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

  it('operador reativa quem saiu da lista, com motivo', async () => {
    const page = (items: unknown[]) => ({ body: { items, total: items.length, limit: 50, offset: 0 } })
    mockApi({
      'GET /admin/email/unsubscribed': page([{ email: 'caio@x.com', name: 'Caio', leftMs: 1_800_000_000_000 }]),
      'POST /admin/email/unsubscribed/reactivate': { status: 503, body: { code: 'SERVICO_INDISPONIVEL', message: 'Tente de novo.' } },
    })
    const user = userEvent.setup()
    open('/comunicacao/fora-da-lista', 'OPERADOR')
    await user.click(await screen.findByRole('button', { name: 'Reativar caio@x.com' }))
    const dialog = screen.getByRole('dialog', { name: 'Reativar e-mail' })
    expect(dialog).toHaveTextContent('só reative se ela pediu para voltar')
    const confirm = within(dialog).getByRole('button', { name: 'Reativar' })
    expect(confirm).toBeDisabled()
    await user.type(within(dialog).getByLabelText('Motivo'), 'pediu para voltar')
    await user.click(confirm)
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Tente de novo.')

    routes['POST /admin/email/unsubscribed/reactivate'] = { body: {} }
    routes['GET /admin/email/unsubscribed'] = page([])
    await user.click(confirm)
    expect(await screen.findByText(/caio@x.com voltou para a lista/)).toBeInTheDocument()
    expect(await screen.findByText('Ninguém está fora da lista.')).toBeInTheDocument()
    expect(sent('POST /admin/email/unsubscribed/reactivate')[1].body).toEqual({ email: 'caio@x.com', reason: 'pediu para voltar' })
  })

  it('leitor vê quem saiu da lista, sem o botão Reativar', async () => {
    mockApi({
      'GET /admin/email/unsubscribed': {
        body: { items: [{ email: 'caio@x.com', name: 'Caio', leftMs: 1_800_000_000_000 }], total: 1, limit: 50, offset: 0 },
      },
    })
    open('/comunicacao/fora-da-lista', 'LEITOR')
    expect(await screen.findByText('caio@x.com')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Reativar/ })).not.toBeInTheDocument()
  })

  it('configuração não é carregada para quem não é administrador', async () => {
    mockApi({})
    open('/comunicacao/configuracao', 'OPERADOR')
    expect(await screen.findByRole('alert')).toHaveTextContent('Só o administrador')
    expect(sent('GET /admin/email/settings')).toHaveLength(0)
  })
})
