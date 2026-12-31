package com.gtranca.net

import com.gtranca.engine.Action
import com.gtranca.engine.PlayerView
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.RuleSet
import com.gtranca.engine.SeatBoosters
import com.gtranca.engine.TableBoosters
import com.gtranca.engine.GroupBetLedger
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.DealGuess
import com.gtranca.engine.model.DealStyle
import com.gtranca.engine.model.Match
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

/**
 * Versão do protocolo do multijogador local (§16.1). Aparelhos com versões diferentes **não jogam juntos**: quem recebe
 * uma mensagem de outra versão recusa com [VERSION_MISMATCH_MESSAGE]. Suba a versão a cada mudança incompatível das
 * mensagens.
 *
 * 24 (28/12/2026, §14.5): quatro códigos de robô novos; um aparelho antigo não os conhece e mostraria outro robô no lugar.
 * 25 (29/12/2026, §16.2): conexão de espera entre livres e estado do jogador por mensagem ([RecruitState]).
 * 26 (30/12/2026, §11.3): [SeatView.revealedHands] (mãos reveladas depois do fim da partida); um aparelho antigo não as mostraria.
 */
const val PROTOCOL_VERSION: Int = 26

/** §16.1 texto mostrado a quem tenta jogar com outra versão (sem saber as versões). */
const val VERSION_MISMATCH_MESSAGE: String =
    "O anfitrião está com outra versão do jogo. Atualizem todos os celulares para a mesma versão e criem uma mesa nova."

/**
 * §16.1 o mesmo aviso com as versões de comunicação dos dois lados (a do anfitrião, quando conhecida, e a deste
 * aparelho), para quem atualiza saber qual celular está atrasado.
 */
fun versionMismatchMessage(hostVersion: Int?, mine: Int): String =
    "O anfitrião está com outra versão do jogo (anfitrião: versão ${hostVersion ?: "?"}; você: versão $mine). " +
        "Atualizem todos os celulares para a mesma versão e criem uma mesa nova."

/** §16.5 sessão duplicada: o mesmo jogador entrou por outra conexão, que assumiu o assento. */
const val REPLACED_MESSAGE: String = "Você voltou à mesa por outra conexão; esta foi encerrada."

/**
 * Envelope de toda mensagem. [v] é a versão do protocolo (lida **antes** do resto, para recusar outra versão com clareza);
 * [seq] é o número de sequência do remetente naquela conexão (1, 2, ...): o receptor descarta duplicadas e atrasadas e
 * entrega em ordem (§16.5). `seq = 0` marca uma mensagem de **controle** ([AckOnly], [ResendRequest]), fora da sequência.
 * [ack] é a última mensagem recebida em ordem pelo remetente: o outro lado descarta o que já foi confirmado e reenvia o
 * resto (§16.5 a perdida é reenviada).
 */
@Serializable
data class Envelope(val v: Int, val seq: Long, val p: Payload, val ack: Long = 0)

/** Identificação pública de um participante (§16.5): todos conhecem; **sem** o token. */
@Serializable
data class PlayerInfo(
    val id: Int,
    val name: String,
    /** Ordem de entrada na mesa (0 = anfitrião). */
    val joinOrder: Int,
    val seat: Seat? = null,
    val isHost: Boolean = false,
    /** §16.2 confirmou a posição ("Aguardando início do jogo"); o anfitrião já entra confirmado. */
    val confirmed: Boolean = false,
    /** §16.8 conectado agora; `false` = caiu e o assento está reservado a ele (pode reingressar com o token). */
    val connected: Boolean = true,
    /** §16.9 desistiu: o assento aparece como "VAGO" até o anfitrião decidir na vez dele. */
    val resigned: Boolean = false,
    /** §16.10 posição na sucessão (1 ou 2); 0 = não é sucessor. */
    val successorRank: Int = 0,
    /** §16.2 convidado que ainda não respondeu ao convite (aceito sozinho em 10 s). */
    val invited: Boolean = false,
)

/**
 * Regras da mesa (§16.2): vão **uma única vez**, ao entrar, e não mudam até o fim do jogo. [difficulty] é o id da
 * dificuldade dos robôs (`Difficulty.id` do `:ai`); [robots] são os ids dos personagens escolhidos pelo anfitrião.
 */
