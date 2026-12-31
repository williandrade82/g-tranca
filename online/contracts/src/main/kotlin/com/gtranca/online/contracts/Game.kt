package com.gtranca.online.contracts

import com.gtranca.engine.Action
import com.gtranca.engine.PlayerView
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.DealGuess
import com.gtranca.engine.model.DealStyle
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RedThreeLaid
import com.gtranca.engine.model.RoundRecord
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideTable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Protocolo da partida online (§18.3). Canal: WebSocket em `/ws/match/{tableId}`.
 *
 * Handshake (HTTP, antes do upgrade): `X-Protocol-Version: <n>` (§18.8) e `Authorization: Bearer <token de convidado>`.
 * O token NUNCA vai na URL (logs do ingress). Recusas do handshake sao [ApiError] com status HTTP.
 *
 * Cliente -> servidor: so [PlayAction] (a jogada que quer fazer) e [Resign]. Servidor -> cliente: so a VISTA DO
 * ASSENTO ([SeatUpdate]) e avisos. Nunca GameState/Match, nem mao alheia, monte, mortos ou semente (§18.3, §16.4).
 */

/** Json do protocolo: o mesmo no servidor, nos testes e no `:online-client`. */
val OnlineJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}

/** Cabecalho de servico a servico (segredo compartilhado, vindo de variavel de ambiente/Secret; nunca no codigo). */
const val INTERNAL_SECRET_HEADER = "X-Internal-Secret"

/** Limites do canal da partida. */
object GameLimits {
    /** Tamanho maximo de uma mensagem do cliente (bytes de texto). Uma [PlayAction] tem poucas centenas. */
    const val MAX_CLIENT_MESSAGE_BYTES = 16 * 1024
}

/**
 * Por que um jogador abandonou (§18.4): desistiu, o tempo da vez esgotou, o anfitriao encerrou a mesa em jogo, ou nenhum
 * humano ficou conectado e a mesa foi destruida ([TODOS_DESCONECTADOS]; so registrado no servidor, nunca vai ao cliente).
 */
@Serializable
enum class AbandonReason { DESISTIU, TEMPO, ANFITRIAO_ENCERROU, TODOS_DESCONECTADOS }

/** Como o jogo terminou (§13, §18.4). */
@Serializable
enum class GameEndReason {
    PONTUACAO, ABANDONO, ANFITRIAO_ENCERROU,

    /** Reservado (antigo descarte por 2 h); o servidor nao o emite mais desde §18.4 "Todos desconectados". */
    INATIVIDADE,
    ERRO,

    /** §18.4: nenhum humano da partida conectado; a mesa foi destruida na hora. */
    TODOS_DESCONECTADOS,

    /**
     * §18.4/§18.7 (decisao de 03/11/2026): o OPERADOR do console de gerenciamento encerrou uma mesa travada -
     * nunca um jogador. Ninguem e punido (todos os humanos recebem a aposta de volta); diferente de
     * [ANFITRIAO_ENCERROU] (que pune quem fechou), nunca reaproveitado com esse sentido.
     */
    ENCERRADO_PELO_OPERADOR,
}

/** Perfis de robo (§14.5). */
@Serializable
enum class BotProfile { JOVEM, CIENTISTA, SOBRIO, COLECIONADORA, ALTERNATIVO, MISTERIOSA, ATLETA, ROQUEIRA }

/** Nivel dos robos (§14.5): Facil = Iniciante, Medio = Maduro, Dificil = Senior. */
@Serializable
enum class BotLevel { FACIL, MEDIO, DIFICIL }

// ---------------------------------------------------------------------------------------------------------------
// Servico a servico (rede interna do cluster, protegido por INTERNAL_SECRET_HEADER)
// ---------------------------------------------------------------------------------------------------------------

/** Quem ocupa um assento ao iniciar a partida. */
@Serializable
sealed interface SeatSpec {
    @Serializable
    @SerialName("human")
    data class Human(val guestId: String, val name: String) : SeatSpec

    @Serializable
    @SerialName("robot")
    data class Robot(val profile: BotProfile, val level: BotLevel) : SeatSpec
}

