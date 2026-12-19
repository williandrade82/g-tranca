package com.gtranca.ui.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.ai.BotPlayer
import com.gtranca.ai.HardBotConfig
import com.gtranca.ai.MediumBot
import com.gtranca.ai.PlayStyle
import com.gtranca.ai.createBot
import com.gtranca.ai.hard.HardBot
import com.gtranca.data.XpDecision
import com.gtranca.engine.Action
import com.gtranca.engine.PlayerView
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.RedLed
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.DealStyle
import com.gtranca.engine.model.Guess
import com.gtranca.engine.model.MeldId
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RuleError
import com.gtranca.engine.model.Seat
import com.gtranca.game.CustomHand
import com.gtranca.game.PlanRanking
import com.gtranca.game.GameConfig
import com.gtranca.game.GameController
import com.gtranca.game.GameSnapshot
import com.gtranca.game.LocalTableDriver
import com.gtranca.game.TableDriver
import com.gtranca.game.HandOrder
import com.gtranca.game.HandPrefs
import com.gtranca.game.HandSort
import com.gtranca.game.Persona
import com.gtranca.game.PersonaGenerator
import kotlinx.coroutines.cancelAndJoin
import com.gtranca.game.BotLevel
import com.gtranca.game.BotProfile
import com.gtranca.game.BotCharacter
import com.gtranca.game.PlayerProfile
import com.gtranca.game.HardEvalMonitor
import com.gtranca.game.HumanPlayer
import com.gtranca.game.HumanTurnResolver
import com.gtranca.game.PlayIntent
import com.gtranca.game.LogRedThreeSource
import com.gtranca.game.RedThreeNotice
import com.gtranca.game.RedThreeSwapSource
import com.gtranca.game.allocateReplacements
import com.gtranca.game.buildMatchRecord
import com.gtranca.game.Resolution
import com.gtranca.game.Stage
import com.gtranca.game.cardClass
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID
import com.gtranca.game.WriteQueue
import com.gtranca.game.toSaved
import com.gtranca.game.savedGameOf
import com.gtranca.game.SaveSnapshot
import com.gtranca.game.RestoredGame
import com.gtranca.game.GamePersistence
import com.gtranca.data.GameResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** Mensagem para o humano (o texto em pt-BR é escolhido na camada de UI). */
sealed interface UiMessage {
    /** Jogada recusada pelo motor; [error] `null` = motivo desconhecido. */
    data class Rejected(val error: RuleError?) : UiMessage

    /** Para descartar, selecione exatamente uma carta. */
    data object SelectOneCardToDiscard : UiMessage

    /** Mesa multijogador com as cartas escondidas: mostre-as para selecionar. */
    data object ShowCardsToPlay : UiMessage
}

/**
 * Encenação de 3 vermelho(s) que entraram na mesa do lado do humano (§6.5): por ação dele ou na distribuição. O
 * motor já os baixou e repôs; até o humano tocar em "Baixar", a mesa não mostra esses 3 vermelhos e a mão não
 * mostra as cartas [hiddenHandCards] (reposição/morto) recebidas na mesma ação.
 */
data class RedThreeReveal(val notice: RedThreeNotice, val hiddenHandCards: Set<Card>)

/** §3.6 qual palpite do minijogo "distribuição certeira" (§3.8.2 do telas-app.md) acabou de resolver. */
enum class DealGuessStage { HAND, MORTO }

/** §3.6 um palpite (partida + etapa) deste aparelho: o modal nunca reabre para um já resolvido (ver [GameUiState.dealGuessDone]) e continua mostrando o mesmo prompt enquanto está enviado, sem resposta (ver [GameUiState.dealGuessSent]). */
data class DealGuessKey(val roundNumber: Int, val stage: DealGuessStage)

/**
 * §3.6 é a vez do humano palpitar: a tela mostra o modal "Cartas para a distribuição"/"Cartas para o Morto".
 * [target] é o número certo (44 ou 22 na mão, sempre 22 no morto) — número **público** das regras
 * (`definition.md` §3.6), mostrado na tela (telas-app.md 3.8.2); o que continua secreto, só do motor, é a
 * **posição** desse número certo dentro de [range] (a faixa fixa que a barra oferece, ajuste de 15/11/2026:
 * 35..55 na mão em duplas, 12..32 na mão em individual, 12..32 no morto em qualquer modo — `dealGuessHandRange`/
 * `dealGuessMortoRange`). O toque único escolhe um número **dentro** de [range]; [target] está sempre nela.
 */
data class DealGuessPrompt(val stage: DealGuessStage, val range: IntRange, val target: Int)

/** §3.6 reação reduzida (pílula) de quem palpitou: confete/borda dourada no acerto, tremor no erro; some sozinha. */
data class DealGuessPillReaction(val correct: Boolean, val id: Long)

/**
 * §3.6 reação pequena, não bloqueante, dentro da mesa, para um palpite resolvido (telas-app.md 3.8.2, ajuste de
 * 15/11/2026): nasce encostada na borda esquerda da área de jogos do próprio lado (`AnimAnchor.SideArea`) e desliza
 * para a direita, em três fases (entrada/repouso/saída) que a UI conduz sozinha a partir deste estado — nunca espera
 * toque nenhum, porque o motor já foi liberado na hora ([GameController.guessRevealDone]), antes mesmo da UI montar
 * esta reação.
 *
 * Unifica os dois casos que antes eram tipos/telas separados: [own] `true` é o próprio jogador deste aparelho
 * (`role == YOU`, antes [DealGuessReveal] — tela cheia, bloqueante até o toque, removida nesta unificação) e `false`
 * é o parceiro em duplas (`role == PARTNER`, o caso original desta classe). A única diferença de comportamento é o
 * tempo de repouso ([GuessSideReactionOverlay] escolhe 1,5 s para [own], 4 s para o parceiro) e o selo de
 * acerto/erro (✓/✗), que só aparece para [own] — a reação do parceiro nunca precisou dele, porque o jogador
 * acompanha o resultado pelo parágrafo de números do próprio cartão.
 *
 * @property target alvo (largura certa) do papel palpitado — número **público** das regras (`definition.md` §3.6:
 *   `dealGuessHandTarget`/`dealGuessMortoTarget`), nunca segredo; mostrado no cartão junto de [guessedWidth].
 * @property guessedWidth largura que o jogador (próprio ou parceiro) realmente escolheu (`Guess.width`, do motor):
 *   [correct] é exatamente `guessedWidth == target`.
 */
data class DealGuessSideReaction(
    val own: Boolean,
    val correct: Boolean,
    val stage: DealGuessStage,
    val id: Long,
    val target: Int,
    val guessedWidth: Int,
)

/** Telas depois de uma partida: anúncio do resultado, pontos (§12), anúncio do fim do jogo e tela final (§13). */
/** Etapas do fim da partida (docs/telas.md 3.9–3.12): mesa final com "Seguir", pontos da partida e, no fim do jogo, o resultado. */
enum class EndScreen { FINAL_TABLE, ROUND_POINTS, FINAL }

/**
 * Estado da tela de jogo. Derivado do [GameSnapshot] (vista do humano) e do estado local da tela; os
 * controles e o destaque vêm de `legalActions` ([GameSnapshot.humanLegal]).
 *
 * @property hand mão na ordem escolhida, sem as cartas ainda escondidas por uma encenação de 3 vermelho.
 * @property customHand blocos da ordem Personalizada (coluna de 3 pretos e coringas + resto), ou `null`.
 * @property highlighted cartas físicas que participam de jogada (por contagem de cópias).
 * @property newCards cartas que acabaram de entrar na mão (compra, reposição, morto, lixo), até a próxima jogada.
 * @property redThrees 3 vermelhos na mesa de cada lado, sem os que ainda estão sendo encenados.
 * @property reveal troca de 3 vermelho do próprio humano sendo encenada (bloqueia a mesa até "Baixar 3 vermelho").
 * @property banner troca de 3 vermelho de outro assento sendo mostrada (some sozinha após a duração da animação).
 */
/** §17.8 uma reação enviada pelo [seat], com o [id] do envio: cada id novo reinicia a animação no centro da tela. */
data class ReactionEvent(val seat: Seat, val reaction: com.gtranca.engine.Reaction, val id: Long)

