import type { Campaign, CampaignStatus, EmailGroup, EmailTrigger, RecipientStatus } from '../api/types'

export const GROUP_LABEL: Record<EmailGroup, string> = {
  TESTADORES: 'Testadores (todos, menos excluídos)',
  TESTADORES_CADASTRADOS: 'Testadores cadastrados',
  TESTADORES_PENDENTES: 'Testadores pendentes',
  TESTADORES_VERIFICAR: 'Testadores a verificar',
  JOGADORES: 'Jogadores com conta de e-mail',
  TODOS: 'Todos (jogadores e testadores)',
}

const PLAYERS_RULE = 'Mande só avisos e novidades do próprio Tranca-Bot, como diz a política de privacidade.'
const TESTERS_RULE = 'Testadores aceitaram receber só mensagens sobre o teste do jogo, como diz a política de privacidade.'

/** O que dispara o e-mail (§18.7). Vai só para a pessoa do evento. */
export const TRIGGER_LABEL: Record<EmailTrigger, string> = {
  CONTA_CRIADA: 'Jogador criou uma conta de e-mail',
  SENHA_REDEFINIDA: 'Equipe redefiniu a senha da conta',
  CONTA_BLOQUEADA: 'Conta foi bloqueada',
  CONTA_DESBLOQUEADA: 'Conta foi desbloqueada',
  TESTADOR_INSCRITO: 'Novo testador se inscreveu no site',
  TESTADOR_PENDENTE: 'Testador mudou para Pendente',
  TESTADOR_CADASTRADO: 'Testador mudou para Cadastrado',
  TESTADOR_VERIFICAR: 'Testador mudou para Verificar',
}

export const triggerRule = (trigger: EmailTrigger): string =>
  trigger.startsWith('TESTADOR') ? TESTERS_RULE : PLAYERS_RULE

export const triggerWhen = (time: string | null): string =>
  time ? `no dia seguinte, às ${time} (horário de Brasília)` : 'na hora em que acontecer'

/** Para quem vai: o grupo ou o gatilho. */
export const campaignTarget = (c: Campaign): string =>
  c.trigger ? `Gatilho: ${TRIGGER_LABEL[c.trigger]}` : c.group ? GROUP_LABEL[c.group] : ''

/** O que a política de privacidade permite mandar a cada grupo (§18.7). */
export const groupRule = (group: EmailGroup): string => (group === 'JOGADORES' ? PLAYERS_RULE : TESTERS_RULE)

export const CAMPAIGN_LABEL: Record<CampaignStatus, string> = {
  AGENDADO: 'Agendado',
  ENVIANDO: 'Enviando',
  CONCLUIDO: 'Concluído',
  CANCELADO: 'Cancelado',
  ATIVO: 'Ativo',
}

export const RECIPIENT_LABEL: Record<RecipientStatus, string> = {
  PENDENTE: 'Na fila',
  ENVIANDO: 'Enviando',
  ENVIADO: 'Enviado',
  FALHOU: 'Falhou',
  DESCADASTRADO: 'Saiu da lista',
}

/** Valor de <input type="datetime-local"> no fuso do navegador. */
export function toLocalInput(ms: number): string {
  const d = new Date(ms)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`
}
