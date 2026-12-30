import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { PreviewTestersList } from './PreviewTestersList'
import { SessionProvider } from '../auth/SessionContext'
import { ProtectedRoute } from '../auth/ProtectedRoute'
import { saveSession } from '../api/session'
import type { PreviewTester, PreviewTestersPageResponse } from '../api/types'

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

function renderPage(path = '/testadores') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <SessionProvider>
        <Routes>
          <Route
            path="/testadores"
            element={
              <ProtectedRoute>
                <PreviewTestersList />
              </ProtectedRoute>
            }
          />
          <Route path="/entrar" element={<p>tela-entrar</p>} />
        </Routes>
      </SessionProvider>
    </MemoryRouter>,
  )
}

const MARIA: PreviewTester = {
  id: 7,
  name: 'Maria da Silva',
  email: 'maria@exemplo.com',
  status: 'PENDENTE',
  createdMs: 1_800_000_000_000,
  updatedMs: 1_800_000_000_000,
}
const JOAO: PreviewTester = { ...MARIA, id: 8, name: 'João Lima', email: 'joao@exemplo.com', status: 'CADASTRADO' }

const COUNTS = { PENDENTE: 1, CADASTRADO: 1, VERIFICAR: 0, EXCLUIDO: 0 }

function page(items: PreviewTester[]): PreviewTestersPageResponse {
  return { items, total: items.length, counts: COUNTS, limit: 50, offset: 0 }
}

function login(role: 'LEITOR' | 'OPERADOR' | 'ADMINISTRADOR') {
  saveSession({ token: 'tok-123', id: '1', email: 'ana@exemplo.com', role })
}

describe('PreviewTestersList (tela Testadores)', () => {
  beforeEach(() => {
    vi.stubGlobal('fetch', vi.fn())
    sessionStorage.clear()
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('mostra os cartões com a quantidade de cada situação e a lista com nome, e-mail e situação', async () => {
    login('LEITOR')
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, page([MARIA, JOAO])))
    renderPage()

    await waitFor(() => expect(screen.getByText('Maria da Silva')).toBeInTheDocument())
    const cartoes = screen.getByRole('region', { name: 'Inscrições por situação' })
    expect(within(cartoes).getByRole('button', { name: '2 Todas' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(cartoes).getByRole('button', { name: '1 Pendente' })).toBeInTheDocument()
    expect(within(cartoes).getByRole('button', { name: '0 Excluído' })).toBeInTheDocument()
    const lista = screen.getByRole('region', { name: 'Lista de inscrições' })
    expect(within(lista).getByText('maria@exemplo.com')).toBeInTheDocument()
    expect(within(lista).getByText('Cadastrado')).toBeInTheDocument()
    // Leitor so ve: sem botao Editar.
    expect(screen.queryByRole('button', { name: /Editar/ })).not.toBeInTheDocument()
  })

  it('o link do Painel (?status=) já abre a lista filtrada', async () => {
    login('LEITOR')
    vi.mocked(fetch).mockResolvedValueOnce(jsonResponse(200, page([JOAO])))
    renderPage('/testadores?status=CADASTRADO')

    expect(await screen.findByRole('button', { name: '1 Cadastrado' })).toHaveAttribute('aria-pressed', 'true')
    expect(vi.mocked(fetch).mock.calls[0][0]).toContain('status=CADASTRADO')
  })

  it('clicar num cartão filtra a lista pela situação; clicar de novo tira o filtro', async () => {
    login('LEITOR')
    vi.mocked(fetch)
      .mockResolvedValueOnce(jsonResponse(200, page([MARIA, JOAO])))
      .mockResolvedValueOnce(jsonResponse(200, page([JOAO])))
      .mockResolvedValueOnce(jsonResponse(200, page([MARIA, JOAO])))
    renderPage()
    await waitFor(() => expect(screen.getByText('Maria da Silva')).toBeInTheDocument())

    await userEvent.click(screen.getByRole('button', { name: '1 Cadastrado' }))
    await waitFor(() => expect(screen.queryByText('Maria da Silva')).not.toBeInTheDocument())
    expect(vi.mocked(fetch).mock.calls[1][0]).toContain('status=CADASTRADO')
    expect(screen.getByRole('button', { name: '1 Cadastrado' })).toHaveAttribute('aria-pressed', 'true')

    await userEvent.click(screen.getByRole('button', { name: '1 Cadastrado' }))
    await waitFor(() => expect(screen.getByText('Maria da Silva')).toBeInTheDocument())
    expect(vi.mocked(fetch).mock.calls[2][0]).not.toContain('status=')
  })

  it('operador edita nome, e-mail e situação e a lista recarrega', async () => {
    login('OPERADOR')
    vi.mocked(fetch)
      .mockResolvedValueOnce(jsonResponse(200, page([MARIA])))
      .mockResolvedValueOnce(jsonResponse(200, { ...MARIA, name: 'Maria S.', status: 'CADASTRADO' }))
      .mockResolvedValueOnce(jsonResponse(200, page([{ ...MARIA, name: 'Maria S.', status: 'CADASTRADO' }])))
    renderPage()
    await waitFor(() => expect(screen.getByText('Maria da Silva')).toBeInTheDocument())

    await userEvent.click(screen.getByRole('button', { name: 'Editar Maria da Silva' }))
    const dialog = screen.getByRole('dialog', { name: 'Editar inscrição' })
    const nome = within(dialog).getByLabelText('Nome completo')
    await userEvent.clear(nome)
    await userEvent.type(nome, 'Maria S.')
    await userEvent.selectOptions(within(dialog).getByLabelText('Situação'), 'CADASTRADO')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Salvar' }))

    await waitFor(() => expect(screen.getByText('Maria S.')).toBeInTheDocument())
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    const [url, init] = vi.mocked(fetch).mock.calls[1]
    expect(url).toBe('/admin/preview-testers/7')
    expect(init?.method).toBe('PUT')
    const body = JSON.parse(String(init?.body))
    expect(body).toMatchObject({ name: 'Maria S.', email: 'maria@exemplo.com', status: 'CADASTRADO' })
    expect(typeof body.operationId).toBe('string')
    expect(body.reason).toBeUndefined()
  })

  it('erro ao salvar fica no diálogo, com a mensagem do servidor', async () => {
    login('ADMINISTRADOR')
    vi.mocked(fetch)
      .mockResolvedValueOnce(jsonResponse(200, page([MARIA])))
      .mockResolvedValueOnce(jsonResponse(409, { code: 'REQUISICAO_INVALIDA', message: 'Este e-mail já está em outra inscrição.' }))
    renderPage()
    await waitFor(() => expect(screen.getByText('Maria da Silva')).toBeInTheDocument())

    await userEvent.click(screen.getByRole('button', { name: 'Editar Maria da Silva' }))
    await userEvent.click(screen.getByRole('button', { name: 'Salvar' }))
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('Este e-mail já está em outra inscrição.'))
    expect(screen.getByRole('dialog', { name: 'Editar inscrição' })).toBeInTheDocument()
  })

  it('lista vazia com filtro explica o filtro', async () => {
    login('LEITOR')
    vi.mocked(fetch)
      .mockResolvedValueOnce(jsonResponse(200, page([MARIA])))
      .mockResolvedValueOnce(jsonResponse(200, page([])))
    renderPage()
    await waitFor(() => expect(screen.getByText('Maria da Silva')).toBeInTheDocument())
    await userEvent.click(screen.getByRole('button', { name: '0 Verificar' }))
    await waitFor(() => expect(screen.getByText('Nenhuma inscrição em "Verificar".')).toBeInTheDocument())
  })
})