@Serializable
data class TableRules(
    val tableName: String,
    val mode: GameMode,
    val rules: RuleSet,
    val targetScore: Int,
    val stake: Int,
    val difficulty: String,
    val robots: List<String> = emptyList(),
    /** §16.2 título das regras ("Clássica", "Tranca Paulista", "Super Tranca" ou "Personalizada"), mostrado no convite. */
    val rulesTitle: String = "",
    /** §17.9 a mesa permite os boosters de skill (o convite informa; o anfitrião recusa os de skill se não). */
    val skillBoosters: Boolean = true,
)

/** Etapa do jogo vista por um assento (mesma ideia de `Stage` do `:app`). */
@Serializable
enum class TableStage { PLAYING, ROUND_OVER, GAME_OVER }

/** Motivo de uma jogada recusada (§16.1); nenhuma recusa altera o jogo. */
@Serializable
enum class RejectReason {
    /** O jogo ainda não começou (ou já terminou). */
    NOT_PLAYING,

    /** Não há pedido em aberto para o assento de quem enviou. */
    NOT_YOUR_TURN,

    /** O pedido não é o em aberto: jogada antiga, repetida ou de outro assento. */
    STALE_REQUEST,

    /** A jogada não está nas jogadas legais; [ActionRejected.ruleError] traz o motivo do motor, quando houver. */
    ILLEGAL,
}

/**
 * Vista de **um** assento (§16.4), enviada só ao celular daquele assento: a [PlayerView] (a mesma que um robô recebe,
 * §14.5) **sem** o perfil de regras (ele foi uma vez, em [TableRules]) mais placar, vez e a última jogada de cada
 * assento. Nunca mãos alheias (fora [revealedHands], só depois do fim da partida, §11.3), monte, mortos (só tamanhos e situação)
 * nem semente.
 *
 * @property history partidas pontuadas; `null` = igual à última enviada (não se reenvia o que não mudou).
 * @property legal jogadas legais do pedido em aberto a este assento (vazio se não é a vez dele).
 * @property requestId pedido em aberto a que [legal] se refere (0 sem pedido); volta em [ProposeAction].
 */
@Serializable
data class SeatView(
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
    val turnRedThrees: List<List<Card>> = emptyList(),
    /** Depois de quantas ações da vez cada 3 vermelho de [turnRedThrees] foi baixado (ordem real da vez). */
    val turnRedThreeAfter: List<List<Int>> = emptyList(),
    val thinkingSeat: Seat? = null,
    val legal: List<Action> = emptyList(),
    val requestId: Long = 0,
    /**
     * §3.6 estado público do minijogo "distribuição certeira" (igual a [PlayerView.dealGuess]/[RoundState.dealGuess]:
     * inteiramente público, sem carta nenhuma). Protocolo 20: campo novo, com valor padrão `null` (compatível com JSON
     * antigo e com `ignoreUnknownKeys = true`); mesmo assim a versão subiu, seguindo a convenção deste arquivo (ex.:
     * `skillBoosters` em [TableRules], protocolo 19) de nunca deixar dois aparelhos com builds diferentes conversarem
     * "quase" certo: sem o bump, um convidado com o app desatualizado leria esta mensagem sem erro (campo
     * desconhecido ignorado) mas nunca veria o palpite — o mesmo travamento de hoje, só que silencioso.
     */
    val dealGuess: DealGuess? = null,
    /**
     * §1 igual a [PlayerView.shuffleCount]/[RoundState.shuffleCount]: quantas vezes o baralho foi embaralhado
     * nesta partida (público). Protocolo 21: mesma convenção do [dealGuess] acima (campo novo, padrão `1`
     * compatível com JSON antigo, mas com bump de versão para não deixar um convidado desatualizado ler a
     * mensagem sem erro e nunca mostrar a mensagem de embaralhamento certa).
     */
    val shuffleCount: Int = 1,
    /**
     * §3.1 / §3.2 igual a [PlayerView.dealStyle]/[RoundState.dealStyle]: estilo de distribuição sorteado nesta
     * partida (público). Protocolo 22: mesma convenção do [shuffleCount] acima (campo novo, padrão
     * [com.gtranca.engine.model.DealStyle.ONE_BY_ONE] compatível com JSON antigo, mas com bump de versão para não
     * deixar um convidado desatualizado ler a mensagem sem erro e nunca animar a distribuição no estilo certo
     * (a mão de cada um já chega certa por [hand]/[handSizes], calculada pelo anfitrião; só a encenação muda).
     */
    val dealStyle: DealStyle = DealStyle.ONE_BY_ONE,
    /** §11.3 igual a [PlayerView.revealedHands]: as mãos dos outros, **só** depois do fim da partida e com a regra ligada. */
    val revealedHands: List<List<Card>> = emptyList(),
) {
    /** A [PlayerView] do assento, com as regras da mesa recebidas uma vez ([TableRules.rules]). */
    fun toPlayerView(rules: RuleSet): PlayerView = PlayerView(
        mode = mode, seat = seat, side = side, currentSeat = currentSeat, firstSeat = firstSeat, phase = phase,
        result = result, hand = hand, handSizes = handSizes, discardPile = discardPile, stockSize = stockSize,
        mortoStatus = mortoStatus, mortoSizes = mortoSizes, redThrees = redThrees, tables = tables,
        redThreeLog = redThreeLog, turnsBegun = turnsBegun, unsettledMortoSeats = unsettledMortoSeats, rules = rules,
        dealGuess = dealGuess, shuffleCount = shuffleCount, dealStyle = dealStyle, revealedHands = revealedHands,
    )

    companion object {
        /** Monta a vista a partir da [PlayerView] do assento (`viewFor(seat)`), deixando de fora as regras. */
        fun of(
            view: PlayerView,
            roundNumber: Int,
            stage: TableStage,
            totals: List<Int>,
            winner: Side?,
            history: List<RoundRecord>?,
            turnEvents: List<List<PublicEvent>>,
            turnRedThrees: List<List<Card>>,
            turnRedThreeAfter: List<List<Int>> = emptyList(),
            thinkingSeat: Seat?,
            legal: List<Action>,
            requestId: Long,
        ): SeatView = SeatView(
            roundNumber = roundNumber, stage = stage, totals = totals, winner = winner, history = history,
            mode = view.mode, seat = view.seat, side = view.side, currentSeat = view.currentSeat, firstSeat = view.firstSeat,
            phase = view.phase, result = view.result, hand = view.hand, handSizes = view.handSizes,
            discardPile = view.discardPile, stockSize = view.stockSize, mortoStatus = view.mortoStatus,
            mortoSizes = view.mortoSizes, redThrees = view.redThrees, tables = view.tables, redThreeLog = view.redThreeLog,
            turnsBegun = view.turnsBegun, unsettledMortoSeats = view.unsettledMortoSeats, turnEvents = turnEvents,
            turnRedThrees = turnRedThrees, turnRedThreeAfter = turnRedThreeAfter, thinkingSeat = thinkingSeat, legal = legal, requestId = requestId,
            dealGuess = view.dealGuess, shuffleCount = view.shuffleCount, dealStyle = view.dealStyle,
            revealedHands = view.revealedHands,
        )
    }
}