/**
 * lobby -> game: cria a partida. [seats] tem um item por assento (o indice e o do motor). [rules] traz o `rulesJson`
 * (validado pelo game-service com o motor). [seed] opcional: so para testes reproduziveis.
 */
@Serializable
data class CreateMatchRequest(
    val tableId: String,
    val rules: TableRules,
    val seats: List<SeatSpec>,
    val seed: Long? = null,
)

@Serializable
data class CreateMatchResponse(val tableId: String)

/** lobby -> game: o anfitriao [hostGuestId] encerra a mesa em jogo (§18.4). O lobby e quem sabe quem e o anfitriao. */
@Serializable
data class CloseMatchRequest(val hostGuestId: String)

/**
 * lobby -> game: o OPERADOR (console de gerenciamento, §18.7) encerra uma mesa travada que esta em jogo -
 * diferente de [CloseMatchRequest] (o anfitriao encerrando, §18.4): aqui ninguem e punido, a aposta de TODOS os
 * humanos volta e o aviso aos conectados e honesto ("A mesa foi encerrada pelo suporte."), nunca a mensagem de
 * "o anfitriao encerrou". Sem `hostGuestId`: quem chama e o lobby-service agindo por ordem do admin-api, nao um
 * jogador sentado na partida. [reason] e so para o game-service registrar no log.
 */
@Serializable
data class CloseMatchByOperatorRequest(val reason: String? = null)

/** [alreadyOver]: o jogo ja tinha terminado (nada mais a fazer). */
@Serializable
data class CloseMatchResponse(val alreadyOver: Boolean = false)

/** game -> lobby: o jogo terminou ou foi encerrado; o lobby marca a mesa como ENCERRADA (idempotente). */
@Serializable
data class MatchEndedNotice(val reason: GameEndReason)

/**
 * game -> lobby: quem esta conectado e quem abandonou (§18.2, §18.4); enviado a cada mudanca. O lobby usa para a
 * sucessao do anfitriao (nunca um robo) e para contar os jogadores online.
 *
 * [replacements]: por guestId abandonado que teve um robo assumindo o assento (chave, §18.4), o perfil/nivel dele —
 * o lobby usa para trocar o assento de HUMANO para ROBO na listagem de mesas (achado 19/11/2026: sem isso, a mesa
 * seguia mostrando o nome de quem desistiu, mesmo com o robo jogando de verdade no lugar dele).
 */
@Serializable
data class PresenceNotice(
    val connected: List<String>,
    val abandoned: List<String> = emptyList(),
    val replacements: Map<String, SeatSpec.Robot> = emptyMap(),
)

/** game -> lobby: de quem e este token? (o corpo, nao a URL, leva o token). */
@Serializable
data class ResolveGuestRequest(val token: String)

@Serializable
data class ResolvedGuest(val guestId: String, val name: String)

// ---------------------------------------------------------------------------------------------------------------
// Cliente -> servidor
// ---------------------------------------------------------------------------------------------------------------

@Serializable
sealed interface ClientMessage

/**
 * A jogada que o jogador quer fazer. [seq] cresce a cada mensagem do jogador (1, 2, ...), inclusive entre conexoes
 * (o [Welcome] devolve o ultimo valor visto): igual ou menor que o ultimo e descartada, sem efeito. [stateVersion] e a
 * versao da vista em que o jogador se baseou ([SeatUpdate.version]); diferente da atual = [RejectReason.STALE_STATE].
 * Uma mensagem recusada consome o seu [seq].
 */
@Serializable
@SerialName("play")
data class PlayAction(val seq: Long, val stateVersion: Long, val action: Action) : ClientMessage

/** Desistir (§13.1, §18.4): um robo assume o assento e o jogo segue para os demais. */
@Serializable
@SerialName("resign")
data class Resign(val seq: Long) : ClientMessage

