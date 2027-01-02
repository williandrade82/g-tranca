// Espelha os DTOs de `online/admin-api/src/main/kotlin/com/gtranca/online/admin/Api.kt` (Sec18.7).
// Nao duplicar regra aqui: qualquer validacao de negocio mora no admin-api; isto e so o formato da mensagem.

export type Role = 'LEITOR' | 'OPERADOR' | 'ADMINISTRADOR'

export interface LoginRequest {
  email: string
  password: string
}

export interface LoginResponse {
  token: string
  id: string
  email: string
  role: Role
}

/** Mesmo formato de `com.gtranca.online.contracts.ApiError`: codigo estavel + mensagem em pt-BR. */
export interface ApiError {
  code: string
  message: string
}

export class ApiRequestError extends Error {
  constructor(public readonly status: number, public readonly code: string, message: string) {
    super(message)
  }
}

export type ServiceStatusLevel = 'VERDE' | 'AMARELO' | 'VERMELHO'

export interface ServiceHealthInfo {
  name: string
  status: ServiceStatusLevel
  latencyMs: number | null
}

/**
 * GET /admin/dashboard (tela Painel, docs/telas-admin-web.md). Os campos de contagem vem do lobby-service;
 * ficam `null` se o admin-api nao estiver configurado pra chamar ou se o lobby-service nao responder: mostrar
 * "indisponivel" na tela, nunca inventar um numero.
 */
export interface DashboardResponse {
  services: ServiceHealthInfo[]
  playersOnline: number | null
  tablesOpen: number | null
  tablesInGame: number | null
  matchesEndedLastHour: number | null
  grafanaUrl: string | null
  lokiUrl: string | null
  /** Um bloco por aba: `null` = a origem não respondeu ("Indisponível agora"), sem derrubar os outros. */
  accounts: { total: number; recent: AdminAccountSummary[] } | null
  tables: TableView[] | null
  migrations: { total: number; recent: AdminMigrationDto[] } | null
  shop: {
    offers: number
    adjustedOffers: number
    dailyGain: AdminConfigFieldDto
    lastChange: AdminShopConfigHistoryEntryDto | null
  } | null
  testers: Partial<Record<PreviewTesterStatus, number>> | null
  /** Denúncias esperando decisão (§18.14). */
  reportsWaiting: number | null
  email: { status: EmailStatus; templates: number; campaigns: Campaign[] } | null
  audit: AuditEntryResponse[] | null
  /** Também `null` para quem não é administrador (não tem a tela Equipe). */
  team: Partial<Record<Role, number>> | null
}

export type AccountKind = 'CONVIDADO' | 'GOOGLE' | 'EMAIL'

/**
 * Espelha `com.gtranca.online.contracts.AdminAccountSummary`. `email`/`createdMs`: so conta EMAIL tem os dois
 * de verdade; GOOGLE e CONVIDADO ficam `null` (ver comentario do contrato). `blocked` e sempre `false` nesta
 * etapa: bloquear conta ainda nao tem rota (so leitura).
 */
export interface AdminAccountSummary {
  id: string
  kind: AccountKind
  name: string
  email: string | null
  createdMs: number | null
  lastSeenMs: number | null
  blocked: boolean
}

/** GET /admin/accounts: mesmo formato de paginacao das outras listagens (items/total/limit/offset). */
export interface AccountsPageResponse {
  items: AdminAccountSummary[]
  total: number
  limit: number
  offset: number
}

export type TableState = 'ABERTA' | 'EM_JOGO' | 'ENCERRADA'

/** Mesa onde a conta esta sentada AGORA (nao e historico de partidas, ver contrato). */
export interface AdminTableSummary {
  id: string
  name: string
  state: TableState
  updatedMs: number
}

export interface AdminAccountDetail {
  id: string
  kind: AccountKind
  name: string
  email: string | null
  createdMs: number | null
  lastSeenMs: number | null
  blocked: boolean
  currentTables: AdminTableSummary[]
}