/** Conteúdo de uma mensagem. Convidado → anfitrião: [Hello], sala, [ProposeAction], [Resign]. O resto vai do anfitrião. */
@Serializable
sealed interface Payload

/**
 * Convidado pede para entrar com o [name] (§16.2; sem foto, sem cor do baralho). Com [token] (e o [seat] que ele
 * ocupava) é o **reingresso** (§16.5); sem token, com o jogo em andamento, é um pedido de entrada no meio (§16.7).
 */
@Serializable
@SerialName("hello")
data class Hello(
    val name: String,
    val token: String? = null,
    val seat: Seat? = null,
    /** §16.5 última partida cujo pacote de fim (§16.11) este aparelho recebeu; o anfitrião reenvia o que faltar. */
    val roundOverSeen: Int = 0,
    /** §16.2 foto do perfil, pequena e comprimida, em Base64 (JPEG); `null` = sem foto. Vai uma vez por conexão. */
    val photo: String? = null,
    /** §16.2 chave de presença de quem aceitou o recrutamento: entra no lugar que o recrutador montou (sem novo convite). */
    val inviteKey: String? = null,
) : Payload {
    override fun toString(): String = "Hello(name=$name, seat=$seat, photo=${photo?.length ?: 0})" // nunca registrar o token
}

/**
 * §16.2 foto do perfil do jogador [playerId] (Base64, JPEG pequeno), repassada pelo anfitrião **uma vez** a cada aparelho
 * da mesa (na entrada de cada um e a quem volta ou entra no meio). Quem recebe a guarda só em memória.
 */
@Serializable
@SerialName("photo")
data class PlayerPhoto(val playerId: Int, val photo: String) : Payload {
    override fun toString(): String = "PlayerPhoto($playerId, ${photo.length})"
}

/**
 * §16.2 troca de fotos entre dois jogadores próximos (fora de mesa), numa conexão curta aberta pelo de menor chave: cada
 * lado envia a própria [key] de presença (para o outro saber de quem é) e a [photo] (Base64, JPEG pequeno; `null` = sem
 * foto, vale a inicial). Nada mais trafega nessa conexão.
 */
