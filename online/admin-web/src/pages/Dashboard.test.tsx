import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Dashboard } from './Dashboard'
import { SessionProvider } from '../auth/SessionContext'
import { ProtectedRoute } from '../auth/ProtectedRoute'
import { saveSession } from '../api/session'
import type { DashboardResponse } from '../api/types'

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

function renderDashboard() {
  return render(
    <MemoryRouter initialEntries={['/']}>
      <SessionProvider>
        <Routes>
          <Route
            path="/"
            element={
              <ProtectedRoute>
                <Dashboard />
              </ProtectedRoute>
            }
          />
          <Route path="/entrar" element={<p>tela-entrar</p>} />
        </Routes>
      </SessionProvider>
    </MemoryRouter>,
  )
}

const RESPOSTA_BASE: DashboardResponse = {
  services: [
    { name: 'lobby-service', status: 'VERDE', latencyMs: 12 },
    { name: 'game-service', status: 'VERMELHO', latencyMs: null },
  ],
  playersOnline: null,
  tablesOpen: null,
  tablesInGame: null,
  matchesEndedLastHour: null,
  grafanaUrl: 'https://grafana.local',
  lokiUrl: null,
  accounts: null,
  tables: null,
  migrations: null,
  shop: null,
  testers: null,
  reportsWaiting: null,
  email: null,
  audit: null,
  team: null,
}

const EMAIL_STATUS = {
  configured: true, enabled: true, dailyLimit: 200, sentLast24h: 12, pausedUntilMs: null, lastError: null, lastErrorMs: null,
}

const COMPLETA: DashboardResponse = {
  ...RESPOSTA_BASE,
  playersOnline: 7,
  accounts: {
    total: 40,
    recent: [{ id: 'E_1', kind: 'EMAIL', name: 'Bia', email: 'bia@exemplo.com', createdMs: 1000, lastSeenMs: null, blocked: false }],
  },
  tables: [],
  migrations: { total: 9, recent: [{ accountId: 'E_2', coins: 500, createdMs: 1000 }] },
  shop: {
    offers: 9,
    adjustedOffers: 1,
    dailyGain: { value: 50, source: 'DEFAULT', sinceMs: null },
    lastChange: { field: 'oferta-1-preco', value: 20, previousValue: 10, reason: 'promoção', operationId: 'op', createdMs: 1000 },
  },
  testers: { PENDENTE: 3 },
  reportsWaiting: 1,
  email: {
    status: EMAIL_STATUS,
    templates: 2,
    campaigns: [
      {
        id: 4, templateName: 'Boas-vindas', group: 'TESTADORES', scheduledMs: 1000, status: 'CONCLUIDO', createdBy: 'ana@exemplo.com',
        createdMs: 1000, startedMs: 1000, finishedMs: 1000, counts: { ENVIADO: 10, FALHOU: 1 }, trigger: null, time: null,
      },
    ],
  },
  audit: [
    { id: 1, operationId: null, whenMs: 1000, actorEmail: 'ana@exemplo.com', action: 'BLOQUEAR_CONTA', targetId: 'E_3', targetEmail: null, reason: 'x', detail: null },
    { id: 2, operationId: null, whenMs: 1000, actorEmail: 'ana@exemplo.com', action: 'CRIAR_MEMBRO', targetId: 'm1', targetEmail: null, reason: 'x', detail: null },
  ],
}

