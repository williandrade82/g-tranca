package com.gtranca.ui.online

import com.gtranca.ai.Difficulty
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.DealGuess
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Guess
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideTable
import com.gtranca.engine.model.Suit
import com.gtranca.online.contracts.OnlineSeatView
import com.gtranca.online.contracts.Welcome
import com.gtranca.online.contracts.TableStage as OnlineStage
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.Punicao
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TempoDeJogada
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Etapa B (§18.3): as regras da mesa do servidor viram a configuração da tela do jogo. */
class OnlineTableDriverTest {
    @Test
    fun `18_2 a mesa do servidor vira duplas, alvo 1500, aposta 50 e robos faceis na tela do jogo`() {
        val table = TableRules(
            TableMode.DUPLAS, "{}", targetScore = 1500, bet = 50, skillBoostersAllowed = true,
            tempoDeJogada = TempoDeJogada.QUINZE_MINUTOS, punicao = Punicao.PERDE_APOSTA, robotLevel = BotLevel.FACIL,
        )
        val config = OnlineTableDriver.configOf(table, RuleSet.CLASSICA)
        config.mode shouldBe GameMode.DUPLAS
        config.targetScore shouldBe 1500
        config.stake shouldBe 50
        config.difficulty shouldBe Difficulty.FACIL
        config.rules shouldBe RuleSet.CLASSICA
        config.skillBoosters shouldBe true
    }

    @Test
    fun `os niveis dos robos do servidor viram as dificuldades do app`() {
        val base = TableRules(TableMode.INDIVIDUAL, "{}")
        OnlineTableDriver.configOf(base.copy(robotLevel = BotLevel.MEDIO), RuleSet.CLASSICA).difficulty shouldBe Difficulty.MEDIO
        OnlineTableDriver.configOf(base.copy(robotLevel = BotLevel.DIFICIL), RuleSet.CLASSICA).difficulty shouldBe Difficulty.DIFICIL
        OnlineTableDriver.configOf(base, RuleSet.CLASSICA).mode shouldBe GameMode.INDIVIDUAL
    }

    @Test
    fun `3_6 e 3_5 a vista online leva o palpite e os 3 vermelhos da vez para a tela`() {
        val guess = DealGuess(Seat(1), Seat(0), hand = Guess(1, 23, correct = true), morto = null)
        val red = Card(Rank.THREE, Suit.HEARTS)
        val view = OnlineSeatView(
            version = 5, roundNumber = 1, stage = OnlineStage.PLAYING, totals = listOf(0, 0), mode = GameMode.INDIVIDUAL,
            seat = Seat(0), side = Side(0), currentSeat = Seat(0), firstSeat = Seat(0), phase = Phase.DEAL_GUESS_MORTO,
            hand = emptyList(), handSizes = listOf(11, 11), discardPile = emptyList(), stockSize = 50,
            mortoStatus = listOf(MortoStatus.Available, MortoStatus.Available), mortoSizes = listOf(11, 11),
            redThrees = listOf(listOf(red), emptyList()), tables = listOf(SideTable(), SideTable()), turnsBegun = 0,
            dealGuess = guess, turnRedThrees = listOf(listOf(red)), turnRedThreeAfter = listOf(listOf(0)),
        )
        val table = TableRules(TableMode.INDIVIDUAL, "{}", targetScore = 300)
        val welcome = Welcome(1, "ABC234", Seat(0), table, RuleSet.CLASSICA, emptyList(), 0)
        val snapshot = view.toSnapshot(OnlineTableDriver.configOf(table, RuleSet.CLASSICA), welcome)
        // §3.6 o palpite chega a PlayerView (selo e reacao das pilulas na mesa online)
        snapshot.view.dealGuess shouldBe guess
        // §3.5, §6.5 os 3 vermelhos da vez (animacao das trocas), um por assento, completando os que faltam
        snapshot.turnRedThrees shouldBe listOf(listOf(red), emptyList())
        snapshot.turnRedThreeAfter shouldBe listOf(listOf(0), emptyList())
    }
}