@Serializable
@SerialName("presencePhoto")
data class PresencePhoto(val key: String, val photo: String? = null) : Payload {
    override fun toString(): String = "PresencePhoto(${photo?.length ?: 0})"
}

/**
 * §16.2 a mesa do recrutador como o chamado/recrutado a vê: o nome dele, o que ele definiu na tela *Iniciar novo jogo*
 * ([rules]) e os lugares ([layout]). Nada oculto (ainda não há cartas nem semente).
 */
@Serializable
data class RecruitTable(val hostName: String, val rules: TableRules, val layout: TableLayout)

/** §16.2 resposta ao convite imediato (recrutado → anfitrião, primeira mensagem da conexão). */
@Serializable
@SerialName("recruitReply")
data class RecruitReply(val key: String, val accepted: Boolean, val reason: RefusalReason? = null) : Payload

/**
 * §16.2 os lugares mudaram (recrutador → chamados e recrutados): o estado **completo** e numerado; [you] é o lugar do
 * destinatário. O destinatário aplica só versão maior que a aplicada.
 */
@Serializable
@SerialName("recruitSync")
data class RecruitSync(val version: Long, val table: RecruitTable, val you: Int) : Payload

/**
 * §16.2 primeira mensagem do jogador próximo ao anfitrião que está montando a mesa (ou que o convidou): conexão de espera
 * ("standby") que depois carrega o convite, a montagem, a saída e o início. [rejoin] = voltou depois de uma queda.
 */
@Serializable
@SerialName("recruitHello")
data class RecruitHello(val key: String, val name: String, val rejoin: Boolean = false) : Payload

/**
 * §16.2 o estado de quem envia, pela conexão de espera (logo depois do [RecruitHello] e a cada mudança): vale mais que o
 * anúncio de presença, que o outro só relê quando a busca recomeça. Os mesmos dados do anúncio, nada além.
 */
@Serializable
@SerialName("recruitState")
data class RecruitState(val name: String, val free: Boolean, val hosting: Boolean, val recruitedBy: String? = null) : Payload

/**
 * §16.2 convite imediato do recrutador, sem prazo (a resposta é [RecruitReply]): a mesa ([table], com aposta, tipo e título
 * da regra) e o lugar [you] do chamado (a posição, Parceiro ou Adversário, vem de [TableLayout.relationOf]).
 */
@Serializable
@SerialName("recruitInvite")
data class RecruitInvite(
    val version: Long,
    val table: RecruitTable,
    val you: Int,
    /** §16.15 tempo que o chamado tem para responder, contado no relógio de **quem recebe** (sem relógios sincronizados). */
    val timeoutMillis: Long = INVITE_TIMEOUT_MILLIS,
) : Payload

/** §16.15 o chamado tem 25 s para responder; sem resposta, vale como recusa. */
const val INVITE_TIMEOUT_MILLIS: Long = 25_000

/** §16.15 folga da rede que o recrutador espera a mais antes de devolver o lugar a VAGO. */
const val INVITE_HOST_GRACE_MILLIS: Long = 2_000

/** §16.15 mensagem de teste das conexões abertas de recrutamento (fora da sequência). */
@Serializable
@SerialName("recruitPing")
data object RecruitPing : Payload

/** §16.15 resposta à mensagem de teste. */
@Serializable
@SerialName("recruitPong")
data object RecruitPong : Payload

/** §16.2 aviso explícito de saída (Wi-Fi do jogo desligado ou saída das telas): quem recebe tira o jogador das listas na hora. */
@Serializable
@SerialName("recruitBye")
data class RecruitBye(val key: String) : Payload

/** §16.2 o recrutado saiu da mesa ("Sair da mesa", `null`) ou saiu sozinho ([RefusalReason.INSUFFICIENT_BALANCE]). */
@Serializable
@SerialName("recruitLeave")
data class RecruitLeave(val reason: RefusalReason? = null) : Payload

/** §16.2 por que o recrutamento acabou do lado do anfitrião. */
@Serializable
enum class RecruitEndReason {
    /** "<anfitrião> tirou você da mesa". */
    REMOVED,

    /** "Mesa encerrada": o anfitrião saiu da montagem ou desligou o Wi-Fi do jogo. */
    CLOSED,

    /** O anfitrião desmarcou antes da resposta (ou não está recrutando): o convite some, sem aviso. */
    CANCELLED,
}

/** §16.2 o anfitrião encerrou o recrutamento deste jogador. */
@Serializable
@SerialName("recruitEnd")
data class RecruitEnd(val reason: RecruitEndReason) : Payload

