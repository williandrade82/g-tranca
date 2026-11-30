package com.gtranca.game

import com.gtranca.data.MatchRecord
import com.gtranca.data.XpDecision
import com.gtranca.data.XpParticipant
import com.gtranca.engine.model.Seat

/**
 * Monta o resumo do Jogo (`docs/plano-xp.md`, extensão "histórico jogada a jogada dos últimos Jogos") ao fim dele
 * (§13, `Stage.GAME_OVER`): participantes (robô: nome, dificuldade e o personagem sorteado [XpParticipant.profileCode];
 * humano: o nível de XP dele no início do Jogo, [humanLevelAtStart]), pontuação final de cada lado, as Partidas já
 * pontuadas (§12, dá o nº de Partidas e quem bateu em cada uma) e as [decisions] avaliáveis do humano já capturadas
 * por [GameController.xpDecisions].
 *
 * Função pura (sem Android, testável na JVM): só os campos primitivos/serializáveis de [snapshot] (o mesmo que a
 * tela ao vivo usa para montar `MatchInfoDialog`) entram no [MatchRecord] — o `GameSnapshot` em si não é
 * serializável e nunca é persistido.
 *
 * @param gameId identificador do Jogo (`MatchRecord.matchId`; o mesmo das estatísticas e do jogo salvo).
 * @param snapshot estado do jogo ao terminar (`GameController.state.value` na hora do `GAME_OVER`).
 * @param config configuração realmente jogada (modo e dificuldade de todos os robôs, §14).
 * @param personas identidade de cada assento (nome; robô também tem [Persona.character]).
 * @param humanSeat assento do humano (sempre `Seat(0)` no jogo offline contra robôs; na mesa multijogador local,
 *   Fase 4, o assento deste aparelho, `GameSnapshot.viewerSeat`, que pode ser qualquer um).
 * @param decisions decisões avaliáveis do humano nesta Jogo, na ordem em que aconteceram.
 * @param humanLevelAtStart nível (Médio) de XP do humano ao começar este Jogo
 *   (`XpRepository`/`GamePersistence.currentXpLevel`, lido uma vez antes de qualquer decisão deste Jogo poder
 *   alterá-lo); `null` sem XP ainda.
 * @param humanStarsAtStart o mesmo instantâneo, já em estrelas (`GamePersistence.currentXpStars`, Extensão 8).
 * @param humanBoosters boosters do humano confirmados para o Jogo todo (§17.3/§17.4, já filtrados pela permissão
 *   da mesa, §17.9); decide se a tela desenha as marcas de [XpDecision.greenLed]/[XpDecision.yellowLed]
 *   (`docs/plano-xp.md`, Extensão 3).
 * @param now instante do fim do Jogo (`MatchRecord.playedAt`); injetável nos testes.
 */
fun buildMatchRecord(
    gameId: String,
    snapshot: GameSnapshot,
    config: GameConfig,
    personas: List<Persona>,
    humanSeat: Seat,
    decisions: List<XpDecision>,
    humanLevelAtStart: Double? = null,
    humanStarsAtStart: Int? = null,
    humanBoosters: List<String> = emptyList(),
    now: () -> Long = { System.currentTimeMillis() },
): MatchRecord {
    val mode = config.mode
    val participants = mode.seats.map { seat ->
        val isHuman = seat == humanSeat
        // Fase 4 (mesa multijogador local): um assento que não é o deste aparelho nem tem personagem de robô
        // sorteado é outro jogador humano real (sem XP compartilhada entre aparelhos) — nunca no jogo offline,
        // onde todo assento sem humano sempre tem `Persona.character` (robô sorteado pela semente do jogo).
        val isRobot = !isHuman && personas.getOrNull(seat.index)?.character != null
        XpParticipant(
            seatIndex = seat.index,
            sideIndex = mode.sideOf(seat).index,
            name = personas.getOrNull(seat.index)?.fullName.orEmpty(),
            isHuman = isHuman,
            // §14 todos os jogadores virtuais (parceiro e adversários) usam a mesma dificuldade escolhida.
            difficultyId = if (isRobot) config.difficulty.id else null,
            humanLevel = if (isHuman) humanLevelAtStart else null,
            humanStars = if (isHuman) humanStarsAtStart else null,
            profileCode = if (isRobot) personas.getOrNull(seat.index)?.character?.profile?.code else null,
            boosters = if (isHuman) humanBoosters else emptyList(),
            isRobot = isRobot,
        )
    }
    return MatchRecord(
        matchId = gameId,
        playedAt = now(),
        mode = mode,
        participants = participants,
        finalScores = snapshot.totals,
        rounds = snapshot.history,
        decisions = decisions,
    )
}
