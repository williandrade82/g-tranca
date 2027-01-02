import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { saveSession } from '../api/session'
import type { PlayerReport, ReportsPageResponse } from '../api/types'
import { ProtectedRoute } from '../auth/ProtectedRoute'
import { SessionProvider } from '../auth/SessionContext'
import { ReportsList } from './ReportsList'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const BETO: PlayerReport = {
  id: 7, createdMs: 1_800_000_000_000, playerId: 'E_beto', playerName: 'Beto', photoBase64: '/9j/', reason: 'FOTO', text: 'foto feia',
  reporterId: 'E_ana', reporterName: 'Ana', currentName: 'Santo', hasPhoto: false, blocked: false, otherOpen: 1, decidedMs: null, outcome: null,
}
const page = (items: PlayerReport[], waiting = items.length): ReportsPageResponse => ({ items, total: items.length, waiting, limit: 20, offset: 0 })

function open(role: 'LEITOR' | 'OPERADOR', path = '/denuncias') {
  saveSession({ token: 'tok', id: '1', email: 'ana@exemplo.com', role })
  render(
    <MemoryRouter initialEntries={[path]}>
      <SessionProvider>
        <Routes>
          <Route path="/denuncias" element={<ProtectedRoute><ReportsList /></ProtectedRoute>} />
        </Routes>
      </SessionProvider>
    </MemoryRouter>,
  )
}

const sent = (call: number) => {
  const [url, init] = vi.mocked(fetch).mock.calls[call]
  return { url: String(url), body: init?.body ? (JSON.parse(String(init.body)) as Record<string, unknown>) : null }
}

describe('ReportsList (tela Denúncias, §18.14)', () => {
  beforeEach(() => {
    vi.stubGlobal('fetch', vi.fn())
    sessionStorage.clear()
  })
  afterEach(() => vi.unstubAllGlobals())

  it('mostra a cópia do nome e da foto, o de agora e quem denunciou; leitor não decide', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(200, page([BETO])))
    open('LEITOR')
    expect(await screen.findByRole('link', { name: 'Beto' })).toHaveAttribute('href', '/contas/E_beto')
    expect(screen.getByRole('img', { name: /Foto de Beto/ })).toHaveAttribute('src', 'data:image/jpeg;base64,/9j/')
    expect(screen.getByText('Agora: Santo, sem foto')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Ana' })).toHaveAttribute('href', '/contas/E_ana')
    expect(screen.getByText(/Há outra denúncia esperando/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^(Decidir|Arquivar)/ })).not.toBeInTheDocument()
  })

  it('decidir já vem com a ação do motivo, aceita outras e exige o motivo escrito', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(200, page([BETO]))).mockResolvedValueOnce(json(200, {})).mockResolvedValueOnce(json(200, page([])))
    open('OPERADOR')
    await userEvent.click(await screen.findByRole('button', { name: /^Decidir/ }))
    expect(screen.getByRole('checkbox', { name: /Apagar a foto/ })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: /Apagar o nome/ })).not.toBeChecked()
    await userEvent.click(screen.getByRole('checkbox', { name: /Bloquear a conta/ }))
    expect(screen.getByRole('button', { name: 'Aplicar' })).toBeDisabled()
    await userEvent.type(screen.getByLabelText('Motivo'), 'foto imprópria')
    await userEvent.click(screen.getByRole('button', { name: 'Aplicar' }))
    expect(await screen.findByText('Nenhuma denúncia esperando.')).toBeInTheDocument()
    expect(sent(1).url).toContain('/admin/reports/7/decide')
    expect(sent(1).body).toMatchObject({ removeName: false, removePhoto: true, block: true, reason: 'foto imprópria' })
  })

  it('decidir sem nenhuma ação não envia, e arquivar envia tudo desmarcado', async () => {
    vi.mocked(fetch).mockResolvedValueOnce(json(200, page([BETO])))
    open('OPERADOR')
    await userEvent.click(await screen.findByRole('button', { name: /^Decidir/ }))
    await userEvent.click(screen.getByRole('checkbox', { name: /Apagar a foto/ }))
    await userEvent.type(screen.getByLabelText('Motivo'), 'nada')
    await userEvent.click(screen.getByRole('button', { name: 'Aplicar' }))
    expect(await screen.findByText(/Marque pelo menos uma ação/)).toBeInTheDocument()
    expect(fetch).toHaveBeenCalledTimes(1)
    await userEvent.click(screen.getByRole('button', { name: 'Voltar' }))

    vi.mocked(fetch).mockResolvedValueOnce(json(200, {})).mockResolvedValueOnce(json(200, page([])))
    await userEvent.click(screen.getByRole('button', { name: /^Arquivar/ }))
    await userEvent.type(screen.getByLabelText('Motivo'), 'sem problema')
    await userEvent.click(screen.getByRole('button', { name: 'Arquivar' }))
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(3))
    expect(sent(1).body).toMatchObject({ removeName: false, removePhoto: false, block: false, reason: 'sem problema' })
  })

  it('convidado não tem conta para bloquear, e o erro do servidor fica no diálogo', async () => {
    vi.mocked(fetch)
      .mockResolvedValueOnce(json(200, page([{ ...BETO, playerId: 'abc', currentName: null, photoBase64: null }])))
      .mockResolvedValueOnce(json(409, { code: 'REQUISICAO_INVALIDA', message: 'Esta denúncia já foi decidida por outra pessoa.' }))
    open('OPERADOR')
    expect(await screen.findByText('Agora: o convidado não existe mais')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /^Decidir/ }))
    expect(screen.queryByRole('checkbox', { name: /Bloquear/ })).not.toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Motivo'), 'foto ruim')
    await userEvent.click(screen.getByRole('button', { name: 'Aplicar' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('já foi decidida')
  })

  it('as decididas dizem o que foi feito', async () => {
    const outcome = { nameRemoved: false, photoRemoved: false, blocked: false }
    vi.mocked(fetch).mockResolvedValueOnce(
      json(200, page([
        { ...BETO, decidedMs: 1_800_000_100_000, outcome: { ...outcome, photoRemoved: true, blocked: true } },
        { ...BETO, id: 8, decidedMs: 1_800_000_100_000, outcome },
      ], 0)),
    )
    open('OPERADOR', '/denuncias?status=DECIDIDA')
    expect(await screen.findByText(/foto apagada, conta bloqueada\./)).toBeInTheDocument()
    expect(screen.getByText(/arquivada, sem mudar nada/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^(Decidir|Arquivar)/ })).not.toBeInTheDocument()
    expect(sent(0).url).toContain('status=DECIDIDA')
  })
})