/**
 * §16.2 o recrutador tocou em Começar Partida: mostrar "Prepare-se!" por **no mínimo** [prepareMillis] e entrar na mesa
 * [tableId] com a própria chave (sem novo convite), até o jogo começar.
 */
@Serializable
@SerialName("recruitStart")
data class RecruitStart(val tableId: String, val prepareMillis: Long = PREPARE_MILLIS) : Payload

/** §16.15 tempo mínimo do "Prepare-se! O jogo vai começar!" nos celulares da mesa. */
const val PREPARE_MILLIS: Long = 1_500

/**
 * Limite do texto Base64 da foto aceito na mesa (~105 KB de JPEG); maior é descartado. A mesa de lugares mostra a foto
 * **inteira** (docs/telas.md 3.3, não mais um recorte pequeno em círculo), por isso o limite subiu de ~15 KB: ainda é
 * uma transferência única e direta (Nearby Bytes), não repetida.
 */
const val MAX_PHOTO_BASE64: Int = 143_360


/**
 * Entrada aceita: o [token] (só deste jogador, §16.5), o id público dele, as regras da mesa (uma vez) e a sala.
 */
@Serializable
@SerialName("welcome")
data class Welcome(
    val token: String,
    val you: Int,
    val rules: TableRules,
    val roster: List<PlayerInfo>,
    /** O jogo já está em andamento (reingresso ou entrada no meio, §16.5, §16.7); `false` = recrutado esperando o início (§16.2). */
    val started: Boolean = false,
    /** Com o jogo em andamento: o personagem de cada assento de robô (índice do assento → id), escolhido pelo anfitrião. */
    val robots: Map<Int, String> = emptyMap(),
) : Payload {
    override fun toString(): String = "Welcome(you=$you)" // nunca registrar o token
}

/** §16.2 motivo de uma recusa do convite ou do pedido de entrada, informado aos dois lados. */
@Serializable
enum class RefusalReason {
    /** O convidado recusou o convite. */
    INVITE_REFUSED,

    /** Saldo menor que a aposta (§14.6): recusa automática. */
    INSUFFICIENT_BALANCE,

    /** O convidado não estava mais ao alcance. */
    OUT_OF_RANGE,

    /** O anfitrião recusou o pedido de entrada. */
    HOST_REFUSED,

    /** Não há robô no lugar de quem entrar (ou as posições já travaram). */
    TABLE_FULL,

    /** §16.2, §16.15 o chamado não respondeu ao convite em 25 s: vale como recusa. */
    NO_RESPONSE,

    /** §16.2 já estava chamado ou recrutado por outro jogador quando o convite chegou: recusa automática. */
    BUSY,
}

/** §16.2 texto em pt-BR do motivo (o mesmo nos dois lados). */
fun refusalMessage(reason: RefusalReason): String = when (reason) {
    RefusalReason.INVITE_REFUSED -> "Recusou o convite."
    RefusalReason.BUSY -> "Já foi chamado por outro jogador."
    RefusalReason.INSUFFICIENT_BALANCE -> "Saldo insuficiente."
    RefusalReason.OUT_OF_RANGE -> "Fora do alcance."
    RefusalReason.HOST_REFUSED -> "O anfitrião recusou."
    RefusalReason.TABLE_FULL -> "Mesa cheia."
    RefusalReason.NO_RESPONSE -> "Não respondeu a tempo."
}

/** Entrada ou mensagem recusada, com o motivo em pt-BR (ex.: [VERSION_MISMATCH_MESSAGE]) e, se for o caso, o de §16.2. */
@Serializable
@SerialName("rejected")
data class Rejected(val message: String, val reason: RefusalReason? = null) : Payload

/** Por que a mesa foi encerrada pelo anfitrião. */
@Serializable
enum class CloseReason {
    /** §16.2 o anfitrião saiu da escolha de posições: a mesa foi desfeita. */
    HOST_LEFT,

    /** §16.7 o anfitrião desligou o Wi-Fi do jogo: robôs assumem os humanos remotos e o jogo segue só no aparelho dele. */
    HOST_OFFLINE,
}

/** A mesa foi encerrada pelo anfitrião: não há o que reingressar nem assumir (§16.10 não se aplica). */
@Serializable
@SerialName("closed")
data class TableClosed(val reason: CloseReason) : Payload

/** §16.9 convidado desiste; aceito a qualquer momento depois do início (não depende da vez). */
@Serializable
@SerialName("resign")
data object Resign : Payload