/**
 * §17.3/§18.3: a escolha do seletor de boosters do inicio do jogo (ate 3, §17.2). O servidor sanitiza contra o
 * catalogo e o `skillBoostersAllowed` da mesa (§17.9).
 *
 * [final] `false` = **rascunho**: so GRAVA o que esta marcado na tela agora, sem debitar nada (a tela ainda esta
 * escolhendo); o app manda um **assim que o seletor abre** (com a marcacao pre-preenchida, §17.2) e a cada toque
 * depois — sem isso, quem nao toca em nada antes do prazo confirma SEM boosters, mesmo que a tela mostrasse algo
 * marcado. `true` = **Seguir** (ou o auto-envio do app ao chegar aos 30 s, §16.15): tenta debitar do inventario
 * online (§18.5); o que nao puder ser debitado fica de fora (§17.3).
 *
 * **A selecao TRAVA na primeira tentativa com `final = true`** (do jogador ou do PRAZO DO SERVIDOR, o que chegar
 * primeiro): depois disso, [boosters] deste tipo deixa de importar — um [SelectBoosters] seguinte so faz o servidor
 * TENTAR DE NOVO a mesma lista ja travada (nunca troca por uma lista diferente, mesmo que a tela mude). Isso evita
 * debitar dois boosters diferentes se a resposta da 1a tentativa se perder sem o debito ter de fato falhado. A UI
 * deve desativar a edicao do seletor depois do primeiro Seguir; "Tentar de novo" so reenvia `final = true`.
 *
 * O servidor tem o SEU PROPRIO prazo de 30 s (contado de quando o [BoosterPrompt] foi enviado); se nenhum
 * [SelectBoosters] com [final] = `true` chegar a tempo, ele mesmo confirma com o ULTIMO rascunho recebido (ou sem
 * boosters, se nenhum chegou) — nunca descarta o que a tela tinha selecionado por uma corrida de rede (§17.3 "vale
 * o que estiver selecionado na tela"). Ignorado se o assento ja confirmou, ou se o jogo ja acabou (§18.4: abandonar
 * sem ter confirmado nunca debita por isso).
 */
@Serializable
@SerialName("selectBoosters")
data class SelectBoosters(val boosters: List<String>, val final: Boolean = true) : ClientMessage

/**
 * §17.3/§18.3 (11/12/2026): os boosters do PROPRIO assento, alterados NO MEIO DO JOGO (botao "Alterar boosters" da
 * ficha "Seus boosters"), depois da 1a confirmacao ([SelectBoosters] com `final = true`), a qualquer momento, sem
 * prazo. O servidor so aceita se o assento ja confirmou alguma vez; sanitiza contra o catalogo e `skillBoostersAllowed`
 * (igual a [SelectBoosters]) e tenta debitar do inventario online so o que ainda nao foi cobrado neste `matchId`
 * ([EconomyStore.debitBoosters] e idempotente por id: reequipar algo ja pago nesta partida nao cobra de novo).
 * Responde com [BoostersUpdated] (sucesso) ou [BoosterConfirmFailed] (reusado: falha de rede/economia, "Tentar de
 * novo"); nunca muda `reactionsUsed` nem a partida da 1a confirmacao.
 */
@Serializable
@SerialName("updateBoosters")
data class UpdateBoosters(val boosters: List<String>) : ClientMessage

/**
 * §17.8: o assento envia uma reacao (codigo de `com.gtranca.engine.Reaction`, ex. `clap`) na partida [round]. O servidor
 * so aceita com o b3 confirmado no assento, usos restantes e [round] = partida atual; aceita, gasta 1 uso e repassa
 * [ReactionShown] a todos (inclusive a quem enviou) e [SeatReactions] a quem enviou. Recusada, nada acontece (sem
 * resposta). [seq] como em [PlayAction]: repetida ou atrasada e descartada (nunca gasta dois usos).
 */
@Serializable
@SerialName("react")
data class SendReaction(val seq: Long, val round: Int, val reaction: String) : ClientMessage

// ---------------------------------------------------------------------------------------------------------------
// Servidor -> cliente
// ---------------------------------------------------------------------------------------------------------------

@Serializable
sealed interface ServerMessage

