package com.gtranca.game

import com.gtranca.ai.Difficulty
import com.gtranca.engine.PublicEvent
import com.gtranca.data.GameData
import com.gtranca.data.GameResult
import com.gtranca.data.MatchRecord
import com.gtranca.data.SavedConfig
import com.gtranca.data.SavedEvent
import com.gtranca.data.SavedGame
import com.gtranca.data.SavedGameStore
import com.gtranca.data.WalletRepository
import com.gtranca.engine.Coins
import com.gtranca.data.SettingsRepository
import com.gtranca.data.StatsRepository
import com.gtranca.data.XpRepository
import com.gtranca.engine.model.Seat
import kotlinx.coroutines.flow.first

/** Conversões entre os tipos do jogo e os DTOs do `:data` (que não depende do `:ai`). */
fun PublicEvent.toSaved(): SavedEvent = SavedEvent(seat.index, action, takenFromDiscard, takenTop)

fun SavedEvent.toPublic(): PublicEvent = PublicEvent(Seat(seat), action, takenFromDiscard, takenTop)

fun GameConfig.toSaved(): SavedConfig = SavedConfig(mode, difficulty.id, targetScore, stake, skillBoosters)

fun SavedConfig.toConfig(): GameConfig = GameConfig(mode, Difficulty.fromId(difficultyId), targetScore, stake = stake, skillBoosters = skillBoosters)

fun SavedGame.toRestored(): RestoredGame = RestoredGame(match, events.map { it.toPublic() }, botRandomCalls, playerName, tableBoosters)

fun savedGameOf(gameId: String, config: GameConfig, gameSeed: Long, snapshot: SaveSnapshot, playerName: String? = null, robots: Map<Int, String> = emptyMap(), tableBoosters: com.gtranca.engine.TableBoosters = com.gtranca.engine.TableBoosters()): SavedGame = SavedGame(
    gameId = gameId,
    config = config.toSaved(),
    gameSeed = gameSeed,
    match = snapshot.match,
    events = snapshot.events.map { it.toSaved() },
    botRandomCalls = snapshot.botRandomCalls,
    playerName = playerName,
    robots = robots,
    tableBoosters = tableBoosters,
)

/** O que o jogo em andamento grava. Interface para os testes. */
interface GamePersistence {
    /** Grava (substitui) o jogo salvo. */
    suspend fun save(game: SavedGame)

    /**
     * Fim do jogo (§13, §13.1): apaga o jogo salvo e depois registra a estatística (uma vez por [gameId]). Nessa
     * ordem, repetir (ex.: o processo morreu no meio e o jogo foi retomado) nunca conta o jogo duas vezes.
     */
    suspend fun finish(gameId: String, config: SavedConfig, result: GameResult)

    /** Ordem da mão preferida. */
    suspend fun saveHandSort(id: String)

    /** §14.6 debita da carteira a aposta de um jogo que começa; devolve se debitou (sem carteira: sempre). */
    suspend fun debitStake(stake: Int): Boolean = true

    /** §16.7, §16.12 o jogo virou online: apaga o jogo salvo (sem estatística; o jogo segue na mesa). */
    suspend fun discard() = Unit

    /** XP de desempenho (`docs/plano-xp.md`), independente de vencer ou perder: grava o Jogo [record] (resumo +
     * decisões do humano). Desde a Fase 4 (30/11/2026) também chamado pela mesa multijogador local, uma vez por
     * aparelho; nunca pela mesa online (Fase 5, fora de escopo). Sem XP (ex. testes), não faz nada. */
    suspend fun recordXp(record: MatchRecord) = Unit

    /** XP de desempenho (`docs/plano-xp.md`, Extensão 2): nível acumulado do Médio agora, para gravar como "nível
     * no início do Jogo" de quem está começando um Jogo novo. `null` sem XP ainda (ou sem XP configurado, ex.
     * testes). Extensão 8: é sempre o nível do Médio (`XpState.mediumLevel`), não o combinado em estrelas. */
    suspend fun currentXpLevel(): Double? = null

    /** XP de desempenho (Extensão 8, `docs/plano-xp.md`): nível em estrelas agora (`XpState.stars`), para gravar
     * como "nível no início do Jogo" de quem está começando um Jogo novo. `null` sem XP ainda. */
    suspend fun currentXpStars(): Int? = null

    /** XP de desempenho (Extensão 7, `docs/plano-xp.md`): corrige a nota do Difícil de uma decisão já gravada,
     * quando a avaliação em segundo plano termina depois do Jogo ter sido salvo. Sem XP (fora do escopo desta
     * fase), não faz nada. */
    suspend fun patchHardQuality(matchId: String, decisionIndex: Int, hardQuality: Double) = Unit
}

/** Persistência real, no `:data`. */
class DataGamePersistence(
    private val savedGames: SavedGameStore,
    private val stats: StatsRepository,
    private val settings: SettingsRepository,
    private val wallet: WalletRepository? = null,
    private val xp: XpRepository? = null,
) : GamePersistence {
    constructor(data: GameData) : this(data.savedGames, data.stats, data.settings, data.wallet, data.xp)

    override suspend fun save(game: SavedGame) = savedGames.save(game)

    override suspend fun finish(gameId: String, config: SavedConfig, result: GameResult) {
        savedGames.clear()
        // §14.6 quem vence recebe o prêmio (todos apostam o mesmo valor); derrota e desistência perdem a aposta.
        val payout = if (result == GameResult.WIN && config.stake > 0) Coins.humanPayout(config.mode.seatCount, config.stake, won = true) else 0
        stats.recordBet(gameId, config.mode, config.difficultyId, result, stake = config.stake, payout = payout)
    }

    override suspend fun debitStake(stake: Int): Boolean = wallet?.debit(stake) ?: true

    override suspend fun discard() = savedGames.clear()

    override suspend fun saveHandSort(id: String) = settings.setHandSort(id)

    override suspend fun recordXp(record: MatchRecord) {
        xp?.recordMatch(record)
    }

    override suspend fun currentXpLevel(): Double? = xp?.state?.first()?.mediumLevel

    override suspend fun currentXpStars(): Int? = xp?.state?.first()?.stars

    override suspend fun patchHardQuality(matchId: String, decisionIndex: Int, hardQuality: Double) {
        xp?.patchHardQuality(matchId, decisionIndex, hardQuality)
    }
}