/** Convidado muda o nome (§16.2). */
@Serializable
@SerialName("rename")
data class Rename(val name: String) : Payload

/** Convidado sai da sala; durante o jogo vale como desistência (§16.9). */
@Serializable
@SerialName("leave")
data object Leave : Payload

/**
 * §16.2, §16.15 Pronto: o recrutado recebeu o [Welcome] e está na mesa. O anfitrião só conta o recrutado como presente
 * (e só deixa de esperá-lo para virar robô) depois dele.
 */
@Serializable
@SerialName("ready")
data object Ready : Payload

/** §16.2 por que o convidado não conseguiu entrar na mesa (cada causa tem o seu texto na tela). */
enum class JoinFailureKind {
    /** O anúncio da mesa não apareceu na busca dentro do prazo. */
    NOT_FOUND,

    /** A mesa apareceu, mas a conexão falhou em todas as tentativas do prazo. */
    CONNECT_FAILED,

    /** Conectou, mas o anfitrião não respondeu. */
    TIMEOUT,
}

/** Falha ao entrar na mesa, com a causa ([kind]). */
class JoinFailure(val kind: JoinFailureKind, message: String, cause: Throwable? = null) : Exception(message, cause)

/** §16.2, §16.15 texto ao recrutado que chega depois de o lugar ter passado para um robô. */
const val SEAT_LOST_MESSAGE: String = "O lugar passou para um robô porque você não chegou a tempo."

/** Sala atualizada, redistribuída a todos a cada alteração (§16.2). */
@Serializable
@SerialName("roster")
data class RosterUpdate(val roster: List<PlayerInfo>) : Payload

/** O anfitrião iniciou o jogo; assentos sem humano ficam com robôs (§16.2). */
@Serializable
@SerialName("started")
data class GameStarted(
    val roster: List<PlayerInfo>,
    /** Personagem de cada assento de robô (índice do assento → id): todos os aparelhos mostram os mesmos robôs. */
    val robots: Map<Int, String> = emptyMap(),
) : Payload

/** Vista do assento do destinatário (§16.4). */
@Serializable
@SerialName("view")
data class ViewUpdate(val view: SeatView) : Payload

/** §16.6 uma partida foi distribuída. */
@Serializable
@SerialName("roundStarted")
data class RoundStarted(val roundNumber: Int) : Payload

/** §16.6 uma jogada processada pelo anfitrião (só informação pública), para cada aparelho animar no seu ritmo. */
@Serializable
@SerialName("played")
data class Played(val roundNumber: Int, val event: PublicEvent, val redThrees: List<RedThreeLaid> = emptyList()) : Payload

/**
 * §16.11 pacote de fim de partida, enviado **só** ao convidado do assento de [view]: o detalhamento §12 ([record], só
 * contagens e pontos), os [totals], o vencedor do jogo se ele terminou ([gameWinner], §13) e a mesa final vista desse
 * assento (só a mão dele). Nada de mãos alheias, monte, mortos ou semente (§16.4). O convidado conduz sozinho as telas de
 * resultado; o que chegar da partida seguinte fica guardado até ele avançar ([GuestSession.advance]).
 */
@Serializable
@SerialName("roundOver")
data class RoundOver(
    val roundNumber: Int,
    val record: RoundRecord,
    val totals: List<Int>,
    val gameWinner: Side? = null,
    val view: SeatView,
) : Payload

/** §13 o jogo terminou. */
@Serializable
@SerialName("finished")
data class GameFinished(val winner: Side, val resigned: Boolean = false) : Payload

/** Convidado propõe a jogada [action] para o pedido [requestId] da vista dele (§16.1). O assento vem da sessão. */
@Serializable
@SerialName("propose")
data class ProposeAction(val requestId: Long, val action: Action) : Payload

/** §16.1 jogada recusada sem alterar o jogo; [ruleError] é o nome do erro do motor (`ActionError`/`MeldError`), se houver. */
@Serializable
@SerialName("actionRejected")
data class ActionRejected(val requestId: Long, val reason: RejectReason, val ruleError: String? = null) : Payload

/** §16.15 mensagem curta de teste do convidado (sem nada a enviar por 5 s), para medir a conexão; o anfitrião só confirma. */
@Serializable
@SerialName("ping")
data object Ping : Payload

/** Controle (fora da sequência): só confirma o recebido ([Envelope.ack]). */
@Serializable
@SerialName("ack")
data object AckOnly : Payload

/** Controle (fora da sequência): faltou a mensagem [from]; reenviar dela em diante (§16.5). */
@Serializable
@SerialName("resend")
data class ResendRequest(val from: Long) : Payload