/** Como um assento aparece a todos (sem nada oculto). */
@Serializable
data class SeatInfo(
    val index: Int,
    val kind: SeatKind,
    val name: String,
    /** Robo: perfil e nivel. */
    val profile: BotProfile? = null,
    val level: BotLevel? = null,
    /** Humano: tem conexao agora. Robo: sempre `true`. */
    val connected: Boolean = true,
    /** Humano que desistiu; o assento agora e de um robo ([kind] = ROBO). */
    val resigned: Boolean = false,
    /** Humano: id do convidado, para o app buscar a foto (§18.2) e mostrar no assento. */
    val guestId: String? = null,
    /**
     * §17.3/§18.3: este assento humano ainda nao confirmou o seletor de boosters do jogo (nunca `true` para robo, nem
     * depois de confirmado uma vez: a escolha vale o jogo todo). Serve para a mesa mostrar "Aguardando <nome> escolher
     * os boosters" quando chega a vez de quem ainda nao escolheu (§17.3, como no multijogador local).
     */
    val choosingBoosters: Boolean = false,
)

/** Relogio da vez (§18.4): so existe com tempo de jogada definido, durante a vez de um humano. [leftMs] e o que resta no envio. */
@Serializable
data class TurnClock(val seat: Seat, val limitMs: Long, val leftMs: Long)

/**
 * Primeira mensagem da conexao: o seu assento, as regras da mesa (uma vez) e os assentos. [lastSeq] e o ultimo [seq]
 * aceito para voce: o proximo [PlayAction] deve ter mais que ele. Logo depois vem o [SeatUpdate] atual.
 */
@Serializable
@SerialName("welcome")
data class Welcome(
    val protocolVersion: Int,
    val tableId: String,
    val you: Seat,
    val table: TableRules,
    val ruleSet: RuleSet,
    val seats: List<SeatInfo>,
    val lastSeq: Long,
) : ServerMessage

@Serializable
enum class TableStage { PLAYING, ROUND_OVER, GAME_OVER }

/**
 * Vista de UM assento (§16.4, §18.3): a [PlayerView] do assento (a mesma que um robo recebe) sem o perfil de regras
 * (vai no [Welcome]) mais placar, vez e a ultima jogada de cada assento. So a propria mao; dos outros, tamanhos.
 *
 * @property version contador que sobe a cada mudanca; volta em [PlayAction.stateVersion].
 * @property totals total acumulado por lado (por [Side.index]).
 * @property history partidas ja pontuadas (publicas); `null` = igual ao ultimo enviado (so vai no Welcome, no fim de partida e no fim de jogo).
 * @property turnEvents por assento, as acoes publicas da vez MAIS RECENTE dele nesta partida (§15.3: a jogada e a vez inteira:
 *   comprar/pegar o lixo, baixar, descartar); a vez nova do assento (compra, recusa ou lixo) substitui a lista; vazio no inicio da
 *   partida. Mesma regra do `GameController` do app. Os 3 vermelhos por vez derivam de `redThreeLog` (publico).
 * @property thinkingSeat assento de robo que esta jogando agora (para a pose de pensador).
 * @property turn relogio da vez (§18.4); `null` no tempo indeterminado, entre partidas, na vez de robo ou com o jogo encerrado.
 *   Conte `leftMs` a partir do recebimento (relogios de aparelho e servidor nao sao comparaveis); chega junto de cada vista.
 * @property endReason com `stage` = GAME_OVER: `PONTUACAO` (alvo atingido) ou `ABANDONO` (1x1, o outro desistiu ou estourou o tempo).
 * @property dealGuess §3.6 o mesmo estado publico do palpite que o motor expoe na [PlayerView] do assento.
 * @property turnRedThrees por assento, os 3 vermelhos da vez mais recente dele (§3.5, §6.5); [turnRedThreeAfter] diz depois
 *   de quantas acoes da vez cada um foi baixado. Mesma logica da mesa local.
 * @property legal jogadas legais do assento (vazio se nao e a vez dele): unica fonte para a interface.
 * @property shuffleCount §1 igual a [PlayerView.shuffleCount]: quantas vezes o baralho foi embaralhado nesta
 *   partida. Publico. Sem bump de protocolo (ver [ONLINE_PROTOCOL_VERSION]): e so cosmetico (o aviso de tela,
 *   docs/telas-app.md 3.8.2), igual as reacoes de 25/11/2026 — um app ou servidor desatualizado so mostra "1"
 *   (padrao), nunca quebra nem trava nada.
 * @property dealStyle §3.1 / §3.2 igual a [PlayerView.dealStyle]: estilo de distribuicao sorteado nesta partida.
 *   Publico. Sem bump de protocolo (ver [ONLINE_PROTOCOL_VERSION]): a mao de cada assento ja chega certa por
 *   [hand]/[handSizes] (calculada pelo servidor, que e quem roda o motor de verdade) — um app ou servidor
 *   desatualizado so anima a distribuicao no estilo errado (ONE_BY_ONE por padrao), nunca quebra nem trava nada.
 * @property openingPending §6.7 / §14.2 `openWithMinCardsPastHalfScore`, igual a [PlayerView.openingPending]: por
 *   lado, se ele ainda nao abriu esta partida (achado do usuario, 20/12/2026 — faltava no protocolo online, entao a
 *   pilula "Precisa abrir" nunca aparecia na mesa online, mesmo com a regra ligada e um lado ja tendo passado da
 *   metade da pontuacao-alvo). Sem bump de protocolo: lista vazia (servidor antigo) vira "ninguem pendente" em
 *   [toPlayerView], igual ao padrao de [PlayerView.openingPending] para JSON antigo.
 * @property openingMinCards §6.7 igual a [PlayerView.openingMinCards]: valor exigido para abrir, por lado. Mesma
 *   regra de compatibilidade de [openingPending]: lista vazia vira 7 por lado em [toPlayerView].
 * @property openingBurnedThisTurn §6.7 igual a [PlayerView.openingBurnedThisTurn]: so informativo (texto da vez).
 *   Servidor antigo: `false` (nenhuma tentativa queimada), o mesmo padrao de [PlayerView].
 * @property revealedHands §11.3 igual a [PlayerView.revealedHands]: as maos dos outros assentos, SO depois do fim da partida e com
 *   `revealHandsOnGoOut` ligada na mesa. Sem bump de protocolo: app antigo ignora o campo; servidor antigo nunca o manda e
 *   as maos seguem viradas.
 */
