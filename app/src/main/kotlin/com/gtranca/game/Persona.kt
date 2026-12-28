package com.gtranca.game

import com.gtranca.ai.Difficulty
import com.gtranca.ai.PlayStyle
import com.gtranca.engine.model.GameMode

/**
 * §14.5 os 8 perfis de robô dos jogadores virtuais (na ordem da lista de robôs, alternando os masculinos e as femininas); [botName] é o nome único e fixo do robô (o mesmo em qualquer nível),
 * [style] o estilo de jogo do perfil (preferências sobre o nível). [firstNames] é o conjunto de nomes que o sorteio
 * antigo usava; fica guardado, com os sobrenomes de [PersonaGenerator.surnames], para os jogadores online futuros.
 */
enum class BotProfile(val code: String, val style: PlayStyle, val botName: String, val firstNames: List<String>) {
    JOVEM("jovem", PlayStyle.SAGAZ, "Bolt", listOf("Davi", "Enzo", "Théo", "Lucas", "Gabriel", "Miguel", "Caio", "Vitor", "Heitor", "Nicolas")),
    CIENTISTA("cientista", PlayStyle.DEFENSIVO, "Pixel", listOf("Marina", "Clara", "Beatriz", "Laura", "Alice", "Sofia", "Helena", "Luísa", "Cecília", "Manuela")),
    SOBRIO("sobrio", PlayStyle.SOBRIO, "Domino", listOf("Henrique", "Eduardo", "Augusto", "Fernando", "Roberto", "Ricardo", "Antônio", "Marcos", "Alberto", "Sérgio")),
    COLECIONADORA("colecionadora", PlayStyle.PERFECCIONISTA, "Dama", listOf("Teresa", "Regina", "Vera", "Lúcia", "Márcia", "Sônia", "Célia", "Rosana", "Eliane", "Marta")),
    ALTERNATIVO("alternativo", PlayStyle.OUSADO, "Zen", listOf("Ariel", "Caetano", "Dandara", "Jaci", "Íris", "Raul", "Naiara", "Gil", "Lia", "Ravi")),
    MISTERIOSA("misteriosa", PlayStyle.DISSIMULADO, "Luna", listOf("Yara", "Aurora", "Flora", "Jade", "Stella", "Celeste", "Selena", "Ísis", "Pérola", "Maya")),
    ATLETA("atleta", PlayStyle.AGRESSIVO, "Turbo", listOf("Marcelo", "Rodrigo", "Thiago", "Leandro", "Maurício", "Alexandre", "Diego", "Fábio", "Rogério", "Wagner")),
    ROQUEIRA("roqueira", PlayStyle.VELOCISTA, "Faísca", listOf("Rita", "Bárbara", "Carla", "Débora", "Janaína", "Paula", "Renata", "Vanessa", "Viviane", "Tatiana")),
}

/** §14.5 nível do personagem, ligado à dificuldade escolhida; [stars] é a insígnia (1 a 3 estrelas). */
enum class BotLevel(val code: String, val stars: Int, val difficulty: Difficulty) {
    INICIANTE("iniciante", 1, Difficulty.FACIL),
    MADURO("maduro", 2, Difficulty.MEDIO),
    SENIOR("senior", 3, Difficulty.DIFICIL),
    ;

    companion object {
        fun of(difficulty: Difficulty): BotLevel = entries.first { it.difficulty == difficulty }
    }
}

/** §14.5 personagem de um jogador virtual: perfil de robô e nível (24 combinações, cada uma com as suas imagens). */
data class BotCharacter(val profile: BotProfile, val level: BotLevel)

/**
 * Identidade exibida de um jogador (§14.1, §14.5): nome e avatar. Jogador virtual: [character] (imagem do personagem).
 * Jogador humano ([character] nulo): [photo] pessoal ou medalhão com a inicial e a [color] da paleta.
 * [lastName] vazio = só o nome (perfil digitado pelo jogador).
 */
data class Persona(
    val firstName: String,
    val lastName: String = "",
    val character: BotCharacter? = null,
    /** Humano sem foto: índice da cor do medalhão (0 until [COLORS]). */
    val color: Int = 0,
    /** §14.1 foto pessoal do jogador (caminho do arquivo no aparelho); `null` = vale o medalhão. */
    val photo: String? = null,
    /** §16.2 foto de outro jogador da mesa multijogador (JPEG pequeno, só em memória); `null` = vale [photo] ou o medalhão. */
    val photoBytes: ByteArray? = null,
) {
    init {
        require(color in 0 until COLORS) { "Cor do medalhão inválida: $color" }
    }

    /** "Davi Silva". */
    val fullName: String get() = if (lastName.isEmpty()) firstName else "$firstName $lastName"

    /** "Davi S." (cabe na pílula da mesa). */
    val shortName: String get() = if (lastName.isEmpty()) firstName else "$firstName ${lastName.first()}."

    /** Letra do medalhão do jogador. */
    val initial: String get() = firstName.firstOrNull()?.uppercase() ?: "?"

    /** Mesmo personagem em outro nível (mesas dos jogadores virtuais, §14.4). */
    fun withLevel(level: BotLevel): Persona = copy(character = character?.copy(level = level))

    /**
     * §14.5 nome na comunicação do jogo: sempre só o nome completo, sem a posição em relação ao jogador (em qualquer modo).
     */
    @Suppress("UNUSED_PARAMETER")
    fun callName(mode: GameMode, role: SeatRole): String = fullName

    companion object {
        /** Cores disponíveis para o medalhão do jogador. */
        const val COLORS = 8
    }
}
