import type { AuditEntryResponse } from '../api/types'

const ACTION_LABEL: Record<string, string> = {
  BLOQUEAR_CONTA: 'Bloqueou uma conta',
  DESBLOQUEAR_CONTA: 'Desbloqueou uma conta',
  ENCERRAR_SESSOES_CONTA: 'Encerrou as sessões de uma conta',
  REDEFINIR_SENHA_CONTA: 'Redefiniu a senha de uma conta',
  AJUSTAR_CARTEIRA: 'Ajustou uma carteira',
  ENCERRAR_MESA: 'Encerrou uma mesa',
  DECIDIR_DENUNCIA: 'Decidiu uma denúncia',
  EDITAR_TESTADOR: 'Editou um testador',
  AJUSTAR_OFERTA_LOJA: 'Ajustou uma oferta da loja',
  AJUSTAR_GANHO_DIARIO: 'Ajustou o ganho diário',
  CONFIGURAR_EMAIL: 'Configurou o servidor de e-mail',
  CRIAR_MODELO_EMAIL: 'Criou um modelo de e-mail',
  EDITAR_MODELO_EMAIL: 'Editou um modelo de e-mail',
  EXCLUIR_MODELO_EMAIL: 'Excluiu um modelo de e-mail',
  REATIVAR_EMAIL: 'Reativou um e-mail',
  AGENDAR_ENVIO_EMAIL: 'Agendou um envio de e-mail',
  CANCELAR_ENVIO_EMAIL: 'Cancelou um envio de e-mail',
  CRIAR_MEMBRO: 'Cadastrou um membro da equipe',
  ALTERAR_MEMBRO: 'Alterou um membro da equipe',
  REMOVER_MEMBRO: 'Removeu um membro da equipe',
}

/** Ação nova no admin-api e ainda sem rótulo aqui aparece com o próprio código. */
export const auditLabel = (action: string): string => ACTION_LABEL[action] ?? action

/** Onde ver o alvo da ação. O que não tem tela própria (ou que o papel não abre) leva à Auditoria. */
export function auditPath({ action, targetId }: AuditEntryResponse, isAdmin: boolean): string {
  const id = targetId && encodeURIComponent(targetId)
  if (id && (action.endsWith('_CONTA') || action === 'AJUSTAR_CARTEIRA' || action === 'DECIDIR_DENUNCIA')) return `/contas/${id}`
  if (id && action.endsWith('_ENVIO_EMAIL')) return `/comunicacao/envios/${id}`
  if (action.endsWith('_MODELO_EMAIL')) return '/comunicacao/modelos'
  if (action === 'REATIVAR_EMAIL') return '/comunicacao/fora-da-lista'
  if (action === 'EDITAR_TESTADOR') return '/testadores'
  if (action === 'AJUSTAR_OFERTA_LOJA' || action === 'AJUSTAR_GANHO_DIARIO') return '/loja'
  if (isAdmin && action === 'CONFIGURAR_EMAIL') return '/comunicacao/configuracao'
  if (isAdmin && action.endsWith('_MEMBRO')) return '/equipe'
  return '/auditoria'
}