@Serializable
data class OnlineSeatView(
    val version: Long,
    val roundNumber: Int,
    val stage: TableStage,
    val totals: List<Int>,
    val winner: Side? = null,
    val history: List<RoundRecord>? = null,
    val mode: GameMode,
    val seat: Seat,
    val side: Side,
    val currentSeat: Seat,
    val firstSeat: Seat,
    val phase: Phase,
    val result: RoundResult? = null,
    val hand: List<Card>,
    val handSizes: List<Int>,
    val discardPile: List<Card>,
    val stockSize: Int,
    val mortoStatus: List<MortoStatus>,
    val mortoSizes: List<Int>,
    val redThrees: List<List<Card>>,
    val tables: List<SideTable>,
    val redThreeLog: List<RedThreeLaid> = emptyList(),
    val turnsBegun: Int,
    val unsettledMortoSeats: List<Seat> = emptyList(),
    val turnEvents: List<List<PublicEvent>> = emptyList(),
    val thinkingSeat: Seat? = null,
    val legal: List<Action> = emptyList(),
    val turn: TurnClock? = null,
    val endReason: GameEndReason? = null,
    val dealGuess: DealGuess? = null,
    val turnRedThrees: List<List<Card>> = emptyList(),
    val turnRedThreeAfter: List<List<Int>> = emptyList(),
    val shuffleCount: Int = 1,
    val dealStyle: DealStyle = DealStyle.ONE_BY_ONE,
    val openingPending: List<Boolean> = emptyList(),
    val openingMinCards: List<Int> = emptyList(),
    val openingBurnedThisTurn: Boolean = false,
    val revealedHands: List<List<Card>> = emptyList(),
) {
    /** A [PlayerView] do assento, com as regras recebidas no [Welcome]. */
    fun toPlayerView(rules: RuleSet): PlayerView = PlayerView(
        mode = mode, seat = seat, side = side, currentSeat = currentSeat, firstSeat = firstSeat, phase = phase,
        result = result, hand = hand, handSizes = handSizes, discardPile = discardPile, stockSize = stockSize,
        mortoStatus = mortoStatus, mortoSizes = mortoSizes, redThrees = redThrees, tables = tables,
        redThreeLog = redThreeLog, turnsBegun = turnsBegun, unsettledMortoSeats = unsettledMortoSeats, dealGuess = dealGuess, rules = rules,
        shuffleCount = shuffleCount, dealStyle = dealStyle,
        // §6.7: servidor antigo manda listas vazias (nunca as preencheu) — vira o mesmo padrao "ninguem pendente"/7
        // de PlayerView, em vez de uma lista vazia que quebraria sideOf/indexacao por lado.
        openingPending = openingPending.ifEmpty { List(mode.sideCount) { false } },
        openingMinCards = openingMinCards.ifEmpty { List(mode.sideCount) { 7 } },
        openingBurnedThisTurn = openingBurnedThisTurn,
        revealedHands = revealedHands,
    )
}

