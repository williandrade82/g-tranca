import { useEffect, useRef, useState } from 'react'
import { NavLink, useLocation } from 'react-router-dom'
import { ROLE_LABEL } from '../auth/roles'
import { useSession } from '../auth/SessionContext'

/** Cabeçalho comum das telas autenticadas (§18.7): menu sanduíche à esquerda, título, sessão e Sair. */
export function AppHeader({ title }: { title: string }) {
  const { session, logout } = useSession()
  const { pathname } = useLocation()
  const isAdmin = session?.role === 'ADMINISTRADOR'
  const [open, setOpen] = useState(false)
  const button = useRef<HTMLButtonElement>(null)
  const menu = useRef<HTMLElement>(null)

  useEffect(() => {
    if (open) menu.current?.querySelector<HTMLElement>('a.active, a')?.focus()
  }, [open])

  function close() {
    setOpen(false)
    button.current?.focus()
  }

  const sessao = session && (
    <>
      <span>
        {session.email} · {ROLE_LABEL[session.role]}
      </span>
      <button type="button" onClick={logout}>
        Sair
      </button>
    </>
  )

  return (
    <header className="app-header">
      {/* O menu e o botão ficam juntos: Esc fecha, e sair deles com o Tab também. */}
      <div
        onKeyDown={(e) => {
          if (open && e.key === 'Escape') close()
        }}
        onBlur={(e) => {
          if (e.relatedTarget && !e.currentTarget.contains(e.relatedTarget)) setOpen(false)
        }}
      >
        <button
          ref={button}
          type="button"
          className="menu-botao"
          aria-label={open ? 'Fechar menu' : 'Abrir menu'}
          aria-expanded={open}
          aria-controls="menu-principal"
          onClick={() => setOpen(!open)}
        >
          <span aria-hidden="true">{open ? '✕' : '☰'}</span>
        </button>
        {open && (
          <>
            <div className="menu-fundo" onClick={close} />
            <div id="menu-principal" className="menu-lateral">
              <p className="menu-marca">
                <img src="/img/icone.webp" width={44} height={44} alt="" />
                TRANCA-BOT
              </p>
              <nav ref={menu} aria-label="Navegação principal" onClick={() => setOpen(false)}>
                <NavLink to="/" end>
                  Painel
                </NavLink>
                <NavLink to="/contas">Contas</NavLink>
                <NavLink to="/mesas">Mesas</NavLink>
                <NavLink to="/migracoes">Migrações</NavLink>
                <NavLink to="/loja">Loja</NavLink>
                <NavLink to="/denuncias">Denúncias</NavLink>
                <NavLink to="/testadores">Testadores</NavLink>
                <NavLink to="/comunicacao/modelos" className={pathname.startsWith('/comunicacao') ? 'active' : undefined}>
                  Comunicação
                </NavLink>
                <NavLink to="/auditoria">Auditoria</NavLink>
                {/* §18.7: só administrador cadastra/altera/remove a equipe; leitor e operador nem veem o link. */}
                {isAdmin && <NavLink to="/equipe">Equipe</NavLink>}
              </nav>
              {/* No celular a barra do topo não tem espaço para a sessão: ela fica aqui (styles.css). */}
              <div className="menu-sessao">{sessao}</div>
            </div>
          </>
        )}
      </div>
      <h1>{title}</h1>
      <div className="app-header-session">{sessao}</div>
    </header>
  )
}