export interface AdminWalletDto {
  coins: number
  inventory: Record<string, number>
  migratedLocal: boolean
}

/**
 * GET /admin/accounts/{id}: ficha (lobby) + carteira (economy). `wallet` e `walletUnavailable` juntos
 * distinguem dois casos: `wallet` nulo com `walletUnavailable` falso = a conta genuinamente ainda nao tem
 * carteira online (mostrar "sem carteira online"); `wallet` nulo com `walletUnavailable` true = o
 * economy-service nao respondeu ou nao esta configurado (mostrar "indisponivel", nunca inventar saldo).
 */
export interface AccountDetailResponse {
  account: AdminAccountDetail
  wallet: AdminWalletDto | null
  walletUnavailable: boolean
}

/** POST /admin/accounts/{id}/block|unblock|revoke-sessions (operador+): motivo sempre obrigatorio. */
export interface AccountActionRequest {
  reason: string
  operationId?: string
}

export interface RevokeSessionsResponse {
  revoked: number
}

/**
 * POST /admin/accounts/{id}/reset-password (operador+, so conta `kind === 'EMAIL'`): espelha
 * `com.gtranca.online.contracts.AdminResetPasswordResponse`. `temporaryPassword` vem em texto puro - a UNICA
 * vez que ela aparece; a tela mostra uma vez (copiar + aviso "anote agora") e nunca a guarda depois de fechar
 * o aviso. Repetir a chamada (duplo clique, nova tentativa) gera uma senha DIFERENTE a cada vez - ver KDoc da
 * rota em `Main.kt` (admin-api): essa acao nao e idempotente pelo valor retornado.
 */
export interface ResetPasswordResponse {
  temporaryPassword: string
  sessionsRevoked: number
}

export type TableMode = 'INDIVIDUAL' | 'DUPLAS'
export type TempoDeJogada = 'INDETERMINADO' | 'UM_MINUTO' | 'CINCO_MINUTOS' | 'QUINZE_MINUTOS'
export type Punicao = 'SEM_PUNICAO' | 'PERDE_APOSTA'
export type Visibilidade = 'PRIVADA' | 'PUBLICA'
export type BotLevel = 'FACIL' | 'MEDIO' | 'DIFICIL'
export type BotProfile = 'JOVEM' | 'CIENTISTA' | 'SOBRIO' | 'COLECIONADORA' | 'ALTERNATIVO' | 'MISTERIOSA' | 'ATLETA' | 'ROQUEIRA'
export type SeatKind = 'VAGO' | 'HUMANO' | 'ROBO'

/** Espelha `com.gtranca.online.contracts.TableRules`: regras e critérios da mesa, imutáveis depois de iniciar. */
export interface TableRules {
  mode: TableMode
  targetScore: number
  bet: number
  skillBoostersAllowed: boolean
  tempoDeJogada: TempoDeJogada
  punicao: Punicao
  visibilidade: Visibilidade
  robotLevel: BotLevel
}

export interface SeatView {
  index: number
  kind: SeatKind
  guestId: string | null
  name: string | null
  photoUrl: string | null
  profile: BotProfile | null
  level: BotLevel | null
}

/** Espelha `com.gtranca.online.contracts.TableView` (tela Mesas, docs/telas-admin-web.md): mesma forma pra
 * lista e pra ficha - id, anfitrião, estado, regras, assentos. */
export interface TableView {
  id: string
  hostId: string
  hostName: string
  state: TableState
  rules: TableRules
  seats: SeatView[]
  name: string
}

/** GET /admin/tables: TODO estado (ao contrário da lista pública do app, que nunca mostra ENCERRADA). */
export interface TablesPageResponse {
  items: TableView[]
  total: number
  limit: number
  offset: number
}

/** POST /admin/tables/{id}/close (operador+): motivo sempre obrigatório. Idempotente em qualquer estado;
 * mesa EM_JOGO devolve a aposta a todos os jogadores (ninguém é punido). */