data class GameUiState(
    val snapshot: GameSnapshot,
    val hand: List<Card>,
    val customHand: CustomHand?,
    val selected: List<Card>,
    val highlighted: Set<Card>,
    val newCards: Set<Card>,
    val sort: HandSort,
    /** O jogador arrastou uma carta para uma posição diferente: a mão não segue mais [sort] até ele tocar em
     * Valor ou Naipe de novo (nem reseta sozinha numa distribuição nova, 16/11/2026). */
    val manualOverride: Boolean,
    val redThrees: List<List<Card>>,
    val reveal: RedThreeReveal?,
    /** §6.5 há troca de 3 vermelho do humano ainda não confirmada ("Baixar 3 vermelho"): a mesa fica bloqueada. */
    val ownSwapPending: Boolean,
    val banner: RedThreeNotice?,
    val planChoice: List<Action.TakeDiscardPile>?,
    /** Jogo do próprio lado indicado para receber o topo do lixo (borda dourada). */
    val targetMeld: MeldId? = null,
    /** A indicação para pegar o lixo não casou com nenhum plano: modal *Não dá para pegar assim*. */
    val takeMistake: Resolution.TakeMistake? = null,
    /** "Baixar" com mais de uma possibilidade: opções (conjunto novo/acréscimos), a que mais pontua primeiro. */
    val meldChoice: List<Action>? = null,
    val confirmDecline: Boolean,
    val confirmResign: Boolean,
    val message: UiMessage?,
    val endScreen: EndScreen?,
    /** Cartas voando agora (animações da mesa); vazio com animações desligadas. */
    val flights: List<CardFlight> = emptyList(),
    /** Voos de jogadas que esperam na fila o pouso dos anteriores (telas.md 3.8.1 R1, R6): ainda não começaram. */
    val queuedFlights: List<CardFlight> = emptyList(),
    /** R6: cartas de cada assento (índice) ainda a caminho do morto: a pílula não as conta antes de pousarem. Preenchido pela tela. */
    val heldBack: Map<Int, Int> = emptyMap(),
    /**
     * §3.8.1 R12 (achado do usuário, 19/11/2026): cartas de cada MORTO (índice) ainda a caminho na distribuição
     * inicial — a pilha dele só conta as que já pousaram (igual a [heldBack], mas na direção contrária: cartas
     * chegando NO morto, não saindo dele). Sem isto o monte do morto aparecia cheio desde o 1º quadro, antes de
     * qualquer voo de verdade pousar nele; com isto, começa vazio e cresce carta a carta, como a mão. Preenchido
     * pela tela.
     */
    val mortoPending: Map<Int, Int> = emptyMap(),
    /** telas-app.md 3.8.1 R12: cartas do monte da distribuição ainda voando até ele (a tela preenche, como [mortoPending]). */
    val stockPending: Int = 0,
    /**
     * telas-app.md R13: eventos da última jogada de cada assento (índice) já mostrados na pílula (`LastTurnSymbols`):
     * atrasados em relação a `snapshot.turnEvents` até os voos daquela jogada pousarem ([TableAnimations.latchedTurnEvents]).
     * Preenchido pela tela, como [heldBack]; vazio (lista) = nada preenchido ainda, usa o do snapshot direto.
     */
    val lastTurnEvents: List<List<PublicEvent>> = emptyList(),
    /**
     * §3.5/§6.5 (achado do usuário, 16/12/2026): como [lastTurnEvents], mas para os 3 vermelhos baixados na vez de
     * cada assento ([GameSnapshot.turnRedThrees]) — sem isto, o naipe do 3 vermelho aparecia no registro de jogadas
     * assim que o motor resolvia a troca, antes da própria animação dela (ou antes da distribuição terminar, se foi
     * baixado no início da 1ª vez). Preenchido pela tela, como [lastTurnEvents].
     */
    val lastTurnRedThrees: List<List<Card>> = emptyList(),
    /** Ver [lastTurnRedThrees]: "depois de quantas ações" de cada 3 vermelho ([GameSnapshot.turnRedThreeAfter]), travado junto. */
    val lastTurnRedThreeAfter: List<List<Int>> = emptyList(),
    /**
     * §3.5/§6.5 (achado do usuário, vídeo, 17/12/2026): os 3 vermelhos cuja encenação (`redThreeSwap`) ainda não foi
     * sequer criada — ainda esperando na fila (`Local.swaps`: o próprio aguardando confirmação, "Baixar 3 vermelho",
     * ou o de outro assento aguardando o aviso e o ritmo "um de cada vez") — mesma carta-a-carta que já tira essas
     * cartas de [redThrees] (a mesa). Sem isto, o cursor da tela (`turnRevealCursor`) não tinha como saber que a
     * troca ainda nem começou a animar (nenhum voo pendente dela ainda existe pra travar o cursor) e revelava o
     * naipe no registro assim que a vez do assento chegasse — antes até do aviso/modal da troca aparecer.
     */
    val stagedRedThrees: Set<Card> = emptySet(),
    /** §7 conjuntos que acabaram de virar canastra (destaque curto). */
    val canastaFlashes: List<CanastaFlash> = emptyList(),
    /**
     * Duração efetiva de cada voo, já multiplicada pela escala de animação do sistema (0 = sem animação: com
     * "remover animações", nenhum voo é gerado).
     */
    val animationMillis: Long = 0,
    /** §14.1 perfil de cada assento (vazio se a tela não tem perfis). */
    val personas: List<Persona> = emptyList(),
    /** §3.5 a distribuição ainda está sendo animada: a tela avisa quando termina ([TableEvents.onDealAnimationFinished]). */
    val dealPending: Boolean = false,
    /** Voos da distribuição (a tela espera todos pousarem para avisar que ela terminou). */
    val dealFlightIds: Set<Long> = emptySet(),
    /** Camada "Prepare-se!" sobre a mesa, antes da distribuição da 1ª partida. */
    val opening: Boolean = false,
    /**
     * §1 (telas-app.md 3.8.2) quantas vezes as cartas foram embaralhadas nesta partida; `null` quando a
     * mensagem já não está mais à vista. Aparece uma vez por partida, antes do 1º palpite da distribuição
     * certeira (§3.6); some sozinha quando a tela chama [TableEvents.onShuffleAnnounceShown] (igual a
     * [message]/[GameViewModel.onMessageShown]).
     */
    val shuffleAnnounce: Int? = null,
    /** Quanto tempo o aviso de troca de 3 vermelho fica na tela antes de fechar sozinho (0 = sem animações). */
    val swapNoticeMillis: Long = 0,
    /** §16.6 multijogador: a vez já chegou, mas este aparelho ainda anima as jogadas anteriores. */
    val turnHeld: Boolean = false,
    /** §16.6 multijogador: a vez de um humano remoto também aparece (não há robô "pensando" nela). */
    val remoteTurns: Boolean = false,
    /** Mesa multijogador: o botão "Esconder cartas" aparece. */
    val canHideHand: Boolean = false,
    /** §17.3 boosters do jogador na partida em andamento (ids do catálogo; vazio = nenhum). */
    val boosters: List<String> = emptyList(),
    /** §17.3 (11/12/2026) ids já debitados nesta partida: a edição no meio do jogo não cobra de novo por eles. */
    val boosterEverUsed: Set<String> = emptySet(),
    /** §17.3 o seletor de boosters da próxima partida está na tela (a partida só começa depois do Seguir). */
    val boosterSelectorPending: Boolean = false,
    /** §17.7 b2 Yellow-LED: as cartas da mão que se encaixam nos jogos do adversário (vazio sem o b2 ou fora da vez). */
    val opponentFits: Map<Card, com.gtranca.engine.OpponentFit> = emptyMap(),
    /** §17.8 b3 Reações: o botão aparece (o booster está na partida). */
    val reactionsEnabled: Boolean = false,
    /** §17.8 quantas reações ainda podem ser enviadas nesta partida (0 a 3). */
    val reactionsLeft: Int = 0,
    /** §17.8 a reação que o jogador acabou de enviar, por alguns segundos ([ownReactionId] muda a cada envio). */
    val ownReaction: com.gtranca.engine.Reaction? = null,
    val ownReactionId: Long = 0,
    /** As cartas da mão estão viradas (só neste aparelho). */
    val handHidden: Boolean = false,
    /** §17.8 reações dos outros assentos à vista agora (assento → reação), junto da pílula de cada um. */
    val seatReactions: Map<Int, com.gtranca.engine.Reaction> = emptyMap(),
    /** §17.8 a reação mais recente à vista (de qualquer assento), animada no centro da tela. */
    val lastReaction: ReactionEvent? = null,
    /** §17.3 mesa multijogador: a partida a que o seletor na tela se refere (0 = contra robôs: a da partida atual). */
    val boosterSelectorRound: Int = 0,
    /**
     * §17.3/§18.3 a vez é de um assento remoto que ainda não confirmou o próprio seletor de boosters: a mesa mostra
     * "Aguardando <nome> escolher os boosters" no lugar do texto de vez de sempre (telas.md 3.19 "Online"/"Multijogador").
     */
    val boostersAwaitingSeat: Seat? = null,
    /**
     * §3.6 reação pequena do palpite do PRÓPRIO jogador deste aparelho (`role == YOU`), ancorada na área de jogos
     * do próprio lado; some sozinha depois de [GameViewModel.OWN_GUESS_REACTION_MILLIS] (15/11/2026, substitui a
     * antiga tela cheia bloqueante — ver [DealGuessSideReaction]).
     */
    val ownGuessReaction: DealGuessSideReaction? = null,
    /**
     * §3.6 (17/11/2026, pedido do usuário) o palpite do PRÓPRIO jogador acabou de resolver e o modal continua
     * aberto, mostrando o selo ✓/✗ ao lado do número escolhido, por [GameViewModel.DEAL_GUESS_MODAL_RESULT_MILLIS]
     * antes de fechar — pausa separada da de [ownGuessReaction] (a reação na mesa, que só começa depois desta aqui
     * terminar). Reaproveita [DealGuessSideReaction] (sempre com `own = true`) só pelos campos que já tinha.
     */
    val dealGuessModalResult: DealGuessSideReaction? = null,
    /** §3.6 reação reduzida (pílula) por assento (índice), enquanto estiver à vista. */
    val dealGuessPills: Map<Int, DealGuessPillReaction> = emptyMap(),
    /** §3.6 reação pequena do palpite do parceiro (duplas), ancorada no canto da mesa; some sozinha. */
    val partnerGuessReaction: DealGuessSideReaction? = null,
    /**
     * §3.6 (achado 25/11/2026, corrigido 26/11/2026) palpites deste aparelho enviados e ainda sem resposta do
     * motor: enquanto a chave (partida + etapa) estiver aqui, [dealGuessPrompt] continua devolvendo o MESMO prompt
     * de antes do envio (nunca `null`, nunca reinicia a barra) — mesmo que uma vista atrasada (ou o `SnapshotPacer`,
     * numa mesa online) chegue nesse meio-tempo ainda pedindo o palpite, e mesmo que `isHumanTurn` já tenha caído
     * esperando o servidor. Some depois de [GameViewModel.DEAL_GUESS_RESEND_MILLIS] sem resolver (envio perdido,
     * rede de segurança do fdbcd17) para o próximo toque poder tentar de novo.
     */
    val dealGuessSent: Set<DealGuessKey> = emptySet(),
    /**
     * §3.6 (achado 25/11/2026) palpites deste aparelho já resolvidos: [dealGuessPrompt] nunca mais reabre para eles,
     * mesmo que chegue (ou o `SnapshotPacer` republique) uma vista atrasada ainda na fase do palpite.
     */
    val dealGuessDone: Set<DealGuessKey> = emptySet(),
    /**
     * §3.6 (`docs/plano-distribuicao-certeira.md`) o número exato que o jogador tocou no indicador, por palpite
     * (partida + etapa) — a fonte de verdade do "congelamento" da barra, hospedada aqui em vez de
     * `remember(prompt)` dentro de [DealGuessModal] (`DealGuessOverlay.kt`): o composable recebe o número tocado
     * como PARÂMETRO (via [GameUiState.dealGuessTappedNumber]), nunca de um estado local — então, mesmo que ele
     * seja desmontado e remontado por qualquer motivo, sempre reconstrói o valor certo a partir do [GameUiState]
     * publicado, a MESMA fonte de verdade de [dealGuessSent]/[dealGuessDone]/[dealGuessModalResult]. Preenchido em
     * `GameViewModel.onGuessDealNumber` (o `number: Int` que o toque pegou do indicador); limpo em
     * `GameViewModel.dispatchDealGuessSideEffects`, junto de [dealGuessModalResult] (nunca antes: o modal mostra
     * o selo ✓/✗ ao lado do número por mais `DEAL_GUESS_MODAL_RESULT_MILLIS` depois de resolver), e no timeout de
     * `GameViewModel.DEAL_GUESS_RESEND_MILLIS` (envio perdido) — nunca vaza entre partidas.
     */
    val dealGuessTapped: Map<DealGuessKey, Int> = emptyMap(),
) {
    val isHumanTurn: Boolean get() = snapshot.isHumanTurn && !ownSwapPending && !turnHeld
    // §3.6 (15/11/2026, ampliado 17/11/2026 com dealGuessModalResult): a antiga tela cheia da reação própria
    // consumia qualquer toque por baixo; a reação pequena de agora (e o selo dentro do modal, antes dela) não
    // cobrem a tela por conta própria, então sem este gate `canDraw`/outros controles ficariam ativos (e tocáveis)
    // com o monte ainda escondido — em individual, o morto é sempre quem abre a partida (`firstSeat`), então a
    // própria vez já começa no instante em que o motor libera a vez (antes do selo do modal, antes da reação).
    private val legal: List<Action> get() = if (ownSwapPending || turnHeld || ownGuessReaction != null || dealGuessModalResult != null) emptyList() else snapshot.humanLegal
    /** §3.6 fases de palpite da distribuição certeira (não são "jogar", "comprar" etc.: nenhum outro controle vale). */
    private val dealGuessPhase: Boolean get() = snapshot.view.phase == Phase.DEAL_GUESS_HAND || snapshot.view.phase == Phase.DEAL_GUESS_MORTO
    val awaitingDraw: Boolean get() = isHumanTurn && snapshot.view.phase == Phase.AWAITING_DRAW
    val playing: Boolean get() = isHumanTurn && snapshot.view.phase == Phase.PLAYING
    val canDraw: Boolean get() = Action.DrawFromStock in legal

    /**
     * §3.6 é a vez do humano palpitar e o modal deve aparecer: `null` fora dessa vez, enquanto a reação pequena do
     * palpite anterior (deste próprio humano, [ownGuessReaction]) ainda não terminou (1,5 s, 15/11/2026 — antes
     * disso era a tela cheia bloqueante até o toque, removida), ou durante o "Prepare-se!" (que cobriria o modal).
     * `dealerSeat`/`mortoDealerSeat` são sempre assentos diferentes (inclusive em individual, §3.6): o humano só
     * palpita uma das duas etapas por partida, nunca as duas. O monte some da mesa no mesmo intervalo (fora daqui:
     * ver [isDealGuessing]).
     *
     * §3.6 (17/11/2026) com [dealGuessModalResult] preenchido, o palpite já resolveu (o motor já foi liberado), mas
     * o modal continua na tela mostrando o selo ✓/✗ — reconstrói o mesmo [DealGuessPrompt] que valia antes de
     * resolver (mesmo `stage`/`range`/`target`), para o `remember(prompt)` do `DealGuessModal` (chave por
     * igualdade estrutural) não perder o número que o jogador tinha congelado no toque.
     *
     * §3.6 (achado 25/11/2026, corrigido 26/11/2026) enquanto a chave (partida + etapa) estiver em [dealGuessSent]
     * (enviada, ainda sem resposta do motor), devolve esse MESMO [DealGuessPrompt] — nunca `null` — mesmo que
     * [isHumanTurn] já tenha caído (mesa online esperando o servidor, KDoc de `DealGuessModal.isHumanTurn`) ou que
     * uma vista atrasada chegue nesse meio-tempo ainda na mesma fase: antes, devolver `null` aqui desmontava
     * `DealGuessModal` de vez ([TableScreen.kt]), perdendo o `frozen` guardado em `remember(prompt)` — a barra
     * reiniciava e a tela parecia "fechar e reabrir" assim que a confirmação chegasse. Só [dealGuessDone] (o
     * palpite já resolvido de verdade) bloqueia para sempre.
     */
    val dealGuessPrompt: DealGuessPrompt?
        get() {
            dealGuessModalResult?.let { result -> return DealGuessPrompt(result.stage, dealGuessRangeFor(result.stage), result.target) }
            val view = snapshot.view
            val stage = when (view.phase) {
                Phase.DEAL_GUESS_HAND -> DealGuessStage.HAND
                Phase.DEAL_GUESS_MORTO -> DealGuessStage.MORTO
                else -> return null
            }
            val key = DealGuessKey(snapshot.roundNumber, stage)
            if (key in dealGuessDone) return null
            if (key in dealGuessSent) {
                // Guarda igual à do motor (`RoundEngine.guessDealRange`): só o morto depende da mão já resolvida;
                // se este palpite foi enviado de verdade, a guarda já valia então — mantida por simetria/segurança.
                if (stage == DealGuessStage.MORTO && view.dealGuess?.hand == null) return null
                return DealGuessPrompt(stage, dealGuessRangeFor(stage), dealGuessTargetFor(stage))
            }
            if (!isHumanTurn || ownGuessReaction != null || opening) return null
            return when (stage) {
                DealGuessStage.HAND -> DealGuessPrompt(stage, dealGuessRangeFor(stage), dealGuessTargetFor(stage))
                DealGuessStage.MORTO -> {
                    // Guarda igual à do motor (`RoundEngine.guessDealRange`: `guess.hand ?: fail(NOT_GUESS_PHASE)`):
                    // só mostra o modal do morto depois do palpite da mão resolvido de verdade.
                    view.dealGuess?.hand ?: return null
                    DealGuessPrompt(stage, dealGuessRangeFor(stage), dealGuessTargetFor(stage))
                }
            }
        }

    /**
     * §3.6 (02/12/2026, achado do usuário: mesa online, errar o palpite reabre o indicador animado) sinal
     * autoritativo de que ESTE palpite específico (partida + etapa) ainda está "em voo" — enviado ao motor, sem
     * resolução vista por este aparelho ainda, ou resolvido mas com o selo ainda na tela. [DealGuessModal] usa
     * **só este sinal** para decidir se destrava o número congelado, nunca [isHumanTurn]/`humanLegal`: numa mesa
     * online, [GameUiState.snapshot] (e portanto [isHumanTurn]) pode publicar uma vista intermediária com
     * `humanLegal` cheio de novo — voltando a `true` — por um motivo que **nada tem a ver** com este palpite (ex.:
     * `OnlineTableDriver.refresh()` reexibe a jogada como pendente quando a versão da vista muda por um evento de
     * OUTRO assento, como um abandono, enquanto a versão enviada ainda não foi confirmada pelo servidor; ou uma
     * recusa `STALE_STATE` chega e o `answered` do condutor volta a zero antes da resolução de verdade aparecer).
     * Antes desta correção, [DealGuessModal] usava [isHumanTurn] para essa decisão (`LaunchedEffect(isHumanTurn,
     * result)`): esse sinal volta a `true` nesses casos SEM que o palpite tenha, de fato, se perdido — o indicador
     * destravava e recomeçava a animar sozinho, e como [dealGuessPrompt] continua igual (mesmo `stage`/`range`/
     * `target`, `remember(prompt)` não percebe a troca), a barra ficava "viva" bem no instante em que a resolução
     * de verdade chegava, mostrando o selo ✓/✗ ao lado de um número ainda subindo e descendo — exatamente o
     * relato do usuário ("a tela fecha e abre... com a animação do indicador"), intermitente porque depende de um
     * evento concorrente raro, não da exatidão do palpite. A correção de 01/12/2026 (commit 05c998c) não cobria
     * este caminho porque ela só unificou, dentro do `GameViewModel`, duas publicações SEPARADAS do próprio
     * `local.update` (a mudança de fase e a reação) numa só — nunca tocou na camada do `TableDriver`/
     * `OnlineTableDriver`, de onde vêm as oscilações de `humanLegal`/`isHumanTurn` que não têm relação com a
     * resolução deste palpite. `true` enquanto [dealGuessModalResult] mostrar o selo deste palpite OU, antes dele,
     * enquanto a fase ainda for de palpite e a chave (partida + etapa) estiver em [dealGuessSent] (enviada, sem
     * resposta do motor ainda) — exatamente as duas janelas em que [dealGuessPrompt] continua devolvendo o mesmo
     * prompt por causa deste palpite específico. `false` fora delas: ou nunca foi tocado (nada a destravar), ou o
     * envio realmente se perdeu ([GameViewModel.DEAL_GUESS_RESEND_MILLIS] sem resolver, [dealGuessSent] já não tem
     * mais a chave) — aí sim o modal deve destravar para aceitar um novo toque.
     */
    val dealGuessAwaitingServer: Boolean
        get() {
            if (dealGuessModalResult != null) return true
            val stage = when (snapshot.view.phase) {
                Phase.DEAL_GUESS_HAND -> DealGuessStage.HAND
                Phase.DEAL_GUESS_MORTO -> DealGuessStage.MORTO
                else -> return false
            }
            return DealGuessKey(snapshot.roundNumber, stage) in dealGuessSent
        }

    /**
     * §3.6 (8ª rodada, 04/12/2026) o número que o jogador tocou para ESTE [dealGuessPrompt] específico, lido direto
     * de [dealGuessTapped] pela mesma chave (partida + etapa) que [dealGuessSent]/[dealGuessDone] já usam — nunca de
     * um `remember` local do composable (ver KDoc de [dealGuessTapped]). `null` enquanto o jogador ainda não tocou
     * (ou o palpite já não é o que está na tela); [DealGuessModal] usa este valor, sozinho, para decidir se congela
     * a barra — nunca `remember(prompt)`.
     */
    val dealGuessTappedNumber: Int?
        get() {
            val stage = dealGuessPrompt?.stage ?: return null
            return dealGuessTapped[DealGuessKey(snapshot.roundNumber, stage)]
        }

    /** Faixa fixa do papel/modo (§3.8.2: 35..55 na mão em duplas, 12..32 nos demais casos) — não muda na partida. */
    private fun dealGuessRangeFor(stage: DealGuessStage): IntRange = if (stage == DealGuessStage.HAND) {
        com.gtranca.engine.model.dealGuessHandRange(snapshot.view.mode)
    } else {
        com.gtranca.engine.model.dealGuessMortoRange()
    }

    /** Alvo público da regra (44/22 na mão, 22 no morto, §3.6) — não muda na partida. */
    private fun dealGuessTargetFor(stage: DealGuessStage): Int = if (stage == DealGuessStage.HAND) {
        com.gtranca.engine.model.dealGuessHandTarget(snapshot.view.mode, snapshot.view.rules)
    } else {
        com.gtranca.engine.model.dealGuessMortoTarget(snapshot.view.rules)
    }

    /**
     * §3.6 o monte fica escondido (em qualquer lugar da mesa que o desenha) enquanto o palpite não termina. O
     * palpite do morto já resolve o motor para [Phase.AWAITING_DRAW] (nenhuma carta troca de lugar com o palpite em
     * si, §3.6): o monte continua escondido até o selo do modal ([dealGuessModalResult], 1,5 s, 17/11/2026) **e**
     * depois a reação pequena do próprio jogador ([ownGuessReaction], outros 1,5 s) terminarem, para a distribuição
     * nunca aparecer antes delas.
     */
    val isDealGuessing: Boolean get() = dealGuessPhase || dealGuessModalResult != null || ownGuessReaction != null

    /** §5.3/§5.5 só com algum plano de pegar o lixo em `legalActions`. */
    val canTakeDiscardPile: Boolean get() = legal.any { it is Action.TakeDiscardPile }
    val canDecline: Boolean get() = Action.DeclineDraw in legal
    /** "Baixar" só quando a seleção forma conjunto novo ou completa um conjunto da mesa (em `legalActions`). */
    val canMeld: Boolean get() = playing && HumanTurnResolver.canMeld(legal, selected)

    /** Jogos do lado que recebem todas as cartas selecionadas de uma vez (destacados na mesa). */
    val addableMelds: Set<MeldId> get() = if (playing) HumanTurnResolver.addTargets(legal, selected) else emptySet()

    /**
     * §17.6 b1 Green-LED: conjuntos já baixados do próprio lado que aceitariam o topo do lixo agora (plano de
     * `Action.TakeDiscardPile` que acrescenta a eles em `legalActions`), com ou sem cartas da mão junto — ao
     * contrário de [addableMelds] (que só vale com cartas selecionadas, para "Baixar"), não depende de [selected]
     * nem de [playing] sozinho: a vez pode estar na etapa de comprar/pegar o lixo. Só com o b1 ativo (como
     * [highlighted]); as cartas da mão de cada plano já ganham o próprio ponto verde por [highlighted].
     */
    val discardAddableMelds: Set<MeldId>
        get() = if (com.gtranca.engine.BoosterCatalog.GREEN_LED !in boosters) emptySet() else legal
            .filterIsInstance<Action.TakeDiscardPile>()
            .mapNotNull { (it.plan as? com.gtranca.engine.DiscardPlan.AddToMeld)?.meldId }
            .toSet()

    /** As cartas selecionadas formam um conjunto novo: a mesa mostra o conjunto vazio. */
    val canCreateNew: Boolean get() = playing && HumanTurnResolver.canCreateNew(legal, selected)

    val canDiscard: Boolean get() = playing && selected.size == 1

    /** A carta selecionada pode ser descartada agora (há um `Discard` dela em `legalActions`). */
    val canDiscardSelected: Boolean
        get() = canDiscard && legal.any { it is Action.Discard && it.card.cardClass == selected.single().cardClass }

    /**
     * §6.7 / §14.2 `openWithMinCardsPastHalfScore`: botão "Queimar jogada" (`Action.BurnOpeningAttempt`), só
     * quando o motor o lista em `legalActions` — na prática, na própria vez, depois de comprar ou pegar o lixo
     * (fase `PLAYING`), enquanto o próprio lado ainda não abriu esta partida.
     */
    val canBurnOpeningAttempt: Boolean get() = playing && Action.BurnOpeningAttempt in legal

    /**
     * §6.7 o próprio lado ainda não abriu esta partida e `Action.Discard` não está em `legalActions` por causa
     * disso: o texto da vez troca para explicar o bloqueio em vez de "Jogue uma carta" (telas-app.md 3.8.3).
     * Só vale durante a própria jogada (depois de comprar/pegar o lixo); fora dela a pílula da mesa já avisa.
     */
    val mustOpenOrBurnBeforeDiscard: Boolean
        get() = playing && snapshot.view.openingPending.getOrElse(snapshot.view.side.index) { false } &&
            legal.none { it is Action.Discard }
}

