package com.gtranca.game

import com.gtranca.ai.Difficulty
import com.gtranca.ai.createBot
import com.gtranca.data.XpDecision
import com.gtranca.engine.Action
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.Suit
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * [buildMatchRecord] (`docs/plano-xp.md`, extensão "histórico jogada a jogada dos últimos Jogos"): o resumo do
 * Jogo (participantes, pontuação final, Partidas) e as decisões são montados a partir do [GameSnapshot] e da
 * configuração, sem depender de UI (função pura, testável na JVM).
 */
class XpMatchRecordTest {

    /** Bots como no `:sim` (mesmo padrão de `GameControllerTest.simLikePlayers`). */
    private fun simLikePlayers(mode: GameMode, sides: List<Difficulty>, gameSeed: Long): List<SeatPlayer> =
        mode.seats.map { seat ->
            BotSeatPlayer(createBot(sides[mode.sideOf(seat).index], Random(botSeed(gameSeed, seat.index))))
        }

    /** Jogo de bots até o fim (§13), só para produzir um [GameSnapshot] real com histórico não vazio. */
    private suspend fun TestScope.finishedSnapshot(config: GameConfig, seed: Long): GameSnapshot {
        val controller = GameController(
            config, seed, simLikePlayers(config.mode, listOf(config.difficulty, config.difficulty), seed),
            computeDispatcher = StandardTestDispatcher(testScheduler), botDelayMillis = 0,
        )
        controller.run()
        return controller.state.value
    }

    private val someCard = Card(Rank.SEVEN, Suit.HEARTS)

    private fun decision(quality: Double) = XpDecision(
        roundNumber = 1,
        turnNumber = 1,
        hand = listOf(someCard),
        action = Action.Discard(someCard),
        events = listOf(PublicEvent(Seat(0), Action.Discard(someCard))),
        quality = quality,
    )

    @Test
    fun `resumo traz modo, pontuacao final e as Partidas do snapshot`() = runTest {
        val config = GameConfig(GameMode.INDIVIDUAL, Difficulty.MEDIO, targetScore = 1000, rules = NO_DEAL_GUESS)
        val snapshot = finishedSnapshot(config, seed = 11L)
        snapshot.stage shouldBe Stage.GAME_OVER
        snapshot.history.isEmpty() shouldBe false

        val personas = listOf(
            Persona("Ana"),
            Persona("Bolt", character = BotCharacter(BotProfile.JOVEM, BotLevel.of(config.difficulty))),
        )
        val record = buildMatchRecord(
            gameId = "g1",
            snapshot = snapshot,
            config = config,
            personas = personas,
            humanSeat = Seat(0),
            decisions = listOf(decision(70.0), decision(30.0)),
            now = { 999L },
        )

        record.matchId shouldBe "g1"
        record.playedAt shouldBe 999L
        record.mode shouldBe GameMode.INDIVIDUAL
        record.finalScores shouldBe snapshot.totals
        record.rounds shouldBe snapshot.history
        record.decisions shouldBe listOf(decision(70.0), decision(30.0))
    }

    @Test
    fun `participante humano fica sem dificuldade e o robo leva a dificuldade da mesa`() = runTest {
        val config = GameConfig(GameMode.INDIVIDUAL, Difficulty.DIFICIL, targetScore = 1000, rules = NO_DEAL_GUESS)
        val snapshot = finishedSnapshot(config, seed = 12L)
        val personas = listOf(Persona("Ana"), Persona("Bolt", character = BotCharacter(BotProfile.JOVEM, BotLevel.of(config.difficulty))))

        val record = buildMatchRecord("g2", snapshot, config, personas, humanSeat = Seat(0), decisions = emptyList())

        record.participants.size shouldBe 2
        val human = record.participants.single { it.seatIndex == 0 }
        human.isHuman shouldBe true
        human.difficultyId shouldBe null
        human.humanLevel shouldBe null
        human.sideIndex shouldBe Side(0).index
        human.name shouldBe "Ana"

        val robot = record.participants.single { it.seatIndex == 1 }
        robot.isHuman shouldBe false
        robot.difficultyId shouldBe Difficulty.DIFICIL.id
        robot.sideIndex shouldBe Side(1).index
        robot.name shouldBe "Bolt"
    }
}