export interface CloseTableRequest {
  reason: string
  operationId?: string
  /** O estado que o operador viu ao confirmar o aviso (ver `TableDetail.openConfirm`): se a mesa tiver virado
   * EM_JOGO entre a ficha abrir e o clique, e este campo nao for EM_JOGO, o admin-api recusa com 409. */
  expectedState?: TableState
}

/** Espelha `com.gtranca.online.contracts.AdminLedgerEntryDto` (livro-razao, tela Economia). */
export interface AdminLedgerEntryDto {
  reason: string
  coins: number
  boosterId: string | null
  quantity: number
  reference: string | null
  detail: string | null
  key: string
  createdMs: number
}

/** GET /admin/accounts/{id}/ledger. */
export interface LedgerPageResponse {
  items: AdminLedgerEntryDto[]
  total: number
  limit: number
  offset: number
}

/**
 * POST /admin/accounts/{id}/adjust (operador+): motivo e chave de idempotencia SEMPRE obrigatorios (gere um
 * uuid no front antes de confirmar). Pelo menos um ajuste real: `coinsDelta` (pode ser negativo) OU o par
 * `boosterId`/`quantityDelta` (tambem pode ser negativo) - os dois juntos tambem valem. O economy-service
 * nunca deixa saldo nem quantidade negativos (409); nao precisa validar isso de novo aqui, so tratar o erro.
 */
export interface AdminAdjustRequest {
  reason: string
  operationId: string
  coinsDelta?: number
  boosterId?: string
  quantityDelta?: number
}

/** Espelha `com.gtranca.online.contracts.AdminMigrationDto` (Sec18.6): uma migracao de carteira local JA feita. */
export interface AdminMigrationDto {
  accountId: string
  coins: number
  createdMs: number
}

/** GET /admin/migrations: lista GLOBAL (todas as contas), nao de uma conta so. */
export interface MigrationsPageResponse {
  items: AdminMigrationDto[]
  total: number
  limit: number
  offset: number
}

/** Espelha `com.gtranca.online.admin.TeamMember`: um membro da equipe do console. */
export interface TeamMember {
  id: string
  email: string
  role: Role
  createdMs: number
}

/** GET /admin/team: mesmo formato de paginacao das outras listagens. */
export interface TeamListResponse {
  items: TeamMember[]
  total: number
  limit: number
  offset: number
}

/** POST /admin/team (administrador; sem autocadastro): motivo sempre obrigatorio. */
export interface CreateMemberRequest {
  email: string
  password: string
  role: Role
  reason: string
  operationId?: string
}

/** PATCH /admin/team/{id} (administrador): ao menos um de `role`/`password` precisa vir preenchido. */
export interface UpdateMemberRequest {
  role?: Role
  password?: string
  reason: string
  operationId?: string
}

/** DELETE /admin/team/{id} (administrador): motivo no corpo, nunca em query string. */
export interface RemoveMemberRequest {
  reason: string
  operationId?: string
}

/**
 * GET /admin/audit: tela Auditoria (leitor+) - "quem, quando, o que, por que", mais recente primeiro.
 * Espelha `com.gtranca.online.admin.AuditEntryResponse`; nunca o `resultado` bruto (pode ser um JSON de
 * dominio grande, ex. a carteira inteira).
 */
export interface AuditEntryResponse {
  id: number
  operationId: string | null
  whenMs: number
  actorEmail: string
  action: string
  targetId: string | null
  targetEmail: string | null
  reason: string
  detail: string | null
}

export interface AuditPageResponse {
  items: AuditEntryResponse[]
  total: number
  limit: number
  offset: number
}

/** Espelha `com.gtranca.online.contracts.AdminConfigSource` (tela Loja e configuração, §17.10/§18.7). */
export type AdminConfigSource = 'DEFAULT' | 'OVERRIDE'

/** Um campo configurável (preço/quantidade de uma oferta, ou o ganho diário): o valor ATUAL, de onde ele vem
 * e desde quando (`null` quando `source` é `DEFAULT` - nunca mudou). */