/**
 * Cada jogada processada (e cada mudanca de partida) gera um destes para TODOS os humanos da mesa, cada um com a
 * vista do SEU assento. [event] e a jogada que causou a mudanca (publica); `null` em mudanca de partida/entrada.
 */
@Serializable
@SerialName("update")
data class SeatUpdate(val event: PublicEvent? = null, val view: OnlineSeatView) : ServerMessage

@Serializable
enum class SeatChange { CONNECTED, DISCONNECTED, RESIGNED, BOOSTERS_CHOSEN }

/** Presenca/assentos mudaram. [seat] e o assento a que [change] se refere; [reason] so em RESIGNED (desistiu ou tempo). */
@Serializable
@SerialName("seats")
data class SeatsChanged(
    val seats: List<SeatInfo>,
    val seat: Int,
    val change: SeatChange,
    val reason: AbandonReason? = null,
) : ServerMessage

@Serializable
enum class RejectReason {
    /** Nao ha partida em andamento (entre partidas ou jogo encerrado). */
    NOT_PLAYING,
    NOT_YOUR_TURN,

    /** [PlayAction.stateVersion] nao e a atual. */
    STALE_STATE,

    /** A jogada nao esta em `legalActions` do assento. */
    ILLEGAL,

    /** §17.3/§18.3: o assento ainda nao confirmou (ou teve confirmado por tempo esgotado) o seletor de boosters. */
    BOOSTERS_PENDING,
}

/**
 * Jogada recusada com o motivo; nada muda no jogo. [refusals] = recusas acumuladas deste jogador. [ruleError] = nome do
 * erro do motor (`ActionError`/`MeldError`) quando a jogada é ilegal, para o app mostrar o texto em pt-BR de sempre.
 */
@Serializable
@SerialName("rejected")
data class Rejected(val seq: Long, val reason: RejectReason, val message: String, val refusals: Int, val ruleError: String? = null) : ServerMessage

/** A conexao foi substituida por outra do mesmo jogador (§18.4); esta sera fechada. */
@Serializable
@SerialName("replaced")
data class Replaced(val message: String) : ServerMessage

/** Voce desistiu; um robo assumiu o assento. A conexao sera fechada. */
@Serializable
@SerialName("resigned")
data class YouResigned(val message: String) : ServerMessage

/** O anfitriao encerrou a mesa em jogo (§18.4): nenhum robo assume; a conexao sera fechada. */
@Serializable
@SerialName("closed")
data class TableClosed(val message: String) : ServerMessage

/** Erro tipado e fatal para a conexao (mensagem invalida, limite de taxa...). */
@Serializable
@SerialName("error")
data class GameError(val code: ErrorCode, val message: String) : ServerMessage

