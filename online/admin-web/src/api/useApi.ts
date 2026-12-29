import { useCallback, useEffect, useState } from 'react'
import { useSession } from '../auth/SessionContext'
import { apiFetch } from './client'
import { ApiRequestError } from './types'

const GENERIC = 'Algo deu errado. Tente novamente.'

/** Chamada autenticada: sessão vencida (401) volta para Entrar; o resto vira a mensagem do servidor. */
export function useApi() {
  const { session, forceLogout } = useSession()
  const token = session?.token
  return useCallback(
    async <T>(path: string, options: { method?: string; body?: unknown } = {}): Promise<T> => {
      try {
        return await apiFetch<T>(path, { ...options, token })
      } catch (e) {
        if (e instanceof ApiRequestError && e.status === 401) forceLogout()
        throw new Error(e instanceof ApiRequestError ? e.message : GENERIC)
      }
    },
    [token, forceLogout],
  )
}

export function messageOf(e: unknown): string {
  return e instanceof Error ? e.message : GENERIC
}

/** Carrega `path` ao abrir e a cada `reload()`; `path` nulo não carrega nada. */
export function useLoad<T>(path: string | null) {
  const api = useApi()
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(path !== null)
  const [version, setVersion] = useState(0)

  useEffect(() => {
    if (path === null) return
    let cancelled = false
    setLoading(true)
    setError(null)
    api<T>(path)
      .then((r) => !cancelled && setData(r))
      .catch((e: unknown) => !cancelled && setError(messageOf(e)))
      .finally(() => !cancelled && setLoading(false))
    return () => {
      cancelled = true
    }
  }, [api, path, version])

  const reload = useCallback(() => setVersion((v) => v + 1), [])
  return { data, error, loading, reload }
}