export interface AdminConfigFieldDto {
  value: number
  source: AdminConfigSource
  sinceMs: number | null
}

/** Uma das nove ofertas da loja (§17.10): `boosterId` é fixo (catálogo do `:core-engine`, fora do alcance desta
 * tela); só `price`/`quantity` são editáveis. */
export interface AdminShopOfferConfigDto {
  index: number
  boosterId: string
  price: AdminConfigFieldDto
  quantity: AdminConfigFieldDto
}

/** GET /admin/shop-config: preço/quantidade atual de cada oferta e o ganho diário atual. */
export interface AdminShopConfigDto {
  offers: AdminShopOfferConfigDto[]
  dailyGain: AdminConfigFieldDto
}

/** Uma linha do histórico (append-only, nunca se altera): `previousValue` é `null` só na 1ª mudança do campo. */
export interface AdminShopConfigHistoryEntryDto {
  field: string
  value: number
  previousValue: number | null
  reason: string
  operationId: string
  createdMs: number
}

/** GET /admin/shop-config/history?limit=&offset=: mais recente primeiro. */
export interface AdminShopConfigHistoryPage {
  total: number
  entries: AdminShopConfigHistoryEntryDto[]
}

/** POST /admin/shop-config/offer/{index} (administrador): ao menos um de `price`/`quantity` precisa vir preenchido. */
export interface AdminShopOfferAdjustRequest {
  price?: number
  quantity?: number
  reason: string
  operationId: string
}

/** POST /admin/shop-config/daily-gain (administrador). */
export interface AdminShopGainAdjustRequest {
  amount: number
  reason: string
  operationId: string
}

/** Situação de uma inscrição de testador do teste fechado da Google Play (tela Testadores). */
export type PreviewTesterStatus = 'PENDENTE' | 'CADASTRADO' | 'VERIFICAR' | 'EXCLUIDO'

export interface PreviewTester {
  id: number
  name: string
  email: string
  status: PreviewTesterStatus
  createdMs: number
  updatedMs: number
}

/** GET /admin/preview-testers?status=&limit=&offset= (leitor+). [counts] é sempre de todas as situações. */
export interface PreviewTestersPageResponse {
  items: PreviewTester[]
  total: number
  counts: Partial<Record<PreviewTesterStatus, number>>
  limit: number
  offset: number
}

/** PUT /admin/preview-testers/{id} (operador+): nome, e-mail e situação; motivo opcional. */
export interface UpdatePreviewTesterRequest {
  name: string
  email: string
  status: PreviewTesterStatus
  reason?: string
  operationId?: string
}

// ---------- Denúncias de jogadores (§18.14) ----------

export type ReportStatus = 'ESPERANDO' | 'DECIDIDA'
export type ReportReason = 'NOME' | 'FOTO' | 'COMPORTAMENTO' | 'OUTRO'

/** `playerName` e `photoBase64` são a cópia da hora da denúncia; `currentName` nulo = o convidado não existe mais. */
export interface PlayerReport {
  id: number
  createdMs: number
  playerId: string
  playerName: string
  photoBase64: string | null
  reason: ReportReason
  text: string
  reporterId: string | null
  reporterName: string
  currentName: string | null
  hasPhoto: boolean
  blocked: boolean
  otherOpen: number
  decidedMs: number | null
  outcome: { nameRemoved: boolean; photoRemoved: boolean; blocked: boolean } | null
}

/** GET /admin/reports?status=&offset= (leitor+). `waiting` = quantas esperam, sem filtro. */
export interface ReportsPageResponse {
  items: PlayerReport[]
  total: number
  waiting: number
  limit: number
  offset: number
}

/** POST /admin/reports/{id}/decide (operador+). Nenhuma ação marcada = arquivar. */
export interface DecideReportRequest {
  removeName: boolean
  removePhoto: boolean
  block: boolean
  reason: string
  operationId: string
}