/**
 * §17.3/§18.3: pede ao assento humano a escolha dos boosters do jogo, ANTES de ver a propria mao (nunca enviada a um
 * robo, nem a um assento ja confirmado). O catalogo (nomes, resumos, tipo) e a quantidade de cada booster no
 * inventario online ja sao conhecidos do aplicativo (catalogo compartilhado por `:core-engine`; quantidade por
 * `/economy/{guestId}`, §18.5) — aqui so o que so o servidor sabe: [skillAllowed] = a mesa permite boosters de skill
 * (§17.9). [deadlineMs] e quanto
 * falta do prazo de 30 s a partir de AGORA: conte a partir do recebimento, como em [TurnClock] (relogios de aparelho
 * e servidor nao sao comparaveis). Sem confirmar a tempo, o SERVIDOR decide (§17.3): segue com o que foi enviado por
 * ultimo, ou sem boosters se nada chegou.
 */
@Serializable
@SerialName("boosterPrompt")
data class BoosterPrompt(val skillAllowed: Boolean, val deadlineMs: Long) : ServerMessage

/**
 * §17.3/§18.3: os boosters confirmados deste assento no jogo (ja debitados do inventario online, §18.5); valem o jogo
 * todo e nunca mudam depois. Chega apos um [SelectBoosters] aceito e, de novo, a cada reconexao de um assento ja
 * confirmado (para repor o estado do aparelho sem reconsultar a economia).
 *
 * §17.3/§17.4: vem seguida de **uma ou mais** [SeatUpdate], NUNCA antes desta mensagem ("sem ver a distribuicao das
 * cartas"): a fila de vistas que ficaram esperando enquanto o assento ainda escolhia os boosters (uma por jogada
 * que aconteceu nesse meio-tempo, podendo ser so uma — a de quando o [BoosterPrompt] apareceu, se nada mais mudou),
 * em ordem, seguida de uma vista fresca do estado atual (a unica com o relogio da vez, §18.4, reiniciado). A vista
 * mais antiga da fila pode ter a MESMA `version` da mais recente, se nada mudou nesse meio-tempo; nunca uma `version`
 * menor que a anterior. Passe a lista inteira pelo `SnapshotPacer` de sempre, na ordem recebida.
 *
 * **Invariante (com a economia ligada):** o assento NUNCA recebe um [SeatUpdate] antes desta mensagem — nem ao
 * conectar, nem ao reconectar, nem se o jogo acabar (§18.4) enquanto ele ainda escolhia (nesse caso [boosters] vem
 * vazio: ninguem fica esperando o prazo de 30 s depois que o jogo ja terminou, e nada e debitado por isso).
 */
@Serializable
@SerialName("boostersConfirmed")
data class BoostersConfirmed(val boosters: List<String>, val reactionsUsed: Int = 0) : ServerMessage

/**
 * §17.3/§18.3 (11/12/2026): resposta a um [UpdateBoosters] aceito — os boosters do assento mudaram para [boosters]
 * (ja debitado so o que era novo). Diferente de [BoostersConfirmed]: nao e a 1a confirmacao (nunca muda `reactionsUsed`
 * nem reenvia a fila de vistas — o jogo nao estava esperando nada).
 */
@Serializable
@SerialName("boostersUpdated")
data class BoostersUpdated(val boosters: List<String>, val reactionsUsed: Int = 0) : ServerMessage

/** §17.8: a reacao [reaction] (codigo de `Reaction`) enviada pelo assento [seat], para toda a mesa. */
@Serializable
@SerialName("reactionShown")
data class ReactionShown(val seat: Int, val reaction: String) : ServerMessage

/**
 * §17.8: so para o dono do assento — quantas reacoes ele ja usou na partida [roundNumber] (apos cada envio aceito e
 * ao comecar cada partida, quando os usos recomecam).
 */
@Serializable
@SerialName("seatReactions")
data class SeatReactions(val roundNumber: Int, val reactionsUsed: Int) : ServerMessage

/**
 * §17.3/§18.3: a confirmacao dos boosters falhou agora (rede ou economia fora do ar); NAO fecha a conexao e a selecao
 * enviada nao se perde — o cliente pode mandar [SelectBoosters] de novo (telas.md 3.19 Online: "Tentar de novo").
 */
@Serializable
@SerialName("boosterConfirmFailed")
data class BoosterConfirmFailed(val message: String) : ServerMessage
