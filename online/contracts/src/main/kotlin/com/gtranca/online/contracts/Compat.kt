package com.gtranca.online.contracts

/*
 * §18.8: o servidor fala com mais de uma versao do app. Tudo que muda de uma versao para outra passa por aqui, na SAIDA
 * de cada servico; o estado interno do servidor nao sabe de versoes.
 */

/** Primeira versao que conhece os oito robos (§14.5). */
const val EIGHT_ROBOTS_PROTOCOL_VERSION: Int = 5

/** Os quatro robos que todo app conhece (§14.5). */
val ORIGINAL_ROBOTS: List<BotProfile> = listOf(BotProfile.JOVEM, BotProfile.SOBRIO, BotProfile.ALTERNATIVO, BotProfile.ATLETA)

/** Este robo existe no app que fala a versao [version]? */
fun BotProfile.knownBy(version: Int): Boolean = version >= EIGHT_ROBOTS_PROTOCOL_VERSION || this in ORIGINAL_ROBOTS

/**
 * Os robos de uma mesa, assento a assento (`null` = nao e robo), so com os que a versao [version] conhece. Cada
 * desconhecido vira um original que nao esta na mesa; a troca so depende da propria lista, entao a mesma mesa sai sempre
 * igual (no lobby e na partida). Mesa tem no maximo 4 lugares, logo nunca repete.
 */
fun List<BotProfile?>.knownRobots(version: Int): List<BotProfile?> {
    if (all { it == null || it.knownBy(version) }) return this
    val free = ORIGINAL_ROBOTS.filter { it !in this }.iterator()
    return mapIndexed { i, p ->
        if (p == null || p.knownBy(version)) p else if (free.hasNext()) free.next() else ORIGINAL_ROBOTS[i % ORIGINAL_ROBOTS.size]
    }
}

/** A mesa do lobby como o app da versao [version] a entende. */
fun TableView.forProtocol(version: Int): TableView {
    if (version >= ONLINE_PROTOCOL_VERSION) return this
    val robots = seats.map { it.profile }.knownRobots(version)
    return copy(protocolVersion = version, seats = seats.mapIndexed { i, s -> s.copy(profile = robots[i]) })
}

fun TableListView.forProtocol(version: Int): TableListView = copy(tables = tables.map { it.forProtocol(version) })

/** A mensagem da partida como o app da versao [version] a entende; [robotName] da o nome do robo que aparece no lugar. */
fun ServerMessage.forProtocol(version: Int, robotName: (BotProfile) -> String): ServerMessage = when {
    version >= ONLINE_PROTOCOL_VERSION -> this
    this is Welcome -> copy(protocolVersion = version, seats = seats.withKnownRobots(version, robotName))
    this is SeatsChanged -> copy(seats = seats.withKnownRobots(version, robotName))
    else -> this
}

private fun List<SeatInfo>.withKnownRobots(version: Int, robotName: (BotProfile) -> String): List<SeatInfo> {
    val robots = map { it.profile }.knownRobots(version)
    return mapIndexed { i, s ->
        val robot = robots[i]
        if (robot == null || robot == s.profile) s else s.copy(profile = robot, name = robotName(robot))
    }
}