// ---------- Comunicação por e-mail (§18.7, docs/telas-admin-web.md) ----------

export type MailSecurity = 'STARTTLS' | 'SSL_TLS' | 'NENHUMA'
export type EmailGroup =
  | 'JOGADORES'
  | 'TESTADORES'
  | 'TESTADORES_PENDENTES'
  | 'TESTADORES_CADASTRADOS'
  | 'TESTADORES_VERIFICAR'
  | 'TODOS'
export type CampaignStatus = 'AGENDADO' | 'ENVIANDO' | 'CONCLUIDO' | 'CANCELADO' | 'ATIVO'
export type EmailFormat = 'MARKDOWN' | 'HTML'
/** Espelha `com.gtranca.online.contracts.PlayerEventType`. */
export type EmailTrigger =
  | 'CONTA_CRIADA'
  | 'SENHA_REDEFINIDA'
  | 'CONTA_BLOQUEADA'
  | 'CONTA_DESBLOQUEADA'
  | 'TESTADOR_INSCRITO'
  | 'TESTADOR_PENDENTE'
  | 'TESTADOR_CADASTRADO'
  | 'TESTADOR_VERIFICAR'
export type RecipientStatus = 'PENDENTE' | 'ENVIANDO' | 'ENVIADO' | 'FALHOU' | 'DESCADASTRADO'

/** GET /admin/email/status (leitor+). */
export interface EmailStatus {
  configured: boolean
  enabled: boolean
  dailyLimit: number
  sentLast24h: number
  pausedUntilMs: number | null
  lastError: string | null
  lastErrorMs: number | null
}

/** A senha nunca vem do servidor: só `passwordSet`. */
export interface EmailSettings {
  host: string
  port: number
  security: MailSecurity
  username: string
  passwordSet: boolean
  fromName: string
  fromEmail: string
  replyTo: string
  dailyLimit: number
  intervalSeconds: number
  publicUrl: string
  enabled: boolean
}

/** GET e PUT /admin/email/settings (administrador). */
export interface EmailSettingsResponse {
  settings: EmailSettings | null
}

/** Sem `password`, o servidor mantém a senha gravada. */
export type UpdateEmailSettingsRequest = Omit<EmailSettings, 'passwordSet'> & { password?: string }

export interface EmailTemplate {
  id: number
  name: string
  subject: string
  body: string
  format: EmailFormat
  createdMs: number
  updatedMs: number
}

export interface EmailTemplatesPage {
  items: EmailTemplate[]
  total: number
  limit: number
  offset: number
}

export interface EmailPreview {
  subject: string
  text: string
  html: string
}

/** GET /admin/email/triggers (leitor+): só os gatilhos ainda sem modelo. */
export interface EmailTriggers {
  available: EmailTrigger[]
}

/** GET /admin/email/unsubscribed (leitor+). */
export interface Unsubscribed {
  email: string
  name: string
  leftMs: number
}

export interface UnsubscribedPage {
  items: Unsubscribed[]
  total: number
  limit: number
  offset: number
}

export interface EmailAudience {
  total: number
  unsubscribed: number
}

export interface Campaign {
  id: number
  templateName: string
  /** Nulo nos envios por gatilho. */
  group: EmailGroup | null
  scheduledMs: number
  status: CampaignStatus
  createdBy: string
  createdMs: number
  startedMs: number | null
  finishedMs: number | null
  counts: Partial<Record<RecipientStatus, number>>
  trigger: EmailTrigger | null
  /** 'HH:mm' do dia seguinte ao evento (horário de Brasília); nulo = no gatilho. */
  time: string | null
}

export interface CampaignsPage {
  items: Campaign[]
  total: number
  limit: number
  offset: number
}

export interface CampaignRecipient {
  email: string
  name: string
  status: RecipientStatus
  error: string | null
  updatedMs: number
}

export interface CampaignDetail {
  campaign: Campaign
  recipients: CampaignRecipient[]
  total: number
  limit: number
  offset: number
}