/** §16.7 pedido de entrada recebido; aguardando a aprovação do anfitrião. */
@Serializable
@SerialName("joinWaiting")
data object JoinWaiting : Payload

/**
 * §16.7 convite de uma **partida em andamento** (anfitrião → jogador livre chamado, primeira resposta ao [Hello] com a
 * chave de presença): as [rules] da mesa, o [seat] oferecido e o [debit] (a aposta cheia no lugar de um robô; 0 no lugar
 * de quem saiu, que herda a aposta retida). Quem recebe responde com [CallReply]; o aceite nunca é automático.
 */
@Serializable
@SerialName("callOffer")
data class CallOffer(val hostName: String, val rules: TableRules, val seat: Seat, val debit: Int) : Payload

/** §16.7 resposta ao [CallOffer] (chamado → anfitrião). Aceitar entra no assento; recusar só limpa a chamada. */
@Serializable
@SerialName("callReply")
data class CallReply(val accepted: Boolean, val reason: RefusalReason? = null) : Payload

/** Tipo de aviso público da mesa (§16.8: todos são avisados de cada ação do anfitrião). */
@Serializable
enum class NoticeKind {
    /** §16.8 o jogador caiu (o assento fica reservado a ele). */
    DISCONNECTED,

    /** §16.5 o jogador reingressou. */
    RECONNECTED,

    /** §16.9 o jogador desistiu: o assento fica "VAGO". */
    RESIGNED,

    /** §16.8 opção 2: um robô assumiu o assento. */
    REPLACED_BY_ROBOT,

    /** §16.8 opção 1: o anfitrião aguarda o jogador. */
    WAITING,

    /** §16.7, §16.8 opção 3: o assento está aberto a outro convidado ("aguardando recrutamento"). */
    SEAT_OPENED,

    /** §16.7 alguém entrou no meio do jogo (aprovado pelo anfitrião). */
    JOINED,

    /** §16.10 o anfitrião mudou ([TableNotice.playerId] é o novo anfitrião). */
    HOST_CHANGED,
}

/** Aviso público a todos (§16.8): [playerId] é o jogador a que se refere, [seat] o assento. Nada oculto. */
@Serializable
@SerialName("notice")
data class TableNotice(
    val kind: NoticeKind,
    val seat: Seat? = null,
    val playerId: Int? = null,
    /** §16.8 personagem do robô que assumiu ([NoticeKind.REPLACED_BY_ROBOT]); sempre um que não estava na mesa. */
    val persona: String? = null,
    /**
     * §16.2 na escolha de posições, por que o robô assumiu ([NoticeKind.REPLACED_BY_ROBOT]): recusa do convite, saldo,
     * fora do alcance; `null` = o jogador saiu (abandono).
     */
    val refusal: RefusalReason? = null,
) : Payload

/** Por que o jogo está pausado (§16.8, §16.9). */
@Serializable
enum class PauseReason {
    /** Chegou a vez de quem caiu. */
    DISCONNECTED,

    /** Chegou a vez de um assento "VAGO" (desistência). */
    VACANT,
}

/**
 * §16.8 o jogo está pausado na vez do [seat] até o anfitrião decidir (ou o jogador voltar). [hostChoice] é a ação já
 * escolhida pelo anfitrião ([NoticeKind.WAITING] ou [NoticeKind.SEAT_OPENED]); `null` enquanto ele não escolheu.
 */
@Serializable
@SerialName("paused")
data class Paused(val seat: Seat, val reason: PauseReason, val hostChoice: NoticeKind? = null) : Payload

/** §16.8 o jogo seguiu (o jogador voltou, um robô assumiu ou alguém entrou). */
@Serializable
@SerialName("resumed")
data object Resumed : Payload

/** §16.13 resultado em moedas deste jogador ao fim do jogo, calculado pelo anfitrião: [received] (já sem a aposta). */
@Serializable
@SerialName("payout")
data class Payout(val stake: Int, val received: Int) : Payload

/**
 * §16.10 **só para os sucessores**: o estado completo do jogo (a única exceção a §16.4), para assumir se o anfitrião cair
 * ou desistir. Vive só em memória no sucessor; nunca vai para disco, registro ou tela. [stateSeq] cresce a cada jogada.
 */