/**
 * ViewModel da partida: cria o [GameController] (humano no assento 0, bots da dificuldade escolhida),
 * roda o laço no [viewModelScope] e traduz os gestos da tela em ações de `legalActions`
 * ([HumanTurnResolver]). Cada snapshot do controlador é absorvido num único passo ([absorb]), que deriva as
 * cartas novas e as encenações de 3 vermelho de forma consistente com o que a tela mostra.
 */
class GameViewModel(
    config: GameConfig,
    gameSeed: Long = Random.nextLong(),
    computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    botDelayMillis: Long = GameController.DEFAULT_BOT_DELAY_MILLIS,
    /** Troca os bots nos testes; `null` = o bot do nível e do estilo do personagem de cada assento (§14.5). */
    botFactory: ((Seat, Random) -> BotPlayer)? = null,
    private val redThreeSource: RedThreeSwapSource = LogRedThreeSource,
    /** Duração da animação automática de troca de 3 vermelho de outro assento (0 nos testes). */
    private val swapAnimationMillis: Long = DEFAULT_SWAP_ANIMATION_MILLIS,
    /**
     * Duração das animações da mesa (compra, descarte, lixo, baixas, 3 vermelho, canastra); 0 desliga (testes).
     * São só da interface: o laço do controlador não espera por elas.
     */
    private val animationMillis: Long = DEFAULT_ANIMATION_MILLIS,
    /** Velocidade inicial das animações: `true` = [SLOW_FACTOR] vezes mais lenta (Perfil). */
    slowAnimations: Boolean = false,
    /** Jogo salvo a retomar (então [config] e [gameSeed] devem ser os dele), ou `null` para um jogo novo. */
    restored: RestoredGame? = null,
    /** Identificador do jogo (estatísticas contam cada jogo uma vez); o do jogo salvo, ao retomar. */
    private val gameId: String = UUID.randomUUID().toString(),
    /** Onde gravar o jogo, a estatística e as preferências; `null` = não grava (testes). */
    private val persistence: GamePersistence? = null,
    /** Ordem da mão inicial (a preferida do jogador). */
    initialHand: HandPrefs = HandPrefs(),
    /** §14.1 perfil do jogador (nome e avatar); os dos adversários e do parceiro são sorteados pela semente do jogo. */
    playerProfile: PlayerProfile = PlayerProfile(),
    /** §14.1 caminho da foto do jogador no aparelho (vale se o perfil usa foto). */
    playerPhoto: String? = null,
    /** Fila das gravações (fora da thread principal e do laço do jogo; sobrevive ao fim desta tela). */
    private val writes: WriteQueue = WriteQueue.app,
    /** §16 mesa multijogador: quem conduz a mesa no lugar do controlador local; `null` = jogo contra robôs de sempre. */
    externalDriver: TableDriver? = null,
    /** §16 nomes e avatares dos assentos vindos da sala (mudam no jogo: robô substituto, "VAGO"); `null` = sorteio local. */
    private val externalPersonas: StateFlow<List<Persona>>? = null,
    /**
     * §16 mesa multijogador: a vez só é entregue ao jogador depois de terminar as animações deste aparelho (o anfitrião não
     * as espera, §16.6) e a mesa indica a vez também dos humanos remotos.
     */
    private val multiplayer: Boolean = false,
    /**
     * §14.4, §14.5 personagem de cada assento de robô (índice → `BotProfile.code`) como a mesa foi montada (escolhidos e
     * sorteados, na posição escolhida); vazio = sorteio pela semente do jogo (jogos salvos antes da mesa montada).
     */
    private val robots: Map<Int, String> = emptyMap(),
    /** §16.7 o jogo continua de onde estava na tela (virou online no meio): a primeira vista não refaz animação. */
    private val continuing: Boolean = false,
    /** §17.3 boosters do jogo (escolhidos e debitados no início, valem até o fim); no jogo retomado vale o do jogo salvo. */
    initialBoosters: List<String> = emptyList(),
    /**
     * §17.3 inventário de boosters: o seletor é só no início do jogo (antes de o jogo ser criado); as partidas seguintes
     * seguem com os mesmos. `null` = sem boosters (testes e mesa multijogador).
     */
    val boosterInventory: com.gtranca.data.InventoryRepository? = null,
    /**
     * XP de desempenho (`docs/plano-xp.md`, extensão "histórico jogada a jogada"): instante em que o Jogo terminou,
     * gravado no resumo (`MatchRecord.playedAt`). Injetável nos testes; o padrão é o relógio real.
     */
    private val now: () -> Long = { System.currentTimeMillis() },
    /**
     * XP de desempenho (Extensão 4): também avalia pela métrica do Difícil, em segundo plano — custa até
     * `HardBotConfig.timeLimitMillis` (~800 ms) por jogada do humano. **Desligado por padrão** (nos testes e em
     * qualquer tela que não peça explicitamente): quem monta a tela do jogo offline contra robôs liga isto de
     * propósito. Nunca vale no multijogador local (`multiplayer`), mesmo que `true` aqui.
     */
    private val enableHardXp: Boolean = false,
) : ViewModel(), TableEvents {

    private val config = config
    private val gameSeed = gameSeed

    /** O fim do jogo já foi para a fila: nenhuma gravação depois dele (recriaria o salvo apagado). */
    private val finishSent = AtomicBoolean(false)

    /** Laço do controlador local (parado quando o jogo vira online, §16.7). */
    private var runJob: kotlinx.coroutines.Job? = null

    /**
     * XP de desempenho (`docs/plano-xp.md`, Extensão 2): nível de XP do humano capturado uma vez, antes de qualquer
     * jogada deste Jogo poder alterá-lo (só muda em `recordMatch`, no fim de um Jogo) — seguro mesmo num jogo
     * retomado. `null` sem [persistence] (testes) ou sem XP ainda.
     */
    private val humanLevelAtStart: kotlinx.coroutines.Deferred<Double?> = viewModelScope.async {
        persistence?.currentXpLevel()
    }

    /** Extensão 8 (`docs/plano-xp.md`): o mesmo instantâneo de [humanLevelAtStart], já em estrelas. */
    private val humanStarsAtStart: kotlinx.coroutines.Deferred<Int?> = viewModelScope.async {
        persistence?.currentXpStars()
    }

    /** Grava a foto do jogo (na fila, em ordem; falha só é registrada). */
    /**
     * §14.6 a aposta foi mesmo debitada ao começar. Se o saldo já não cobria (a tela da mesa estava desatualizada), o jogo
     * segue sem aposta: nada é salvo com ela nem pago na vitória.
     */
    @Volatile
    private var stakeCharged = true

    /** A configuração do jogo como foi jogada: sem aposta se o débito falhou. */
    private val playedConfig: GameConfig get() = if (stakeCharged) config else config.copy(stake = 0)

    private fun enqueueSave(snapshot: SaveSnapshot) {
        val store = persistence ?: return
        if (finishSent.get()) return
        val tableNow = table
        writes.enqueue { store.save(savedGameOf(gameId, playedConfig, gameSeed, snapshot, drawnForName, robots, tableNow)) }
    }

    /**
     * XP de desempenho (Extensão 7, `docs/plano-xp.md`): a nota do Difícil de uma decisão terminou em segundo
     * plano — talvez bem depois do Jogo já ter sido gravado (a fila de `GameController` sobrevive ao fim desta
     * tela). Corrige o Jogo já salvo pelo [gameId], na fila durável (sobrevive a sair da tela, como [enqueueSave]).
     */
    private fun onHardQualityReady(seat: Seat, decisionIndex: Int, hardQuality: Double) {
        val store = persistence ?: return
        writes.enqueue { store.patchHardQuality(gameId, decisionIndex, hardQuality) }
    }

    // ---- XP de desempenho na mesa multijogador local (`docs/plano-xp.md`, Fase 4, 30/11/2026) ------------------
    //
    // O jogo offline grava a XP a partir de `GameController.xpDecisions` (um `GameController` só, com todos os
    // assentos). Na mesa multijogador local não existe isso: o anfitrião tem um `GameController` com TODOS os
    // assentos (inclusive os convidados, que não devem ter a XP gravada aqui — cada aparelho só a sua), e um
    // convidado não tem motor nenhum, só a `PlayerView`/`humanLegal` do seu assento (`TableDriver`/`GameSnapshot`).
    // Por isso a avaliação roda aqui, em `submit`, com a vista e as legais que a tela já tinha em mãos para validar
    // a própria jogada — "cada aparelho avalia e guarda só o seu jogador", sem sincronizar nada entre aparelhos
    // (decisão original do plano). Nunca roda na mesa online (Fase 5, fora de escopo): `multiplayer` também vale
    // lá, mas `persistence` nunca é passado (`OnlineGame.kt`), então o guard `persistence != null` já basta.

    /** Régua do Médio só desta mesa (mesmo papel de `GameController.xpScorer`); pontua, nunca decide nada. */
    private val mpXpScorer = MediumBot(Random(0))

    /**
     * Régua do Difícil só desta mesa (mesmo papel de `GameController.xpHardScorer`). **Simplificação assumida**:
     * ao contrário do jogo offline, nunca recebe `observe()` das jogadas dos outros assentos — plumbing um
     * histórico público completo entre aparelhos (via rede) ficaria fora do escopo desta fase. A determinização
     * parte de uma `PublicHistory` vazia a cada avaliação: ainda funciona (mesmo contrato de `null` quando a busca
     * não tem o que discriminar), só um pouco menos afiada que a do jogo offline.
     */
    private val mpHardScorer = HardBot(Random(1), HardBotConfig.DEFAULT)

    private val mpXpLock = Any()
    private val mpDecisions = mutableListOf<XpDecision>()
    private val mpHardQualities = ConcurrentHashMap<Int, Double>()

    /** Fila própria da nota do Difícil desta mesa; sobrevive ao fim desta tela (mesmo motivo de
     * `GameController.hardEvalScope`, Extensão 7, `docs/plano-xp.md`). */
    private val mpHardEvalScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    /** A decisão avaliável do humano **deste aparelho**, na mesa multijogador: a mesma vista/legal de [snap],
     * capturadas por [submit] antes de [TableDriver.submit] (que pode mudar o estado na hora). */
    private fun recordMultiplayerXpDecision(snap: GameSnapshot, action: Action) {
        val view = snap.view
        val legal = snap.humanLegal
        if (action !in legal) return
        val seat = snap.viewerSeat
        val quality = mpXpScorer.evaluate(view, legal, action)?.quality
        val yellowMarks = RedLed.marks(view)
        val decision = XpDecision(
            roundNumber = snap.roundNumber,
            turnNumber = view.turnsBegun,
            hand = view.hand,
            action = action,
            events = listOf(PublicEvent.of(view.discardPile, seat, action)),
            quality = quality,
            discardTop = view.discardTop,
            redThreesLaid = snap.turnRedThrees.getOrElse(seat.index) { emptyList() },
            redThreeAfter = snap.turnRedThreeAfter.getOrElse(seat.index) { emptyList() },
            greenLed = HumanTurnResolver.highlightedCards(view.hand, legal, selection = emptyList()),
            yellowLed = yellowMarks.keys.toList(),
            yellowLedFit = yellowMarks.values.toList(),
        )
        val decisionIndex = synchronized(mpXpLock) {
            mpDecisions += decision
            mpDecisions.size - 1
        }
        if (quality != null) scheduleMultiplayerHardEvaluation(decisionIndex, seat, view, legal, action, snap.roundNumber, view.turnsBegun)
    }

    /** Nota do Difícil em segundo plano desta mesa, no mesmo indicador global "robô pensando" (`HardEvalMonitor`,
     * Extensão 9) do jogo offline. */
    private fun scheduleMultiplayerHardEvaluation(
        decisionIndex: Int,
        seat: Seat,
        view: PlayerView,
        legal: List<Action>,
        action: Action,
        roundNumber: Int,
        turnNumber: Int,
    ) {
        val queued = HardEvalMonitor.enqueue(roundNumber, turnNumber)
        mpHardEvalScope.launch {
            val running = HardEvalMonitor.start(queued)
            try {
                val hardQuality = runCatching {
                    mpHardScorer.evaluate(view, legal, action) { completed, total ->
                        HardEvalMonitor.updateProgress(running.id, completed, total)
                    }
                }.getOrNull()?.quality
                if (hardQuality != null) {
                    mpHardQualities[decisionIndex] = hardQuality
                    onHardQualityReady(seat, decisionIndex, hardQuality)
                }
            } finally {
                HardEvalMonitor.complete(running)
            }
        }
    }

    /** As decisões deste aparelho na mesa multijogador, com a nota do Difícil já mesclada quando pronta (mesmo
     * padrão de `GameController.xpDecisions`). */
    private fun mpXpDecisionsSnapshot(): List<XpDecision> = synchronized(mpXpLock) {
        mpDecisions.mapIndexed { i, decision -> mpHardQualities[i]?.let { decision.copy(hardQuality = it) } ?: decision }
    }

    /** O jogo é conduzido por este aparelho (contra robôs), não por uma mesa multijogador. */
    private val playsLocally: Boolean = externalDriver == null

    /** §17.3 os boosters do jogador deste aparelho: os do assento dele em [table]. */
    private val boosters: List<String> get() = seatState.boosters.filter { config.skillBoosters || !com.gtranca.engine.BoosterCatalog.isSkill(it) } // §17.9

    /**
     * §17.4 o estado dos boosters do assento deste aparelho: na mesa multijogador o que o anfitrião guarda (e só vale na partida em
     * que o seletor foi confirmado); contra robôs, o de [table].
     */
    private val seatState: com.gtranca.engine.SeatBoosters
        get() = externalSeat?.let { flow -> flow.value.takeIf { it.confirmedFor(local.value.snapshot.roundNumber) } ?: com.gtranca.engine.SeatBoosters() }
            ?: table.of(humanSeat.index)

    private data class FlightBatch(val flights: List<CardFlight>, val flashes: List<CanastaFlash>)

    private data class Local(
        val snapshot: GameSnapshot,
        val selected: List<Card> = emptyList(),
        val sort: HandSort = HandSort.BY_SUIT,
        val separateSpecial: Boolean = true,
        /**
         * O jogador arrastou uma carta da mão para uma posição diferente (16/11/2026): a mão ignora [sort] e usa
         * [manualOrder] até ele tocar em Valor ou Naipe de novo ([onSortChange]) — não reseta sozinha numa
         * distribuição nova. Nunca gravada no perfil (só [sort] é, via [updatePrefs]).
         */
        val manualOverride: Boolean = false,
        /** Ordem arrastada pelo jogador enquanto [manualOverride]: só o que ele já posicionou (o resto da mão entra
         * no fim, pela ordem natural, em [build]). */
        val manualOrder: List<Card> = emptyList(),
        val newCards: Set<Card> = emptySet(),
        /** Trocas de 3 vermelho a encenar, em ordem; a primeira está na tela. */
        val swaps: List<RedThreeNotice> = emptyList(),
        /** Trocas já encenadas cujos voos ainda não pousaram: o controlador só segue quando chegam a zero. */
        val settling: Int = 0,
        /** Cartas da mão escondidas até a troca do humano ([RedThreeNotice.id]) ser confirmada. */
        val hidden: Map<Long, Set<Card>> = emptyMap(),
        val flights: List<CardFlight> = emptyList(),
        /**
         * telas.md 3.8.1 R1/R2: voos de jogadas que chegaram enquanto os da anterior ainda não pousaram; entram em [flights]
         * um trecho por vez, quando o anterior pousa. Enquanto houver fila, [flights] não está vazio.
         */
        val queued: List<FlightBatch> = emptyList(),
        /** Um trecho de voos está no ar (a fila espera o pouso dele). */
        val batchBusy: Boolean = false,
        /** Contador dos trechos liberados e o tempo até o último voo do atual pousar (para o cronômetro da fila). */
        val batchSeq: Long = 0,
        val batchLanding: Long = 0,
        /** Voos da distribuição ainda no ar: as trocas do início da vez só são encenadas depois deles. */
        val dealIds: Set<Long> = emptySet(),
        /** §3.5 a tela avisou que a distribuição terminou (ou nada foi animado): aviso e voos das trocas já podem começar. */
        val dealDone: Boolean = true,
        /** A 1ª troca depois da distribuição vem logo depois dela (pausa curta, sem o aviso longo parado). */
        val afterDeal: Boolean = false,
        /** Camada "Prepare-se!" sobre a mesa: 1,5 s antes da distribuição da 1ª partida (os voos dela esperam). */
        val opening: Boolean = false,
        /** §1 partida (número) para a qual a mensagem de embaralhamento já apareceu (não repete na mesma partida). */
        val shuffleAnnounced: Set<Int> = emptySet(),
        /** §1 a mensagem de embaralhamento está à vista agora, com a quantidade sorteada daquela partida. */
        val shuffleAnnounce: Int? = null,
        /** §3.5 troca própria do início da vez → troca em cadeia que chega à mão quando ela é confirmada. */
        val delivers: Map<Long, List<Long>> = emptyMap(),
        val flashes: List<CanastaFlash> = emptyList(),
        /** Escala de duração das animações do sistema (`ANIMATOR_DURATION_SCALE`; 0 = desligadas). */
        val animationScale: Float = 1f,
        /** Escala do sistema (`ANIMATOR_DURATION_SCALE`) e a velocidade escolhida pelo jogador (1 ou [SLOW_FACTOR]); [animationScale] é o produto. */
        val systemScale: Float = 1f,
        val speed: Float = 1f,
        /** §9.4 trocas de 3 vermelho que vieram no morto (id da troca → morto). */
        val mortoSwaps: Map<Long, Int> = emptyMap(),
        val planChoice: List<Action.TakeDiscardPile>? = null,
        /** Jogo do próprio lado indicado (antes de comprar) para receber o topo do lixo. */
        val targetMeld: MeldId? = null,
        val takeMistake: Resolution.TakeMistake? = null,
        val meldChoice: List<Action>? = null,
        /** Pedido ([GameSnapshot.humanRequestId]) em que os planos de [planChoice] foram resolvidos. */
        val planRequestId: Long = 0,
        val confirmDecline: Boolean = false,
        val confirmResign: Boolean = false,
        /** Mesa multijogador: cartas da mão viradas (só local, até o fim do jogo). */
        val handHidden: Boolean = false,
        val message: UiMessage? = null,
        val endStep: Int = 0,
        /** §17.3 o seletor de boosters da próxima partida está na tela. */
        val selectorPending: Boolean = false,
        /** Mesa multijogador: a partida que espera o seletor deste aparelho. */
        val pendingBoosterRound: Int = 0,
        /** §17.8 reações dos outros assentos à vista: assento → (reação, id do envio). */
        val seatReactions: Map<Int, Pair<com.gtranca.engine.Reaction, Long>> = emptyMap(),
        /** Muda quando o anfitrião atualiza os boosters do assento (a tela refaz a conta). */
        val boostersTick: Int = 0,
        /** §17.3/§18.3 assentos (índice) que ainda não confirmaram o próprio seletor de boosters do jogo. */
        val choosingBoosters: Set<Int> = emptySet(),
        val ownReaction: com.gtranca.engine.Reaction? = null,
        val ownReactionId: Long = 0,
        val lastReaction: ReactionEvent? = null,
        /** §3.6 reação pequena do palpite do PRÓPRIO jogador, até o timer local ([OWN_GUESS_REACTION_MILLIS]) zerar. */
        val ownGuessReaction: DealGuessSideReaction? = null,
        /** §3.6 (17/11/2026) o modal do palpite próprio continua aberto com o selo, até [DEAL_GUESS_MODAL_RESULT_MILLIS] zerar. */
        val dealGuessModalResult: DealGuessSideReaction? = null,
        /** §3.6 reação reduzida (pílula) por assento (índice), enquanto estiver à vista. */
        val dealGuessPills: Map<Int, DealGuessPillReaction> = emptyMap(),
        /** §3.6 reação pequena do palpite do parceiro (duplas), ancorada no canto da mesa; some sozinha. */
        val partnerGuessReaction: DealGuessSideReaction? = null,
        /** §3.6 palpites deste aparelho enviados e ainda sem resposta (liberados após [DEAL_GUESS_RESEND_MILLIS]). */
        val dealGuessSent: Set<DealGuessKey> = emptySet(),
        /** §3.6 palpites deste aparelho já resolvidos (o modal e o selo nunca voltam para eles). */
        val dealGuessDone: Set<DealGuessKey> = emptySet(),
        /** §3.6 (8ª rodada, 04/12/2026) número tocado por palpite — ver KDoc de [GameUiState.dealGuessTapped]. */
        val dealGuessTapped: Map<DealGuessKey, Int> = emptyMap(),
    )

    private val human = HumanPlayer()
    private val humanSeat = Seat(0)

    /**
     * §17.4 os boosters de cada assento da mesa na partida em andamento e as reações já usadas. Ficam **no assento** (é o que o
     * jogo salvo guarda); lido pela gravação do jogo, fora da thread principal.
     */
    @Volatile
    private var table: com.gtranca.engine.TableBoosters = restored?.tableBoosters?.takeIf { it.bySeat.isNotEmpty() }
        ?: com.gtranca.engine.TableBoosters.single(humanSeat.index, initialBoosters)

    /** §14.1, §14.5 perfis por assento: o do jogador no seu e, nos demais, os personagens sorteados com a semente deste jogo. */
    private val drawnForName: String = restored?.playerName ?: playerProfile.name

    val personas: List<Persona> = run {
        val opponents = PersonaGenerator.opponents(gameSeed, config.mode.seatCount - 1, config.difficulty, drawnForName).iterator()
        val level = BotLevel.of(config.difficulty)
        List(config.mode.seatCount) { index ->
            val chosen = robots[index]?.let { code -> BotProfile.entries.firstOrNull { it.code == code } }
            when {
                index == humanSeat.index -> playerProfile.persona(PlayerProfile.DEFAULT_NAME, playerPhoto)
                robots.isNotEmpty() && chosen != null -> Persona(chosen.botName, "", BotCharacter(chosen, level))
                else -> opponents.next()
            }
        }
    }

    /** §14.5 cada bot joga no nível da dificuldade e no estilo do perfil do seu personagem. */
    private val styledBots: (Seat, Random) -> BotPlayer = { seat, random ->
        createBot(config.difficulty, random, style = personas[seat.index].character?.profile?.style ?: PlayStyle.NEUTRO)
    }
    private val controller: TableDriver = externalDriver ?: LocalTableDriver(
        GameController(
            config = config,
            gameSeed = gameSeed,
            players = GameController.playersFor(config, gameSeed, human, humanSeat, botFactory ?: styledBots, restored?.botRandomCalls.orEmpty()),
            viewerSeat = humanSeat,
            computeDispatcher = computeDispatcher,
            botDelayMillis = botDelayMillis,
            dealDelayMillis = if (animationMillis > 0) dealAnimationMillis(config) else 0,
            restored = restored,
            // Só repassa a foto; serializar e gravar fica com o consumidor em IO (não atrasa o laço).
            onSave = if (persistence == null) null else ::enqueueSave,
            // XP de desempenho (`docs/plano-xp.md`, Extensão 4): nota do Difícil só vale a pena onde o Jogo é
            // gravado — nunca no multijogador local, que ainda não lê `hardQuality` (mesma condição de `!multiplayer`
            // usada mais abaixo para decidir se o Jogo inteiro é gravado), nem quando quem montou esta tela não pediu.
            enableHardXp = enableHardXp && !multiplayer,
            // Extensão 7: corrige o Jogo já gravado quando uma nota do Difícil termina tarde; sem persistência
            // (testes), não precisa de nada.
            onHardQualityReady = if (persistence == null) null else ::onHardQualityReady,
        ),
        human,
    )
    private val animationIds = AtomicLong(0)

    /** §17.4 mesa multijogador: o estado dos boosters do assento deste aparelho, vindo do anfitrião. */
    private val externalSeat: StateFlow<com.gtranca.engine.SeatBoosters>? = controller.seatBoosters

    /** Mesa multijogador: a partida cujo seletor já foi confirmado aqui (o anfitrião ainda pode demorar a ecoar). */
    @Volatile
    private var confirmedBoosterRound = 0

    init {
        controller.dealDelayScale = speedFor(slowAnimations).toDouble()
    }

    private val local = MutableStateFlow(
        controller.state.value.let { initial ->
            // Retomada: o registro de 3 vermelhos já aconteceu (nada se reencena) e, se o jogo parou no fim de uma
            // partida, volta à tela de pontos dela.
            val base = Local(
                initial,
                sort = initialHand.sort,
                separateSpecial = initialHand.separateSpecial,
                speed = speedFor(slowAnimations),
                animationScale = speedFor(slowAnimations),
                endStep = if ((restored != null || continuing) && initial.stage == Stage.ROUND_OVER) 1 else 0,
                opening = restored == null && !continuing && initial.stage == Stage.PLAYING && initial.roundNumber == 1,
            )
            absorb(base, initial, previous = if (restored != null || continuing) initial else null)
        },
    )

    val uiState: StateFlow<GameUiState> = (
        if (externalPersonas == null) local.map(::build)
        else kotlinx.coroutines.flow.combine(local, externalPersonas) { state, _ -> build(state) }
        ).stateIn(viewModelScope, SharingStarted.Eagerly, build(local.value))

    /** §16.6 a vez fica segura enquanto este aparelho ainda anima (distribuição, voos, trocas de 3 vermelho). */
    private fun turnHeld(state: Local): Boolean =
        multiplayer && (!state.dealDone || state.flights.isNotEmpty() || state.swaps.isNotEmpty() || state.settling > 0)

    init {
        if (local.value.opening) {
            viewModelScope.launch {
                delay(com.gtranca.net.PREPARE_MILLIS)
                local.update { it.copy(opening = false) }
            }
        }
        viewModelScope.launch {
            controller.state.collect { snapshot ->
                val beforeGuess = local.value.snapshot
                // §3.6 (01/12/2026, achado do usuário: "a tela fecha e abre... animação do indicador", intermitente
                // ao ERRAR o palpite) a reação ao palpite ([dealGuessReactionsFor]/[applyDealGuessReaction]) é
                // aplicada dentro do MESMO `local.update` de `absorb`, nunca numa chamada separada depois — ver
                // KDoc de [dealGuessReactionsFor].
                val guessReactions = dealGuessReactionsFor(beforeGuess, snapshot)
                var appliedReactions = emptyList<Pair<DealGuessReactionEvent, DealGuessSideReaction?>>()
                local.update { state ->
                    var acc = absorb(state, snapshot, state.snapshot)
                    appliedReactions = guessReactions.map { event ->
                        val (next, reaction) = applyDealGuessReaction(acc, event, snapshot)
                        acc = next
                        event to reaction
                    }
                    acc
                }
                appliedReactions.forEach { (event, reaction) -> dispatchDealGuessSideEffects(event, reaction, snapshot) }
                maybeAnnounceShuffle(snapshot)
                // §13/§13.1 fim do jogo: estatística (uma vez) e o jogo salvo apagado.
                if (snapshot.stage == Stage.GAME_OVER && persistence != null && finishSent.compareAndSet(false, true)) {
                    val result = when {
                        snapshot.resigned -> GameResult.RESIGNATION
                        snapshot.winner == snapshot.viewerSide -> GameResult.WIN
                        else -> GameResult.LOSS
                    }
                    // Na fila durável: sair da tela não interrompe o fim (apagar o salvo e contar o jogo).
                    writes.enqueue { persistence.finish(gameId, playedConfig.toSaved(), result) }
                    // XP de desempenho (`docs/plano-xp.md`): o jogo offline lê de `GameController.xpDecisions`
                    // (Extensão 4); a mesa multijogador local (Fase 4, 30/11/2026) lê das decisões deste aparelho,
                    // acumuladas em `submit` — nunca a mesa online (Fase 5, fora de escopo), que também é
                    // `multiplayer` mas nunca chega aqui com `persistence` não nulo (`OnlineGame.kt`).
                    if (!multiplayer) {
                        (controller as? LocalTableDriver)?.controller?.let { gameController ->
                            // Extensão 7 (`docs/plano-xp.md`, 29/11/2026): não espera mais nada aqui — grava com o
                            // que já tiver pronto agora; o que faltar chega depois via `onHardQualityReady`, que
                            // corrige o Jogo já salvo (a fila de avaliação sobrevive ao fim desta tela).
                            val record = buildMatchRecord(
                                gameId = gameId,
                                snapshot = snapshot,
                                config = playedConfig,
                                personas = personas,
                                humanSeat = humanSeat,
                                decisions = gameController.xpDecisions(humanSeat),
                                humanLevelAtStart = humanLevelAtStart.await(),
                                humanStarsAtStart = humanStarsAtStart.await(),
                                humanBoosters = boosters,
                                now = now,
                            )
                            writes.enqueue { persistence.recordXp(record) }
                        }
                    } else {
                        val record = buildMatchRecord(
                            gameId = gameId,
                            snapshot = snapshot,
                            config = playedConfig,
                            personas = externalPersonas?.value ?: personas,
                            humanSeat = snapshot.viewerSeat,
                            decisions = mpXpDecisionsSnapshot(),
                            humanLevelAtStart = humanLevelAtStart.await(),
                            humanStarsAtStart = humanStarsAtStart.await(),
                            humanBoosters = boosters,
                            now = now,
                        )
                        writes.enqueue { persistence.recordXp(record) }
                    }
                }
            }
        }
        // Jogo novo: salvo desde o início (se o processo morrer antes da 1ª ação, o jogo continua de onde estava).
        // §14.6 a aposta é debitada ao começar o jogo (antes de salvar o jogo; retomar não debita de novo). Nunca
        // na mesa multijogador (§16.13): a aposta em grupo já é debitada pelo próprio `GroupBetLedger`
        // (`MultiplayerHost`); debitar de novo aqui dobraria a cobrança.
        if (restored == null && config.stake > 0 && !multiplayer) persistence?.let { store -> writes.enqueue { if (!store.debitStake(config.stake)) stakeCharged = false } }
        if (restored == null) (controller as? LocalTableDriver)?.let { enqueueSave(it.controller.saveSnapshot()) }
        // §16.1 recusa do anfitrião depois do envio: mostra o motivo (o convidado não valida nada sozinho).
        viewModelScope.launch { controller.rejections.collect { error -> local.update { it.copy(message = UiMessage.Rejected(error)) } } }
        // §3.5 rede de segurança: se a tela nunca avisar que a distribuição terminou (ex.: app em segundo plano), segue
        // depois do tempo da animação mais uma folga, para o jogo não travar.
        viewModelScope.launch {
            local.map { state -> state.snapshot.roundNumber to state.dealDone }
                .distinctUntilChanged()
                .collectLatest { (_, done) ->
                    if (!done) {
                        val state = local.value
                        val lastDelay = state.flights.filter { it.id in state.dealIds }.maxOfOrNull { it.delayMillis } ?: 0L
                        delay(lastDelay + effectiveMillis(state) * 2 + EXPIRY_MARGIN_MILLIS + DEAL_SIGNAL_GRACE_MILLIS)
                        onDealAnimationFinished()
                    }
                }
        }
        // §17.3 mesa multijogador: o seletor aparece quando o condutor da mesa espera os boosters deste aparelho.
        if (!playsLocally) {
            viewModelScope.launch {
                controller.boosterRound.collect { round ->
                    local.update { state ->
                        when {
                            round == null -> state.copy(selectorPending = false)
                            round != confirmedBoosterRound -> state.copy(selectorPending = true, pendingBoosterRound = round)
                            else -> state
                        }
                    }
                }
            }
            externalSeat?.let { flow -> viewModelScope.launch { flow.collect { local.update { it.copy(boostersTick = it.boostersTick + 1) } } } }
            viewModelScope.launch { controller.seatReactions.collect(::showSeatReaction) }
            // §17.3/§18.3 "Aguardando <nome> escolher os boosters" quando a vez chega a um assento que ainda não confirmou.
            viewModelScope.launch { controller.choosingBoosters.collect { set -> local.update { it.copy(choosingBoosters = set) } } }
        }
        // Trocas de outros assentos: animação automática, uma de cada vez.
        viewModelScope.launch {
            local.map { state ->
                // §3.5 a troca do jogador seguinte só começa depois que o descarte (e qualquer voo) anterior pousou
                state.swaps.firstOrNull()?.takeIf { !isOwn(it, state.snapshot) && state.dealDone && state.flights.none { f -> f.id !in state.dealIds } && state.settling <= 0 }
            }
                .distinctUntilChanged()
                .collectLatest { head ->
                    if (head != null) {
                        // Logo depois da distribuição: pausa curta; nas demais trocas, o aviso tem o tempo de leitura todo.
                        local.value.let { now ->
                            delay(if (now.afterDeal) minOf(swapAnimationMillis, DEAL_SWAP_PAUSE_MILLIS) else (swapAnimationMillis * now.speed).toLong())
                        }
                        var landing = 0L
                        local.update { state ->
                            if (state.swaps.firstOrNull()?.id == head.id) {
                                val flights = swapFlights(head, state)
                                landing = landingMillis(flights, state)
                                state.copy(
                                    swaps = state.swaps.drop(1),
                                    flights = state.flights + flights,
                                    settling = state.settling + if (landing > 0) 1 else 0,
                                    afterDeal = false,
                                )
                            } else {
                                landing = 0
                                state
                            }
                        }
                        settleAfter(landing)
                    }
                }
        }
        // telas.md 3.8.1 R1/R2: o trecho de voos seguinte só entra no ar quando o anterior pousou (por tempo, como settleAfter).
        viewModelScope.launch {
            local.map { it.batchSeq }.distinctUntilChanged().collectLatest { seq ->
                if (seq > 0) {
                    delay(local.value.batchLanding.coerceAtLeast(0))
                    local.update(::releaseNext)
                }
            }
        }
        // Cada voo/destaque some sozinho depois da sua duração (o desenho também para; isto só limpa o estado).
        viewModelScope.launch {
            val scheduled = mutableSetOf<Long>()
            // (id, atraso, vezes que o voo dura o normal): a batida dura mais e libera o anúncio logo que pousa.
            local.map { state ->
                state.flights.map { Triple(it.id, it.delayMillis, if (it.finale) it.durationFactor else 0f) } +
                    state.flashes.map { Triple(it.id, 0L, 0f) }
            }
                .distinctUntilChanged()
                .collect { items ->
                    items.filter { (id, _, _) -> scheduled.add(id) }.forEach { (id, delayMillis, finaleFactor) ->
                        launch {
                            // O desenho dura no máximo 2 × a duração efetiva (pulso: sobe e desce) após o atraso; o voo
                            // da batida, o seu tempo (2 × o normal) e nada mais.
                            val draw = if (finaleFactor > 0f) (effectiveMillis(local.value) * finaleFactor).toLong() + 300 else effectiveMillis(local.value) * 2
                            delay(delayMillis + draw + EXPIRY_MARGIN_MILLIS)
                            local.update { state ->
                                state.copy(flights = state.flights.filterNot { it.id == id }, flashes = state.flashes.filterNot { it.id == id })
                            }
                            scheduled.remove(id)
                        }
                    }
                }
        }
        // §3.5/§6.5 encenadas todas as trocas de 3 vermelho já vistas (fila vazia), libera a próxima ação do controlador.
        // A confirmação leva o tamanho do registro visto: só vale para a espera exata (as trocas que acabamos de mostrar).
        viewModelScope.launch {
            local.collect { state ->
                val snapshot = state.snapshot
                if (snapshot.stage == Stage.PLAYING && state.swaps.isEmpty() && state.settling <= 0 && snapshot.view.redThreeLog.isNotEmpty()) {
                    controller.presentationDone(snapshot.roundNumber, snapshot.view.redThreeLog.size)
                }
            }
        }
        runJob = viewModelScope.launch { controller.run() }
    }

    /**
     * §16.7, §16.12 "Wi-Fi ligado no meio de um jogo só com robôs": para o laço local e a gravação, apaga o jogo salvo e
     * devolve o estado exato (mesma mão, vez, placar e aposta) para o jogo seguir hospedado. `null` se não é um jogo local
     * em andamento.
     */
    suspend fun handOffToHost(): HandOff? {
        val driver = controller as? LocalTableDriver ?: return null
        if (driver.controller.state.value.stage == Stage.GAME_OVER || !finishSent.compareAndSet(false, true)) return null
        runJob?.cancelAndJoin()
        val snapshot = driver.controller.saveSnapshot()
        persistence?.let { store -> writes.enqueue { store.discard() } }
        val robots = personas.withIndex().mapNotNull { (i, p) -> p.character?.let { i to it.profile.code } }.toMap()
        return HandOff(playedConfig.copy(rules = snapshot.match.rules), gameSeed, snapshot, robots, table)
    }

    /** A troca é do próprio humano: encenação com o botão "Baixar 3 vermelho". */
    private fun isOwn(notice: RedThreeNotice, snapshot: GameSnapshot): Boolean = notice.seat == snapshot.viewerSeat

    /**
     * §1 (telas-app.md 3.8.2) mostra, uma vez por partida, quantas vezes as cartas foram embaralhadas naquela
     * partida ([PlayerView.shuffleCount]) — bem no início da fase de palpite da distribuição certeira (§3.6),
     * antes do 1º palpite. Sem a regra ligada não há "antes do palpite" (a fase nunca existe): a mensagem não
     * aparece (o embaralhamento em si acontece do mesmo jeito, só não há onde anunciar). Na 1ª partida do jogo
     * espera o "Prepare-se!" ([GameUiState.opening]) terminar antes de aparecer, senão ficaria escondida atrás
     * dele (mesmo scrim, mesma área da tela).
     */
    private fun maybeAnnounceShuffle(snapshot: GameSnapshot) {
        if (snapshot.view.phase != Phase.DEAL_GUESS_HAND) return
        val round = snapshot.roundNumber
        if (round in local.value.shuffleAnnounced) return
        local.update { it.copy(shuffleAnnounced = it.shuffleAnnounced + round) }
        val count = snapshot.view.shuffleCount
        viewModelScope.launch {
            if (local.value.opening) delay(com.gtranca.net.PREPARE_MILLIS)
            local.update { it.copy(shuffleAnnounce = count) }
        }
    }

    /** §3.6 um palpite (mão ou morto) que acabou de resolver entre dois snapshots consecutivos, com o [id] já
     * reservado para a pílula/reação dele (ver [dealGuessReactionsFor]). */
    private data class DealGuessReactionEvent(val stage: DealGuessStage, val seat: Seat, val guess: Guess, val id: Long)

    /**
     * §3.6 [before] e [after] são snapshots consecutivos: devolve um evento para cada palpite (mão e/ou morto) que
     * resolveu entre eles (`dealGuess.hand`/`.morto` passou de `null` a não-`null`). Comparar contra [before] (e não
     * contra algum "já visto" guardado em [Local]) garante que um jogo retomado no meio da partida, já com o palpite
     * resolvido antes de existir esta tela, nunca reencena a reação (ver `absorb`, mesma ideia das trocas de 3 vermelho).
     *
     * §3.6 (01/12/2026, achado do usuário: "a tela fecha e abre... [com] a animação do indicador", intermitente ao
     * ERRAR o palpite) — esta função só CALCULA os eventos (pura, sem tocar em `local`); quem chama aplica TODOS
     * eles, junto com `absorb` do MESMO snapshot, numa única `local.update` ([applyDealGuessReaction], no `collect`
     * do `init`) — para a mudança de fase (`snapshot` já fora da fase de palpite) e a reação do palpite
     * (`dealGuessModalResult`/`partnerGuessReaction`) nunca chegarem como DOIS valores PUBLICADOS separadamente em
     * `local`/`uiState`. Antes desta correção, o `collect` fazia `local.update { absorb(...) }` e só DEPOIS reagia ao
     * palpite (outra `local.update`, dentro do que hoje é [applyDealGuessReaction]/[dispatchDealGuessSideEffects]):
     * mesmo as duas chamadas sendo síncronas, sem nenhuma suspensão entre elas (o `StateFlow`/Compose costumam
     * conflar — por isso o sintoma nunca era garantido), a publicação em dois passos deixava uma janela real — rara,
     * dependente de exatamente quando o quadro seguinte do Android cai em relação às duas escritas — em que um
     * quadro de verdade podia chegar a renderizar o estado intermediário (fase já avançada, mas sem a reação ainda):
     * `GameUiState.dealGuessPrompt` voltava `null` por um quadro (`DealGuessModal` desmontava, `remember(prompt)`
     * perdia o `frozen` e o indicador recomeçava a animar do zero) e reaparecia no quadro seguinte, já com a
     * reação — a tela "fechava e abria". A correção do §3.6 para erro de palpite (`distributeAfterDealGuess`, "erro
     * pra menos"/"erro pra mais") faz mais trabalho no mesmo passo do motor do que um palpite exato, alargando um
     * pouco essa janela — por isso o relato batia mais com os palpites ERRADOS, mesmo o risco (antes desta correção)
     * não dependendo da exatidão do palpite.
     */
    private fun dealGuessReactionsFor(before: GameSnapshot, after: GameSnapshot): List<DealGuessReactionEvent> {
        if (before.roundNumber != after.roundNumber) return emptyList()
        val oldGuess = before.view.dealGuess
        val newGuess = after.view.dealGuess ?: return emptyList()
        val events = mutableListOf<DealGuessReactionEvent>()
        newGuess.hand?.let { hand ->
            if (oldGuess?.hand == null) events += DealGuessReactionEvent(DealGuessStage.HAND, newGuess.dealerSeat, hand, animationIds.incrementAndGet())
        }
        newGuess.morto?.let { morto ->
            if (oldGuess?.morto == null) events += DealGuessReactionEvent(DealGuessStage.MORTO, newGuess.mortoDealerSeat, morto, animationIds.incrementAndGet())
        }
        return events
    }

    /**
     * §3.6 parte PURA da reação a um palpite resolvido: só transforma [state] (pílula sempre, mais
     * `dealGuessModalResult`/`partnerGuessReaction` quando o papel é `YOU`/`PARTNER`), nunca o motor nem os timers
     * (ver [dispatchDealGuessSideEffects], chamada depois, no MESMO snapshot, para esses) — nenhum toque é esperado
     * em nenhum papel (o motor é liberado sempre na hora, 15/11/2026). Devolve a [DealGuessSideReaction] de verdade
     * aplicada (`null` se o papel não é `YOU`/`PARTNER`, ou se `YOU` mas a chave já estava em `dealGuessDone` — vista
     * atrasada resolvida de novo, achado 25/11/2026) para [dispatchDealGuessSideEffects] decidir os timers sem
     * reler `local.value` (que, no momento em que esta função roda, ainda está no meio do `local.update` de quem
     * chama).
     */
    private fun applyDealGuessReaction(state: Local, event: DealGuessReactionEvent, snapshot: GameSnapshot): Pair<Local, DealGuessSideReaction?> {
        val (stage, seat, guess, id) = event
        var next = state.copy(dealGuessPills = state.dealGuessPills + (seat.index to DealGuessPillReaction(guess.correct, id)))
        val role = com.gtranca.game.SeatRole.of(snapshot.view.mode, seat, snapshot.viewerSeat)
        if (role != com.gtranca.game.SeatRole.YOU && role != com.gtranca.game.SeatRole.PARTNER) return next to null
        // §3.6 pedido do usuário (14/11/2026): o cartão mostra o alvo público da regra junto da largura que o
        // jogador (próprio ou parceiro) realmente escolheu — mesmo cálculo de [DealGuessPrompt.target] (acima).
        val target = when (stage) {
            DealGuessStage.HAND -> com.gtranca.engine.model.dealGuessHandTarget(snapshot.view.mode, snapshot.view.rules)
            DealGuessStage.MORTO -> com.gtranca.engine.model.dealGuessMortoTarget(snapshot.view.rules)
        }
        val own = role == com.gtranca.game.SeatRole.YOU
        if (own) {
            // §3.6 (25/11/2026) vista atrasada (fase do palpite de novo) seguida da resolvida outra vez: sem isto,
            // o selo do modal e a reação própria se repetiam como se fosse um palpite novo.
            val key = DealGuessKey(snapshot.roundNumber, stage)
            if (key in next.dealGuessDone) return next to null
            next = next.copy(dealGuessDone = next.dealGuessDone + key, dealGuessSent = next.dealGuessSent - key)
            // `dealGuessTapped` NÃO sai aqui: o modal ainda mostra o selo ✓/✗ por mais
            // `DEAL_GUESS_MODAL_RESULT_MILLIS` — só sai junto de `dealGuessModalResult`, em
            // `dispatchDealGuessSideEffects` (achado do usuário: limpar aqui fazia o indicador descongelar e
            // reanimar durante a janela do selo).
        }
        val reaction = DealGuessSideReaction(own, guess.correct, stage, id, target, guess.width)
        next = if (!own) next.copy(partnerGuessReaction = reaction) else next.copy(dealGuessModalResult = reaction)
        return next to reaction
    }

    /**
     * §3.6 parte com EFEITO da reação a um palpite resolvido (ver [applyDealGuessReaction] para a parte pura, já
     * aplicada a `local` antes desta chamada): libera o motor **sempre na hora** (`controller.guessRevealDone`,
     * qualquer que seja o papel) e arma os timers que fecham a pílula e, para `YOU`/`PARTNER`
     * ([reaction], `null` nos demais papéis ou numa vista atrasada já resolvida), a reação — duas pausas de 1,5 s em
     * sequência para `YOU` (selo dentro do modal, [DEAL_GUESS_MODAL_RESULT_MILLIS], depois a reação na mesa,
     * [OWN_GUESS_REACTION_MILLIS]); uma só, imediata, para `PARTNER` ([PARTNER_GUESS_REACTION_MILLIS], que nunca
     * teve modal).
     */
    private fun dispatchDealGuessSideEffects(event: DealGuessReactionEvent, reaction: DealGuessSideReaction?, snapshot: GameSnapshot) {
        val (stage, seat, _, id) = event
        viewModelScope.launch {
            delay(DEAL_GUESS_PILL_MILLIS)
            local.update { state -> if (state.dealGuessPills[seat.index]?.id == id) state.copy(dealGuessPills = state.dealGuessPills - seat.index) else state }
        }
        // §3.6 motor liberado SEMPRE na hora, qualquer que seja o papel: nenhum palpite mais espera um toque.
        controller.guessRevealDone(snapshot.roundNumber, stage == DealGuessStage.HAND)
        if (reaction == null) return
        if (!reaction.own) {
            viewModelScope.launch {
                delay(PARTNER_GUESS_REACTION_MILLIS)
                local.update { state -> if (state.partnerGuessReaction?.id == id) state.copy(partnerGuessReaction = null) else state }
            }
            return
        }
        viewModelScope.launch {
            delay(DEAL_GUESS_MODAL_RESULT_MILLIS)
            // §3.6 (9ª rodada, 04/12/2026) `dealGuessTapped` só sai daqui, junto do selo (`dealGuessModalResult`)
            // sumindo de vez — nunca antes (ver KDoc em `applyDealGuessReaction`, achado do usuário). Limpo sempre
            // (não só no `if` de baixo) para nunca vazar, mesmo no caso raro de outra resolução ter substituído
            // este `id` antes do atraso terminar.
            val key = DealGuessKey(snapshot.roundNumber, stage)
            local.update { state ->
                val cleared = state.copy(dealGuessTapped = state.dealGuessTapped - key)
                if (cleared.dealGuessModalResult?.id == id) cleared.copy(dealGuessModalResult = null, ownGuessReaction = reaction) else cleared
            }
            delay(OWN_GUESS_REACTION_MILLIS)
            local.update { state -> if (state.ownGuessReaction?.id == id) state.copy(ownGuessReaction = null) else state }
        }
    }

    // ---------- derivação ----------

    /**
     * Incorpora um novo snapshot ([previous] = o último já incorporado, `null` no início): cartas novas na mão,
     * trocas de 3 vermelho a encenar ([redThreeSource]) e a etapa das telas finais.
     */
    private fun absorb(state: Local, snapshot: GameSnapshot, previous: GameSnapshot?): Local {
        val old = state.snapshot
        val sameRound = old.roundNumber == snapshot.roundNumber
        val hand = snapshot.view.hand.toSet()
        // §5.2/§6.5/§9 cartas que entraram na mão desde o último snapshot visto (diferença de multiconjunto: as
        // cartas físicas são únicas).
        val gained = if (sameRound && previous != null) hand - old.view.hand.toSet() else emptySet()
        var newCards = if (sameRound) (state.newCards intersect hand) + gained else emptySet()

        val fresh = redThreeSource.newSwaps(previous, snapshot)
        val swaps = (if (sameRound) state.swaps else emptyList()) + fresh
        var hidden = if (sameRound) state.hidden else emptyMap()
        // A reposição (ou o morto) da troca do próprio humano só aparece depois do "Baixar 3 vermelho" da última
        // troca dele nesta ação.
        // §9.4 3 vermelhos que vieram no morto pego agora: as cartas do morto aparecem como novas (nada oculto),
        // e a troca anima do morto à área de 3 vermelhos.
        val mortoTaken = if (sameRound) {
            snapshot.view.mortoStatus.indices.firstOrNull { i ->
                snapshot.view.mortoStatus[i] is MortoStatus.Taken && old.view.mortoStatus.getOrNull(i) !is MortoStatus.Taken
            }
        } else {
            null
        }
        val takenBy = mortoTaken?.let { (snapshot.view.mortoStatus[it] as MortoStatus.Taken).side }
        val fromMorto = fresh.filter { !it.atTurnStart && takenBy != null && it.side == takenBy }
        val mortoSwaps = (if (sameRound) state.mortoSwaps else emptyMap()) + fromMorto.associate { it.id to mortoTaken!! }
        // §3.5/§6.5 as reposições do humano (informação privada da vista dele) ficam ocultas até a última troca dele ser
        // confirmada, e então aparecem como novas. Não se casa reposição com troca: numa reposição em cadeia a carta
        // intermediária era outro 3 vermelho, que não está mais na mão. Na 1ª vez da partida (sem snapshot anterior da
        // mesma partida) as reposições são as últimas cartas da mão: o motor as acrescenta ao fim.
        val ownSwaps = fresh.filter { it.seat == snapshot.viewerSeat && it !in fromMorto }
        val ownMorto = fresh.filter { it.seat == snapshot.viewerSeat && it in fromMorto }
        // §3.6 com a distribuição certeira ligada, a partida nova começa numa fase de palpite (a mão do motor já está
        // completa desde o início: o palpite não muda cartas, §3.6) — a animação da distribuição só deve começar depois
        // dos dois palpites resolvidos, não no 1º snapshot da partida. `old.view.phase` nas fases de palpite identifica
        // exatamente essa transição (sai da última fase de palpite para `AWAITING_DRAW`); sem a regra, o 1º snapshot já
        // chega em `AWAITING_DRAW`, e o comportamento é o de sempre.
        val dealingGuessPhases = snapshot.view.phase == Phase.DEAL_GUESS_HAND || snapshot.view.phase == Phase.DEAL_GUESS_MORTO
        val leavingGuessPhases = old.view.phase == Phase.DEAL_GUESS_HAND || old.view.phase == Phase.DEAL_GUESS_MORTO
        val dealing = effectiveMillis(state) > 0 && snapshot.stage == Stage.PLAYING && !dealingGuessPhases &&
            (previous == null || !sameRound || leavingGuessPhases)
        // §3.6 bug relatado 17/11/2026: o palpite do PRÓPRIO jogador ([GameUiState.ownGuessReaction], 1,5 s) só
        // escondia o monte (`isDealGuessing`) — nada aqui impedia os voos da distribuição de verdade (R12) de
        // começarem no mesmo instante em que o motor libera a vez (`reactToGuess` → `controller.guessRevealDone`,
        // sempre na hora). Resultado: a reação nascia e a distribuição já voava por cima dela, dando a impressão de
        // que a pausa nunca aconteceu. `leavingGuessPhases` marca a transição exata em que os dois palpites desta
        // rodada acabaram de resolver (saída de verdade da fase de palpite para `AWAITING_DRAW`): se o VISUALIZADOR
        // foi quem palpitou nesta rodada, em qualquer um dos dois papéis (`dealerSeat`/`mortoDealerSeat ==
        // snapshot.viewerSeat`, equivalente a `SeatRole.YOU`, telas-app.md 3.8.2 — nunca os dois ao mesmo tempo,
        // `dealGuessSeats`), os voos da distribuição esperam as DUAS pausas em sequência (17/11/2026: o selo dentro
        // do modal, [DEAL_GUESS_MODAL_RESULT_MILLIS], e só depois o repouso da reação na mesa,
        // [OWN_GUESS_REACTION_MILLIS]) antes de começar — mesma técnica de atraso por `delayMillis` já usada para a abertura do jogo
        // ([GameUiState.opening]/`PREPARE_MILLIS`, logo abaixo). Não é um diff "resolveu agora mesmo": com o motor
        // liberado na hora (§3.6), a transição de DEAL_GUESS_HAND a AWAITING_DRAW pode levar um ou dois passos deste
        // `absorb` (um snapshot intermediário em DEAL_GUESS_MORTO, conforme a StateFlow do controlador intercala ou
        // não) — então o alvo certo é só "o visualizador participou do palpite desta partida", não "este diff
        // específico resolveu o papel dele". A reação do parceiro (duplas) nunca atrasa nada (telas-app.md: "não
        // bloqueia nada").
        val newGuess = snapshot.view.dealGuess
        val viewerGuessedThisRound = leavingGuessPhases && newGuess != null &&
            (newGuess.dealerSeat == snapshot.viewerSeat || newGuess.mortoDealerSeat == snapshot.viewerSeat)
        var delivers = if (sameRound) state.delivers else emptyMap()
        if (ownSwaps.isNotEmpty()) {
            val fromDeal = !(sameRound && previous != null)
            val startOnly = ownSwaps.all { it.atTurnStart }
            if (startOnly) {
                // §3.5 uma reposição por 3 vermelho baixado; as "em cadeia" (chained) chegaram como reposição de outra troca,
                // então só as demais reposições ficam na mão.
                val kept = ownSwaps.sumOf { it.cards.size } - ownSwaps.filter { it.chained }.sumOf { it.cards.size }
                val replacements = if (fromDeal) snapshot.view.hand.takeLast(kept).toSet() else gained
                val (givenAway, hiddenNow) = allocateReplacements(ownSwaps, snapshot.view.hand.filter { it in replacements })
                delivers = delivers + givenAway
                hidden = hidden + hiddenNow
                if (fromDeal) newCards = newCards + replacements
            } else {
                val replacements = if (fromDeal) snapshot.view.hand.takeLast(ownSwaps.sumOf { it.cards.size }).toSet() else gained
                hidden = hidden + (ownSwaps.last().id to replacements)
                if (fromDeal) newCards = newCards + replacements
            }
        }
        // §9.4 o morto do próprio humano: os 3 vermelhos vêm no morto (aparecem como novos); as reposições do monte são as
        // últimas cartas da mão (o motor as acrescenta ao fim) e chegam, na troca, depois dos 3 vermelhos.
        if (ownMorto.isNotEmpty()) {
            // §10 com o monte vazio não há reposição: nunca mais reposições do que cartas que havia no monte.
            val kept = minOf(
                ownMorto.sumOf { it.cards.size } - ownMorto.filter { it.chained }.sumOf { it.cards.size },
                old.view.stockSize,
            )
            val moved = snapshot.view.hand.filter { it in gained }
            val (givenAway, hiddenNow) = allocateReplacements(ownMorto, moved.takeLast(kept))
            delivers = delivers + givenAway
            hidden = hidden + hiddenNow
        }
        // Animações da mesa a partir das diferenças com o último snapshot incorporado.
        // O fim da partida (ROUND_OVER/GAME_OVER) chega junto da última jogada: ela também é animada (a batida, em
        // câmera lenta) e o anúncio espera o voo pousar. A desistência não anima nada.
        val keepFlights = sameRound && (snapshot.stage == Stage.PLAYING || !snapshot.resigned)
        val (newFlights, newFlashes) = if (effectiveMillis(state) > 0 && previous != null && keepFlights) {
            TableAnimations.derive(old, snapshot, hidden.values.flatten().toSet(), goOut = snapshot.view.phase == Phase.FINISHED, durationMillis = animationMillis, nextId = animationIds::incrementAndGet)
                .let { (flights, flashes) -> flights.map { it.scaled(state.animationScale) } to flashes }
        } else {
            emptyList<CardFlight>() to emptyList()
        }
        // Início de partida (jogo novo ou partida seguinte): distribuição do monte aos assentos.
        val dealFlights = if (dealing) {
            val hiddenCards = hidden.values.flatten().toSet()
            // Os 3 vermelhos do início da vez (já baixados pelo motor) fazem parte das 11 cartas dadas: chegam à mão e só
            // então vão à área de 3 vermelhos, na confirmação.
            val dealt = snapshot.view.hand.filter { it !in hiddenCards } +
                fresh.filter { it.seat == snapshot.viewerSeat && it.atTurnStart && !it.chained }.flatMap { it.cards }.filter { it !in snapshot.view.hand }
            // §3.1 estilo de verdade sorteado pelo motor (não mais um sorteio só da animação): a tela anima
            // exatamente o estilo que determinou quais cartas foram para cada jogador (view.dealStyle, público).
            val dealStyle = when (snapshot.view.dealStyle) {
                DealStyle.ONE_BY_ONE -> TableAnimations.DealStyle.WAVES
                DealStyle.THREE_BY_THREE -> TableAnimations.DealStyle.GROUPS_OF_THREE
            }
            TableAnimations.deal(snapshot, dealt, animationIds::incrementAndGet, durationMillis = animationMillis, style = dealStyle)
                .map { it.scaled(state.animationScale) }
                .map { if (state.opening) it.copy(delayMillis = it.delayMillis + com.gtranca.net.PREPARE_MILLIS) else it }
                .map { if (viewerGuessedThisRound) it.copy(delayMillis = it.delayMillis + DEAL_GUESS_MODAL_RESULT_MILLIS + OWN_GUESS_REACTION_MILLIS) else it }
        } else {
            emptyList()
        }
        // R1/R2: com um trecho no ar, as jogadas novas esperam na fila; sem voos novos não há o que ordenar.
        val queueIt = keepFlights && newFlights.isNotEmpty() && state.batchBusy
        val startNow = keepFlights && newFlights.isNotEmpty() && !state.batchBusy
        val endStep = if (snapshot.stage == Stage.PLAYING || old.history.size != snapshot.history.size) 0 else state.endStep
        val playing = snapshot.stage == Stage.PLAYING
        if (!playing) newCards = emptySet()
        return state.copy(
            snapshot = snapshot,
            selected = state.selected.filter { it in hand },
            newCards = newCards,
            swaps = if (playing) swaps else emptyList(),
            mortoSwaps = if (playing) mortoSwaps.filterKeys { id -> swaps.any { it.id == id } } else emptyMap(),
            flights = if (keepFlights) state.flights + (if (queueIt) emptyList() else newFlights) + dealFlights else dealFlights,
            queued = if (keepFlights && queueIt) state.queued + FlightBatch(newFlights, newFlashes) else if (keepFlights) state.queued else emptyList(),
            batchBusy = keepFlights && (state.batchBusy || startNow),
            batchSeq = if (startNow) state.batchSeq + 1 else state.batchSeq,
            batchLanding = if (startNow) landingMillis(newFlights, state) else state.batchLanding,
            dealIds = (if (playing && sameRound) state.dealIds else emptySet()) + dealFlights.map { it.id },
            // §3.6 BUG (relatado 2026-11-14): sem `leavingGuessPhases` aqui, o 1º snapshot da partida (ainda em fase
            // de palpite, `dealing=false` porque não há nada a animar enquanto se palpita) fixava `dealDone=true` e
            // nunca mais era recalculado dentro da mesma partida (só `previous==null || !sameRound` recalculava) —
            // mesmo na transição real de saída dos palpites para a 1ª jogada, quando [dealing] already fica `true` e
            // a distribuição de verdade merecia ser esperada como em qualquer outra partida.
            dealDone = if (previous == null || !sameRound || leavingGuessPhases) !dealing else state.dealDone,
            afterDeal = if (dealing) fresh.isNotEmpty() else state.afterDeal,
            flashes = if (keepFlights) state.flashes + (if (queueIt) emptyList() else newFlashes) else emptyList(),
            hidden = if (playing) hidden.filterKeys { id -> swaps.any { it.id == id } } else emptyMap(),
            delivers = if (playing) delivers.filterKeys { id -> swaps.any { it.id == id } } else emptyMap(),
            planChoice = state.planChoice.takeIf { snapshot.isHumanTurn },
            targetMeld = state.targetMeld?.takeIf {
                snapshot.isHumanTurn && snapshot.view.phase == Phase.AWAITING_DRAW && snapshot.view.tables[snapshot.view.side.index].meld(it) != null
            },
            takeMistake = state.takeMistake.takeIf { snapshot.isHumanTurn && snapshot.view.phase == Phase.AWAITING_DRAW },
            meldChoice = state.meldChoice.takeIf { snapshot.isHumanTurn },
            confirmDecline = state.confirmDecline && snapshot.isHumanTurn,
            confirmResign = state.confirmResign && snapshot.stage == old.stage && sameRound,
            endStep = endStep,
        )
    }

    /** Tira o próximo trecho da fila para o ar (ou marca que nada está no ar). */
    private fun releaseNext(state: Local): Local {
        val next = state.queued.firstOrNull() ?: return state.copy(batchBusy = false)
        return state.copy(
            queued = state.queued.drop(1),
            flights = state.flights + next.flights,
            flashes = state.flashes + next.flashes,
            batchSeq = state.batchSeq + 1,
            batchLanding = landingMillis(next.flights, state),
        )
    }

    private fun build(state: Local): GameUiState {
        val snapshot = state.snapshot
        val head = state.swaps.firstOrNull()
        // O diálogo do próprio 3 vermelho espera os voos em andamento (distribuição, compra) terminarem.
        val reveal = head?.takeIf { isOwn(it, snapshot) && state.dealDone && state.flights.isEmpty() }?.let { RedThreeReveal(it, state.hidden[it.id].orEmpty()) }
        val hidden = state.hidden.values.flatten().toSet()
        // Os 3 vermelhos ainda não encenados não aparecem na mesa (o atual entra quando a encenação termina).
        val staged = state.swaps.flatMap { it.cards }.toSet()
        // §6.5 o próprio 3 vermelho ainda não confirmado continua à vista na mão (o motor já o baixou): a compra pousa
        // nele e só depois vem o alerta da troca.
        // Numa reposição em cadeia (§6.5), só o 3 vermelho da compra aparece: o seguinte chega como reposição dele, depois
        // da confirmação. Os do início da vez (§3.5) e os do morto (§9.4) já estavam juntos na mão.
        val ownQueue = state.swaps.filter { isOwn(it, snapshot) }
        val chainHead = ownQueue.firstOrNull { !it.atTurnStart && it.id !in state.mortoSwaps }
        val ownPending = ownQueue
            .filter { ((it.atTurnStart || it.id in state.mortoSwaps) && (!it.chained || delivered(it, state))) || it == chainHead }
            .flatMap { it.cards }
            .filter { it !in snapshot.view.hand }
        val visibleHand = snapshot.view.hand.filter { it !in hidden } + ownPending
        // manualOverride (16/11/2026, só apresentação: não é regra, não tem seção em definition.md): nunca separa
        // (o jogador já controla toda posição) e nunca chama o comparador — a ordem é a última arrastada
        // ([Local.manualOrder]), com as cartas que ainda não foram posicionadas (novas na mão, ou a 1ª vez neste
        // modo) completando o fim, na ordem natural da mão.
        val split = if (!state.manualOverride && state.separateSpecial) HandOrder.split(visibleHand, state.sort) else null
        val hand = when {
            state.manualOverride -> state.manualOrder.filter { it in visibleHand } + visibleHand.filterNot { it in state.manualOrder }
            else -> split?.all ?: HandOrder.sort(visibleHand, state.sort)
        }
        val ownSwapPending = state.swaps.any { isOwn(it, snapshot) }
        val held = turnHeld(state)
        val legal = if (ownSwapPending || held) emptyList() else snapshot.humanLegal
        return GameUiState(
            snapshot = snapshot,
            hand = hand,
            customHand = split,
            selected = state.selected.filter { it in visibleHand },
            // §17.6 o realce das cartas jogáveis é do b1 (Green-LED): sem ele nada é calculado nem mostrado.
            highlighted = if (com.gtranca.engine.BoosterCatalog.GREEN_LED in boosters) HumanTurnResolver.highlightedCards(hand, legal, state.selected) else emptySet(),
            newCards = state.newCards - hidden,
            sort = state.sort,
            manualOverride = state.manualOverride,
            redThrees = snapshot.view.redThrees.map { side -> side.filter { it !in staged } },
            stagedRedThrees = staged,
            reveal = reveal,
            ownSwapPending = ownSwapPending,
            banner = head?.takeIf { state.dealDone && reveal == null && !isOwn(it, snapshot) && state.flights.none { f -> f.id !in state.dealIds } && state.settling <= 0 },
            swapNoticeMillis = if (state.afterDeal) minOf(swapAnimationMillis, DEAL_SWAP_PAUSE_MILLIS) else (swapAnimationMillis * state.speed).toLong(),
            planChoice = state.planChoice,
            targetMeld = state.targetMeld,
            takeMistake = state.takeMistake,
            meldChoice = state.meldChoice,
            confirmDecline = state.confirmDecline,
            confirmResign = state.confirmResign,
            message = state.message,
            // A última jogada da partida (descarte ou baixa de quem bateu) pousa na mesa antes do anúncio aparecer.
            endScreen = endScreen(snapshot, state.endStep).takeUnless { state.endStep == 0 && !snapshot.resigned && (state.flights.isNotEmpty() || state.queued.isNotEmpty()) },
            flights = state.flights,
            queuedFlights = state.queued.flatMap { it.flights },
            canastaFlashes = state.flashes,
            animationMillis = effectiveMillis(state),
            personas = externalPersonas?.value ?: personas,
            turnHeld = held,
            remoteTurns = multiplayer,
            canHideHand = multiplayer,
            handHidden = multiplayer && state.handHidden,
            boosters = boosters,
            boosterEverUsed = seatState.everUsed,
            boosterSelectorPending = state.selectorPending,
            reactionsEnabled = com.gtranca.engine.BoosterCatalog.REACTIONS in boosters,
            reactionsLeft = seatState.reactionsLeft,
            seatReactions = state.seatReactions.mapValues { it.value.first },
            lastReaction = state.lastReaction,
            boosterSelectorRound = state.pendingBoosterRound,
            boostersAwaitingSeat = snapshot.view.currentSeat.takeIf { it.index in state.choosingBoosters && it != snapshot.viewerSeat },
            ownReaction = state.ownReaction,
            ownReactionId = state.ownReactionId,
            opponentFits = if (com.gtranca.engine.BoosterCatalog.RED_LED in boosters && !ownSwapPending && !held) com.gtranca.engine.RedLed.marks(snapshot.view) else emptyMap(),
            ownGuessReaction = state.ownGuessReaction,
            dealGuessModalResult = state.dealGuessModalResult,
            dealGuessSent = state.dealGuessSent,
            dealGuessDone = state.dealGuessDone,
            dealGuessTapped = state.dealGuessTapped,
            dealGuessPills = state.dealGuessPills,
            partnerGuessReaction = state.partnerGuessReaction,
            dealPending = !state.dealDone,
            dealFlightIds = state.dealIds,
            opening = state.opening,
            shuffleAnnounce = state.shuffleAnnounce,
        ).withoutCardsBeforeDeal()
    }

    /** §3.5 o 3 vermelho em cadeia de [notice] já chegou à mão: a troca que o traz foi confirmada. */
    private fun delivered(notice: RedThreeNotice, state: Local): Boolean =
        state.delivers.any { (from, to) -> notice.id in to && state.swaps.none { it.id == from } }

    private fun endScreen(snapshot: GameSnapshot, step: Int): EndScreen? = when {
        snapshot.stage == Stage.PLAYING -> null
        snapshot.resigned -> EndScreen.FINAL
        // §13.1 quem desistiu nunca pontua a partida em andamento (GameController.resign()): se isso aconteceu ainda
        // na 1ª partida, o lado que ganhou chega aqui com Stage.GAME_OVER e history vazio (ele não desistiu, então
        // snapshot.resigned acima é só do lado de quem desistiu, não do vencedor) - RoundSummaryScreen (FINAL_TABLE/
        // ROUND_POINTS) usa history.last() e travava o app.
        snapshot.stage == Stage.GAME_OVER && snapshot.history.isEmpty() -> EndScreen.FINAL
        snapshot.stage == Stage.ROUND_OVER -> if (step == 0) EndScreen.FINAL_TABLE else EndScreen.ROUND_POINTS
        else -> EndScreen.entries[step.coerceAtMost(EndScreen.entries.lastIndex)]
    }

    // ---------- gestos ----------

    /** Mesa multijogador: esconde ou mostra as cartas da mão (a seleção é limpa ao esconder). */
    override fun onToggleHideHand() {
        if (!multiplayer) return
        local.update { it.copy(handHidden = !it.handHidden, selected = if (!it.handHidden) emptyList() else it.selected) }
    }

    override fun onCardClick(card: Card) = local.update { state ->
        // Cartas escondidas não se selecionam: um aviso curto lembra de mostrá-las.
        if (multiplayer && state.handHidden) return@update state.copy(message = UiMessage.ShowCardsToPlay)
        val selected = state.selected.filter { it in state.snapshot.view.hand }
        state.copy(selected = if (card in selected) selected - card else selected + card, message = null)
    }

    override fun onClearSelection() = local.update { it.copy(selected = emptyList()) }

    /** Toque em Valor/Naipe: único jeito de saír do arrasto livre ([Local.manualOverride]). */
    override fun onSortChange(sort: HandSort) = updatePrefs { it.copy(sort = sort, manualOverride = false) }

    override fun onSpecialColumnToggle() = updatePrefs { it.copy(separateSpecial = !it.separateSpecial) }

    /**
     * O jogador soltou o arrasto nesta ordem (16/11/2026). Se não mudou nada de verdade (soltou no mesmo lugar ou
     * numa área inválida), não faz nada — a mão continua no critério de antes. Só com uma posição realmente
     * diferente liga [Local.manualOverride] (e desliga "separar", que não existe sem um critério ativo); nenhum
     * dos dois é gravado no perfil.
     */
    override fun onHandReorder(order: List<Card>) = local.update { state ->
        if (order == build(state).hand) state else state.copy(manualOverride = true, manualOrder = order, separateSpecial = false)
    }

    private fun updatePrefs(change: (Local) -> Local) {
        val updated = local.updateAndGet(change)
        val id = HandPrefs(updated.sort, updated.separateSpecial).id
        persistence?.let { store -> writes.enqueue { store.saveHandSort(id) } }
    }

    override fun onDraw() = play(PlayIntent.Draw)

    override fun onTakeDiscardPile() = play(PlayIntent.TakeDiscardPile)

    /**
     * §3.6 (ajuste de 15/11/2026, toque único) o jogador tocou a tela com o indicador no número [number] (o
     * estágio do indicador naquele instante, já dentro da faixa fixa do papel/modo, §3.8.2 do telas-app.md). Como
     * em qualquer outra jogada, a tela nunca decide sozinha se acertou nem monta a ação por conta própria: escolhe,
     * em `legalActions`, a ação que [com.gtranca.engine.model.dealGuessAction] constrói para esse número — se não
     * estiver lá (fora da faixa, toque atrasado etc.), a jogada é ignorada, como qualquer `onX` desta interface.
     * Devolve se o motor aceitou (ver KDoc de [TableEvents.onGuessDealNumber]: a tela só trava o toque nesse caso).
     */
    override fun onGuessDealNumber(number: Int): Boolean {
        val snapshot = controller.state.value
        if (!snapshot.isHumanTurn || !controller.awaitingHuman() || turnHeld(local.value)) return false
        val action = snapshot.humanLegal.firstOrNull { it == com.gtranca.engine.model.dealGuessAction(number) } ?: return false
        val stage = if (snapshot.view.phase == Phase.DEAL_GUESS_MORTO) DealGuessStage.MORTO else DealGuessStage.HAND
        if (!submit(action, snapshot.humanRequestId)) return false
        // §3.6 (25/11/2026) o modal não reabre para este palpite por uma vista atrasada; só se o servidor ainda o
        // pedir depois de DEAL_GUESS_RESEND_MILLIS (envio perdido, fdbcd17).
        val key = DealGuessKey(snapshot.roundNumber, stage)
        // §3.6 (8ª rodada, 04/12/2026) o número tocado vai para o MESMO mapa que [GameUiState.dealGuessTappedNumber]
        // lê — a fonte de verdade do "congelamento" da barra passa a morar aqui, não em `remember(prompt)` dentro
        // de `DealGuessModal` (ver KDoc de `GameUiState.dealGuessTapped`).
        local.update { it.copy(dealGuessSent = it.dealGuessSent + key, dealGuessTapped = it.dealGuessTapped + (key to number)) }
        viewModelScope.launch {
            delay(DEAL_GUESS_RESEND_MILLIS)
            // Envio perdido de verdade: limpa os dois juntos, para o próximo toque poder tentar de novo do zero.
            local.update { it.copy(dealGuessSent = it.dealGuessSent - key, dealGuessTapped = it.dealGuessTapped - key) }
        }
        return true
    }

    /** Toque no lixo: antes de comprar, pegar o lixo; depois, descartar a carta selecionada (§4.3, §8). */
    override fun onDiscardPileClick() {
        when (controller.state.value.view.phase) {
            Phase.AWAITING_DRAW -> play(PlayIntent.TakeDiscardPile)
            Phase.PLAYING -> play(PlayIntent.Discard)
            Phase.FINISHED -> Unit
            // §3.6 o lixo nem aparece durante o palpite (o monte é que fica escondido, mas o toque no lixo não faz nada aqui).
            Phase.DEAL_GUESS_HAND, Phase.DEAL_GUESS_MORTO -> Unit
        }
    }

    override fun onCreateMeld() = play(PlayIntent.CreateMeld)
    override fun onNewMeld() = play(PlayIntent.NewMeld)

    override fun onAddToMeld(meldId: MeldId) = play(PlayIntent.AddToMeld(meldId))

    override fun onDiscard() = play(PlayIntent.Discard)

    /** §6.7 "Queimar jogada": dispara na hora, sem confirmação (a jogada continua, não fecha nem avança a vez). */
    override fun onBurnOpeningAttempt() = play(PlayIntent.BurnOpeningAttempt)

    /** §10.2 recusar a compra encerra a partida sem vencedor: pede confirmação. */
    override fun onDeclineDraw() {
        if (Action.DeclineDraw in controller.state.value.humanLegal) local.update { it.copy(confirmDecline = true) }
    }

    override fun onConfirmDecline() {
        local.update { it.copy(confirmDecline = false) }
        play(PlayIntent.DeclineDraw)
    }

    override fun onDismissDecline() = local.update { it.copy(confirmDecline = false) }

    /** Escolha entre planos de pegar o lixo (todos vindos de `legal`). */
    override fun onPlanChosen(action: Action.TakeDiscardPile) {
        val requestId = local.value.planRequestId
        local.update { it.copy(planChoice = null) }
        submit(action, requestId)
    }

    override fun onDismissPlanChoice() = local.update { it.copy(planChoice = null) }

    /** Antes de comprar, tocar num jogo do próprio lado o indica (ou desmarca) como destino do topo do lixo (§5.1). */
    override fun onMeldTarget(meldId: MeldId) = local.update { state ->
        state.copy(targetMeld = if (state.targetMeld == meldId) null else meldId, message = null)
    }

    /** "Ver opções" no modal do engano: todos os planos legais, resolvidos no mesmo pedido. */
    override fun onTakeMistakeOptions() = local.update { state ->
        val mistake = state.takeMistake ?: return@update state
        state.copy(takeMistake = null, planChoice = PlanRanking.rank(mistake.options, state.snapshot.view))
    }

    override fun onDismissTakeMistake() = local.update { it.copy(takeMistake = null) }

    /** Escolha entre as opções de "Baixar" (todas vindas de `legal`). */
    override fun onMeldChosen(action: Action) {
        val requestId = local.value.planRequestId
        local.update { it.copy(meldChoice = null) }
        submit(action, requestId)
    }

    override fun onDismissMeldChoice() = local.update { it.copy(meldChoice = null) }

    override fun onMessageShown() = local.update { it.copy(message = null) }

    override fun onShuffleAnnounceShown() = local.update { it.copy(shuffleAnnounce = null) }

    /** "Baixar 3 vermelho": encerra a encenação; o 3 vermelho aparece na mesa e a reposição, como nova. */
    override fun onRevealConfirmed() {
        var landing = 0L
        local.update { state ->
            landing = 0
            val head = state.swaps.firstOrNull()?.takeIf { isOwn(it, state.snapshot) } ?: return@update state
            val flights = swapFlights(head, state)
            landing = landingMillis(flights, state)
            state.copy(
                swaps = state.swaps.drop(1),
                hidden = state.hidden - head.id,
                flights = state.flights + flights,
                settling = state.settling + if (landing > 0) 1 else 0,
                afterDeal = false,
            )
        }
        settleAfter(landing)
    }

    /** Tempo até o último voo de [flights] pousar (atraso do voo + duração); 0 sem voos (animações desligadas). */
    private fun landingMillis(flights: List<CardFlight>, state: Local): Long =
        if (flights.isEmpty()) 0 else flights.maxOf { it.delayMillis + (effectiveMillis(state) * it.durationFactor).toLong() }

    /**
     * §3.5/§6.5 uma troca foi encenada: o controlador só segue [landing] ms depois, quando os voos dela já pousaram.
     * Por tempo (não pela tela), para não travar se a mesa não estiver composta. Sem isso, a vez do humano podia abrir
     * com o 3 vermelho do adversário ainda voando (ex.: morto indireto com 3 vermelho, §9.3/§9.4).
     */
    private fun settleAfter(landing: Long) {
        if (landing <= 0) return
        viewModelScope.launch {
            delay(landing)
            local.update { it.copy(settling = it.settling - 1) }
        }
    }

    /** §13.1 desistir pede confirmação; cancelar volta como se nada tivesse acontecido. */
    override fun onResign() = local.update { it.copy(confirmResign = true) }

    override fun onDismissResign() = local.update { it.copy(confirmResign = false) }

    override fun onConfirmResign() {
        local.update { it.copy(confirmResign = false) }
        controller.resign()
    }

    fun onNextRound() {
        // §17.3 (30/10/2026) os boosters valem o jogo todo: a partida nova não tem seletor; só as reações recomeçam (§17.8).
        table = table.newRound()
        local.update { it.copy(ownReaction = null) }
        controller.continueToNextRound()
    }

    private val reactionIds = AtomicLong(0)

    /**
     * §17.8 b3: envia uma reação (gasta 1 dos 3 usos da partida). Sem o booster ou sem usos, nada acontece. A reação fica à
     * vista por [REACTION_SHOW_MILLIS] (*tempo provisório, revisar com produto*).
     */
    override fun onReaction(reaction: com.gtranca.engine.Reaction) {
        if (!playsLocally) {
            // §17.8 mesa multijogador: o anfitrião valida e repassa a todos (a reação volta por [showSeatReaction]).
            if (seatState.reactionsLeft > 0) controller.sendReaction(local.value.snapshot.roundNumber, reaction)
            return
        }
        val used = table.useReaction(humanSeat.index) ?: return
        table = used
        val id = reactionIds.incrementAndGet()
        local.update { it.copy(ownReaction = reaction, ownReactionId = id, lastReaction = ReactionEvent(humanSeat, reaction, id)) }
        // §17.8 os usos que sobraram ficam no jogo salvo (o "Continuar" os retoma como estavam).
        (controller as? LocalTableDriver)?.let { enqueueSave(it.controller.saveSnapshot()) }
        viewModelScope.launch {
            delay(REACTION_SHOW_MILLIS)
            local.update { if (it.ownReactionId == id) it.copy(ownReaction = null, lastReaction = it.lastReaction?.takeIf { e -> e.id != id }) else it }
        }
    }

    /** §17.8 uma reação chegou da mesa: a do próprio assento aparece junto da mão, a dos outros junto da pílula. */
    private fun showSeatReaction(shown: com.gtranca.game.SeatReaction) {
        val id = reactionIds.incrementAndGet()
        if (shown.seat == local.value.snapshot.viewerSeat.index) {
            local.update { it.copy(ownReaction = shown.reaction, ownReactionId = id, lastReaction = ReactionEvent(Seat(shown.seat), shown.reaction, id)) }
        } else {
            local.update { it.copy(seatReactions = it.seatReactions + (shown.seat to (shown.reaction to id)), lastReaction = ReactionEvent(Seat(shown.seat), shown.reaction, id)) }
        }
        viewModelScope.launch {
            delay(REACTION_SHOW_MILLIS)
            local.update { state ->
                if (shown.seat == state.snapshot.viewerSeat.index) {
                    if (state.ownReactionId == id) state.copy(ownReaction = null, lastReaction = state.lastReaction?.takeIf { e -> e.id != id }) else state
                } else if (state.seatReactions[shown.seat]?.second == id) state.copy(seatReactions = state.seatReactions - shown.seat, lastReaction = state.lastReaction?.takeIf { e -> e.id != id }) else state
            }
        }
    }

    /** §17.3 Seguir no seletor: os boosters da partida ([chosen], já debitados) valem e a próxima partida começa. */
    fun onBoostersConfirmed(chosen: List<String>) {
        if (!local.value.selectorPending) return
        if (!playsLocally) {
            // §17.3 mesa multijogador: registra no assento, no anfitrião; a distribuição aparece depois (o condutor libera).
            val round = local.value.pendingBoosterRound
            confirmedBoosterRound = round
            controller.confirmBoosters(round, chosen)
            local.update { it.copy(selectorPending = false) }
            return
        }
        table = table.confirm(humanSeat.index, chosen, local.value.snapshot.roundNumber + 1)
        local.update { it.copy(selectorPending = false, ownReaction = null) }
        controller.continueToNextRound()
    }

    /**
     * §17.3 (11/12/2026) "Alterar boosters" na ficha "Seus boosters": troca a escolha **no meio do jogo** com
     * [chosen] (os nichos do seletor reaberto). Debita **localmente** (robôs e multijogador local: o custo de cada
     * id que ainda não estava em [SeatBoosters.everUsed]) e registra no assento, sem reiniciar `round` nem
     * `reactionsUsed`. Sem efeito online ([boosterInventory] é `null` ali): a fonte própria do seletor
     * ([com.gtranca.ui.online.OnlineBoosterUpdateSource]) já debitou e confirmou no servidor antes de chamar isto, e
     * o `seatBoosters` do condutor já chega atualizado por fora (o `boostersTick` cuida de refazer a tela).
     */
    fun onBoostersUpdated(chosen: List<String>) {
        val inventory = boosterInventory ?: return
        val everUsed = seatState.everUsed
        val round = local.value.snapshot.roundNumber
        viewModelScope.launch {
            val confirmed = inventory.reconfirmLoadout(chosen, everUsed)
            if (playsLocally) {
                table = table.update(humanSeat.index, confirmed.boosters)
                local.update { it.copy(boostersTick = it.boostersTick + 1) }
            } else {
                controller.updateBoosters(round, confirmed.boosters)
            }
        }
    }

    /** Avança entre as telas de fim de partida/jogo (anúncio → pontos → anúncio do jogo → final). */
    fun onEndNext() = local.update { it.copy(endStep = it.endStep + 1) }

    private fun play(intent: PlayIntent) {
        // Toque atrasado (ex.: toque duplo): se o controlador não espera mais o humano (a jogada anterior já foi
        // enviada, a vez mudou), ignora em vez de mostrar um motivo de outra situação. Durante a encenação de 3
        // vermelho a mesa está bloqueada.
        val snapshot = controller.state.value
        val ownSwapPending = local.value.let { l -> l.swaps.any { isOwn(it, l.snapshot) } }
        if (!snapshot.isHumanTurn || !controller.awaitingHuman() || ownSwapPending || turnHeld(local.value)) return
        val requestId = snapshot.humanRequestId
        val selected = local.value.selected.filter { it in snapshot.view.hand }
        val resolution = HumanTurnResolver.resolve(intent, selected, snapshot.humanLegal, local.value.targetMeld) { controller.explain(it, requestId) }
        if (resolution !is Resolution.Play && controller.state.value !== snapshot) return
        when (resolution) {
            is Resolution.Play -> submit(resolution.action, requestId)
            is Resolution.ChoosePlan ->
                local.update { it.copy(planChoice = PlanRanking.rank(resolution.options, snapshot.view), planRequestId = requestId, message = null) }
            is Resolution.TakeMistake -> local.update { it.copy(takeMistake = resolution, planRequestId = requestId, message = null) }
            is Resolution.Rejected -> local.update { it.copy(message = UiMessage.Rejected(resolution.reason)) }
            Resolution.SelectOneCardToDiscard -> local.update { it.copy(message = UiMessage.SelectOneCardToDiscard) }
            is Resolution.ChooseMeld ->
                local.update { it.copy(meldChoice = PlanRanking.rankMelds(resolution.options, snapshot.view), planRequestId = requestId, message = null) }
        }
    }

    /** A tela avisa que a distribuição terminou de ser animada (o último voo pousou). */
    override fun onDealAnimationFinished() {
        var round = 0
        var changed = false
        local.update { state ->
            round = state.snapshot.roundNumber
            changed = !state.dealDone
            if (changed) state.copy(dealDone = true) else state
        }
        if (changed) controller.dealAnimationDone(round)
    }

    /** Escala de animação do sistema mudou (a tela observa `ANIMATOR_DURATION_SCALE`); 0 desliga os voos. */
    fun onAnimationScaleChanged(scale: Float) = local.update { state -> state.withScales(systemScale = scale, speed = state.speed) }

    /** Velocidade das animações escolhida pelo jogador (Perfil ou botão da mesa): normal ou [SLOW_FACTOR] vezes mais lenta. */
    fun onSpeedChanged(slow: Boolean) {
        val speed = speedFor(slow)
        controller.dealDelayScale = speed.toDouble()
        local.update { state -> state.withScales(systemScale = state.systemScale, speed = speed) }
    }

    private fun Local.withScales(systemScale: Float, speed: Float): Local {
        val scale = systemScale * speed
        if (scale == animationScale) return copy(systemScale = systemScale, speed = speed)
        return copy(
            systemScale = systemScale,
            speed = speed,
            animationScale = scale,
            flights = if (scale <= 0f) emptyList() else flights,
            flashes = if (scale <= 0f) emptyList() else flashes,
            queued = if (scale <= 0f) emptyList() else queued,
            batchBusy = batchBusy && scale > 0f,
        )
    }

    /** Duração efetiva de cada animação (configurada × escala do sistema). */
    private fun effectiveMillis(state: Local): Long = (animationMillis * state.animationScale).toLong().coerceAtLeast(0)

    private fun CardFlight.scaled(scale: Float): CardFlight = copy(delayMillis = (delayMillis * scale).toLong())

    /**
     * §6.5 voos da troca encenada [notice] (que está saindo da fila de [state]): o 3 vermelho vai à área do lado e a
     * reposição chega do monte. Do humano: numa cadeia (mesma compra), a reposição de uma troca é o 3 vermelho da troca
     * seguinte, e a da última é a carta revelada agora; vindo do morto (§9.4), sem reposição do monte. De outro assento,
     * a reposição chega virada.
     */
    private fun swapFlights(notice: RedThreeNotice, state: Local): List<CardFlight> {
        if (effectiveMillis(state) <= 0) return emptyList()
        val viewer = state.snapshot.viewerSeat
        val fromMorto = state.mortoSwaps[notice.id]
        // Do humano: primeiro as cartas das trocas em cadeia que esta troca entrega (são 3 vermelhos que vão à mesa na
        // troca seguinte), depois as reposições que ficam na mão.
        val given = state.delivers[notice.id].orEmpty().flatMap { id -> state.swaps.first { it.id == id }.cards }
        val kept = state.hidden[notice.id]?.toList().orEmpty()
        val replacement = when {
            notice.seat != viewer -> TableAnimations.Replacement.FaceDown(notice.cards.size)
            given.isNotEmpty() || kept.isNotEmpty() -> TableAnimations.Replacement.Revealed(given + kept)
            fromMorto != null -> TableAnimations.Replacement.None
            else -> {
                val next = state.swaps.getOrNull(1)
                if (!notice.atTurnStart && next != null && next.seat == viewer && !next.atTurnStart && next.id !in state.mortoSwaps) {
                    TableAnimations.Replacement.Revealed(next.cards)
                } else {
                    TableAnimations.Replacement.None
                }
            }
        }
        // notice.after == 0 (início da vez, TurnRedThrees.kt) não tem ação anterior: a posição não pode ficar negativa,
        // senão envenena turnRevealCursor/.take() em TableScreen.kt com um cursor inválido.
        return TableAnimations.redThreeSwap(notice, viewer, replacement, animationIds::incrementAndGet, fromMorto, turnEventIndex = (notice.after - 1).coerceAtLeast(0))
            .map { it.scaled(state.animationScale) }
    }

    /** Tempo da animação de distribuição (pior caso entre os dois estilos em avaliação, [TableAnimations.worstCaseDealMillis]). */
    private fun dealAnimationMillis(config: GameConfig): Long = TableAnimations.worstCaseDealMillis(
        config.mode.seatCount, config.rules.cardsPerHand, config.rules.mortoCount, config.rules.cardsPerMorto, animationMillis,
    ) + EXPIRY_MARGIN_MILLIS

    companion object {
        /** Folga para a limpeza de uma animação depois do fim do desenho. */
        private const val EXPIRY_MARGIN_MILLIS: Long = 150

        /** Folga da rede de segurança da distribuição: a tela tem este tempo a mais para avisar que terminou. */
        private const val DEAL_SIGNAL_GRACE_MILLIS: Long = 1_500

        /** Pausa entre o fim da distribuição e a 1ª troca de 3 vermelho de um bot. */
        const val DEAL_SWAP_PAUSE_MILLIS: Long = 400

        /** Duração padrão de cada animação da mesa (300–600 ms). */
        const val DEFAULT_ANIMATION_MILLIS: Long = 450

        /** Duração padrão da animação de troca de 3 vermelho de outro assento. */
        const val DEFAULT_SWAP_ANIMATION_MILLIS: Long = 1_800

        /** §17.8 quanto tempo a reação enviada fica à vista (*provisório, revisar com produto*). */
        const val REACTION_SHOW_MILLIS: Long = 3_000

        /** §3.6 quanto tempo a pílula de quem palpitou mostra a reação reduzida (confete/tremor). */
        const val DEAL_GUESS_PILL_MILLIS: Long = 1_600

        /**
         * §3.6 quanto tempo este estado fica preenchido (`GameUiState.partnerGuessReaction` não-nulo), 14/11/2026:
         * 3 s, o tempo "parado" pedido pelo usuário (telas-app.md 3.8.2). A UI (`GuessSideReactionOverlay`) conduz a
         * própria animação (entrada, repouso e saída deslizando para fora da mesa) a partir da última reação
         * não-nula recebida, então ela continua visível mesmo depois deste `delay` zerar o estado aqui — nunca
         * bloqueia nada (o motor já foi liberado na hora, antes deste `delay` sequer começar). Não gira
         * [GameUiState.isDealGuessing]: só o palpite do PRÓPRIO jogador faz isso (ver [OWN_GUESS_REACTION_MILLIS]).
         */
        const val PARTNER_GUESS_REACTION_MILLIS: Long = 3_000

        /**
         * §3.6 (ajuste de 15/11/2026, pedido do usuário) quanto tempo depois de armado ([reactToGuess]) este
         * estado ([GameUiState.ownGuessReaction]) continua preenchido — substitui a antiga tela cheia que só
         * fechava no toque. Ao contrário de [PARTNER_GUESS_REACTION_MILLIS] (puramente cosmético: a reação do
         * parceiro nunca bloqueia nada), zerar este estado **também** faz [GameUiState.isDealGuessing] voltar a
         * `false` e o monte reaparecer — igual à antiga regra "escondido até o toque fechar a reação", só que com
         * um timer fixo em vez de um toque. O valor (1,5 s) é o pedido do usuário para a duração **visível** da
         * reação; não precisa (e hoje não coincide exatamente com) o fim da animação de entrada/repouso/saída que
         * [GuessSideReactionOverlay] conduz por conta própria (a carta pode continuar visível, saindo da mesa, por
         * mais algumas centenas de ms depois deste timer zerar o estado — mesma folga que já existia pro parceiro).
         */
        const val OWN_GUESS_REACTION_MILLIS: Long = 1_500

        /**
         * §3.6 (17/11/2026, pedido do usuário) quanto tempo o modal do palpite do PRÓPRIO jogador ([GameUiState.
         * dealGuessModalResult]) continua aberto, mostrando o selo ✓/✗ ao lado do número escolhido, antes de fechar
         * — pausa **separada** da de [OWN_GUESS_REACTION_MILLIS] (o repouso da reação na mesa, que só começa depois
         * desta aqui terminar): duas pausas de 1,5 s em sequência, não a mesma. O parceiro nunca teve modal, então
         * a reação dele ([PARTNER_GUESS_REACTION_MILLIS]) continua armada na hora, sem esta fase.
         */
        const val DEAL_GUESS_MODAL_RESULT_MILLIS: Long = 1_500

        /** §3.6 tempo sem resposta do palpite enviado até o modal poder reabrir (envio perdido na mesa online). */
        const val DEAL_GUESS_RESEND_MILLIS: Long = 8_000

        /** Fator de duração da velocidade "lenta" (30% mais lenta). */
        const val SLOW_FACTOR: Float = 1.3f

        fun speedFor(slow: Boolean): Float = if (slow) SLOW_FACTOR else 1f
    }

    private fun submit(action: Action, requestId: Long): Boolean {
        val snap = controller.state.value
        val accepted = controller.submit(action, requestId)
        if (accepted) {
            // XP de desempenho (`docs/plano-xp.md`, Fase 4): só a mesa multijogador local grava aqui (nunca a
            // online, onde `persistence` nunca é passado); o jogo offline já grava dentro do próprio
            // `GameController`, antes mesmo de chegar a este `submit`.
            if (multiplayer && persistence != null) recordMultiplayerXpDecision(snap, action)
            local.update { it.copy(selected = emptyList(), targetMeld = null, newCards = emptySet(), message = null) }
        }
        return accepted
    }
}

/** §16.7 o jogo local que vira online: configuração jogada, semente, estado salvo e o personagem de cada assento de robô. */
data class HandOff(
    val config: GameConfig,
    val gameSeed: Long,
    val snapshot: SaveSnapshot,
    val robots: Map<Int, String>,
    /** §17.3 os boosters de cada assento (a partida em andamento já tem os escolhidos). */
    val boosters: com.gtranca.engine.TableBoosters = com.gtranca.engine.TableBoosters(),
)