describe('Dashboard (Sec18.7, docs/telas-admin-web.md: Painel)', () => {
  beforeEach(() => {
    vi.stubGlobal('fetch', vi.fn())
    sessionStorage.clear()
    saveSession({ token: 'tok-123', id: '1', email: 'ana@exemplo.com', role: 'LEITOR' })
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('mostra a saude de cada servico e "indisponível" nas contagens que o admin-api ainda nao tem', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, RESPOSTA_BASE))
    renderDashboard()

    await waitFor(() => expect(screen.getByText(/lobby-service/)).toBeInTheDocument())
    expect(screen.getByText(/Operando normalmente/)).toBeInTheDocument()
    expect(screen.getByText(/Fora do ar/)).toBeInTheDocument()
    expect(screen.getAllByText('indisponível')).toHaveLength(4)
    expect(screen.getByRole('link', { name: 'Grafana' })).toHaveAttribute('href', 'https://grafana.local')
    expect(screen.queryByRole('link', { name: 'Loki' })).not.toBeInTheDocument()

    expect(fetch).toHaveBeenCalledWith('/admin/dashboard', expect.objectContaining({ method: 'GET' }))
    const [, options] = vi.mocked(fetch).mock.calls[0]
    expect((options?.headers as Record<string, string>)?.Authorization).toBe('Bearer tok-123')
  })

  it('mostra numeros quando o admin-api ja os tiver', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(
      jsonResponse(200, { ...RESPOSTA_BASE, playersOnline: 7, tablesOpen: 2 }),
    )
    renderDashboard()

    await waitFor(() => expect(screen.getByText('7')).toBeInTheDocument())
    expect(screen.getByText('2')).toBeInTheDocument()
  })

  it('resume cada aba, com links para os detalhes', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, COMPLETA))
    renderDashboard()

    const destino = async (name: string) => (await screen.findByRole('link', { name })).getAttribute('href')
    expect(await destino('Jogadores online 7')).toBe('/contas')
    expect(await destino('Bia')).toBe('/contas/E_1')
    expect(await destino('E_2')).toBe('/contas/E_2')
    expect(await destino('Pendente')).toBe('/testadores?status=PENDENTE')
    expect(await destino('Boas-vindas')).toBe('/comunicacao/envios/4')
    expect(await destino('2 modelos')).toBe('/comunicacao/modelos')
    expect(await destino('Loja')).toBe('/loja')
    expect(await destino('Bloqueou uma conta')).toBe('/contas/E_3')
    // Leitor não abre a tela Equipe: nem o bloco, nem o link da ação sobre um membro.
    expect(await destino('Cadastrou um membro da equipe')).toBe('/auditoria')
    expect(screen.queryByRole('region', { name: 'Equipe' })).not.toBeInTheDocument()
    expect(screen.getByText('Nenhuma mesa agora.')).toBeInTheDocument()
    expect(screen.getByText(/Oferta 1 · preço: 10 → 20/)).toBeInTheDocument()

    expect(await destino('1 denúncia esperando')).toBe('/denuncias')
    expect(await destino('3 testadores pendentes')).toBe('/testadores?status=PENDENTE')
    expect(await destino('1 e-mail falhou no envio "Boas-vindas"')).toBe('/comunicacao/envios/4')
  })

  it('aba sem resposta mostra "Indisponível agora", sem pendência inventada', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, RESPOSTA_BASE))
    renderDashboard()

    expect(await screen.findAllByText('Indisponível agora.')).toHaveLength(7)
    expect(screen.queryByRole('region', { name: 'Precisa de atenção' })).not.toBeInTheDocument()
  })

  it('administrador vê a Equipe por papel', async () => {
    saveSession({ token: 'tok-123', id: '1', email: 'ana@exemplo.com', role: 'ADMINISTRADOR' })
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, { ...COMPLETA, team: { ADMINISTRADOR: 2 } }))
    renderDashboard()

    expect(await screen.findByRole('region', { name: 'Equipe' })).toHaveTextContent('Administradores2')
    expect(screen.getByRole('link', { name: 'Cadastrou um membro da equipe' })).toHaveAttribute('href', '/equipe')
  })

  it('menu sanduíche abre com o foco na tela atual e fecha com Esc', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, RESPOSTA_BASE))
    const user = userEvent.setup()
    renderDashboard()

    expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Abrir menu' }))
    expect(screen.getByRole('link', { name: 'Painel' })).toHaveFocus()
    expect(screen.queryByRole('link', { name: 'Equipe' })).not.toBeInTheDocument()

    await user.keyboard('{Escape}')
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Abrir menu' })).toHaveFocus()
  })

  it('sessao expirada (401) volta para a tela Entrar', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(401, { code: 'NAO_AUTENTICADO', message: 'Entre novamente.' }))
    renderDashboard()

    await waitFor(() => expect(screen.getByText('tela-entrar')).toBeInTheDocument())
  })

  it('Sair chama POST /admin/logout com o token e volta para Entrar', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, RESPOSTA_BASE))
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, { status: 'UP' }))
    const user = userEvent.setup()
    renderDashboard()

    await waitFor(() => expect(screen.getByText(/lobby-service/)).toBeInTheDocument())
    await user.click(screen.getByRole('button', { name: 'Sair' }))

    await waitFor(() => expect(screen.getByText('tela-entrar')).toBeInTheDocument())
    expect(fetch).toHaveBeenCalledWith(
      '/admin/logout',
      expect.objectContaining({ method: 'POST', headers: expect.objectContaining({ Authorization: 'Bearer tok-123' }) }),
    )
  })

  it('erro de rede mostra mensagem e nao quebra a tela', async () => {
    vi.mocked(fetch).mockRejectedValueOnce(new TypeError('falhou'))
    renderDashboard()

    const alerta = await screen.findByRole('alert')
    expect(alerta).toHaveTextContent('Não foi possível falar com o servidor')
  })
})