@Serializable
@SerialName("successorState")
data class SuccessorState(
    val stateSeq: Long,
    val match: Match,
    val events: List<PublicEvent>,
    val botRandomCalls: List<Long>,
    /** Todos os humanos da mesa com os tokens (o sucessor precisa deles para receber os reingressos, §16.4). */
    val members: List<MemberRecord>,
    val ledger: GroupBetLedger? = null,
    val nextPlayerId: Int,
    /** Personagens dos assentos de robô, por assento (§16.8 o primeiro não usado substitui). */
    val robotPersonas: Map<Int, String> = emptyMap(),
    /** Maior número de pedido já usado na rede: o novo anfitrião numera os seus depois dele. */
    val requestBase: Long = 0,
    /** §16.10 geração do anfitrião que enviou (0 = o original); quem assume anuncia a seguinte. */
    val epoch: Int = 0,
    /** §16.7, §16.10 assentos abertos a outro convidado (o novo anfitrião os herda). */
    val openSeats: List<Seat> = emptyList(),
    /** §16.8, §16.10 assento da pausa e a escolha já feita pelo anfitrião ([NoticeKind.WAITING]/[NoticeKind.SEAT_OPENED]). */
    val decisionSeat: Seat? = null,
    val decisionChoice: NoticeKind? = null,
    /** §17.4 os boosters de cada assento e as reações usadas: o novo anfitrião os herda. */
    val boosters: TableBoosters = TableBoosters(),
) : Payload {
    override fun toString(): String = "SuccessorState(stateSeq=$stateSeq)" // nunca registrar cartas nem tokens
}

/** Um humano da mesa e o token dele (só no [SuccessorState]). */
@Serializable
data class MemberRecord(val info: PlayerInfo, val token: String) {
    override fun toString(): String = "MemberRecord(${info.id})"
}

/** §16.10 o sucessor confirma o recebimento do [SuccessorState] [stateSeq]. */
@Serializable
@SerialName("successorAck")
data class SuccessorAck(val stateSeq: Long) : Payload

/** §16.10 deixou de ser sucessor: descartar o estado completo. */
@Serializable
@SerialName("successorDrop")
data object SuccessorDrop : Payload

/** §16.10 o anfitrião passou o cargo a este jogador (que já tem o [SuccessorState]): assumir agora. */
@Serializable
@SerialName("becomeHost")
data object BecomeHost : Payload

/**
 * §16.7, §16.13 quanto debitar no celular de quem acaba de entrar no meio do jogo: a aposta da mesa no lugar de um robô;
 * 0 no lugar de quem saiu (herda a aposta retida).
 */
@Serializable
@SerialName("stakeDebit")
data class StakeDebit(val amount: Int) : Payload

/**
 * §17.3 convidado → anfitrião: o seletor da partida [round] foi confirmado com [boosters] (já debitados do inventário do
 * convidado). O anfitrião registra no **assento** (§17.4) e devolve o estado do assento em [SeatBoostersUpdate].
 */
@Serializable
@SerialName("chooseBoosters")
data class ChooseBoosters(val round: Int, val boosters: List<String>) : Payload

/**
 * §17.3 (11/12/2026) convidado → anfitrião: os boosters do **próprio assento** foram alterados **no meio do jogo**,
 * pelo botão "Alterar boosters" da ficha "Seus boosters" — depois da 1ª confirmação ([ChooseBoosters]), a qualquer
 * momento, sem prazo. [boosters] já foi debitado pelo convidado (o custo do que não estava em `everUsed`); o
 * anfitrião só registra ([TableBoosters.update], que preserva `reactionsUsed` e a partida da 1ª confirmação) e
 * devolve o novo estado do assento em [SeatBoostersUpdate]. Protocolo 23: mensagem nova.
 */
@Serializable
@SerialName("updateBoosters")
data class UpdateBoosters(val round: Int, val boosters: List<String>) : Payload

/**
 * §17.4 anfitrião → o jogador do assento: o estado dos boosters do **assento** (escolhidos, reações usadas e a partida a que
 * valem). Vai quando alguém confirma, usa uma reação ou entra no assento (quem herda o assento segue com o que ele tem).
 */
@Serializable
@SerialName("seatBoosters")
data class SeatBoostersUpdate(val state: SeatBoosters) : Payload

/** §17.8 convidado → anfitrião: enviar a reação [reaction] (código de `Reaction`) na partida [round]. */
@Serializable
@SerialName("sendReaction")
data class SendReaction(val round: Int, val reaction: String) : Payload

/** §17.8 anfitrião → todos: o assento [seat] enviou a reação [reaction]; cada aparelho a mostra junto desse assento. */
@Serializable
@SerialName("reactionShown")
data class ReactionShown(val seat: Seat, val reaction: String) : Payload
