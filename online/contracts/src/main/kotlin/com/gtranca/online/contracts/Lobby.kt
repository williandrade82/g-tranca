package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/** Cabecalho HTTP com a versao do protocolo (§18.8). */
const val PROTOCOL_HEADER = "X-Protocol-Version"

/** Limites de validacao compartilhados por app e servidor. */
object LobbyLimits {
    const val MAX_NAME = 24
    const val MAX_RULES_JSON = 8_000
    const val MAX_TARGET_SCORE = 100_000
    const val MAX_BET = 1_000_000
    const val MAX_BODY_BYTES = 32 * 1024

    /** Foto do jogador em Base64. O app manda um JPEG de ate 240 px, que fica bem abaixo disto ate com muito detalhe (§18.2). */
    const val MAX_PHOTO_BASE64 = 64 * 1024

    /** So o envio da foto aceita mais que [MAX_BODY_BYTES]. */
    const val MAX_PHOTO_BODY_BYTES = MAX_PHOTO_BASE64 + 1024
}

/** Modo da mesa (§14.4): individual = 2 lugares, duplas = 4. */
@Serializable
enum class TableMode(val seats: Int) { INDIVIDUAL(2), DUPLAS(4) }

/** Tempo de jogada (§18.4). */
@Serializable
enum class TempoDeJogada { INDETERMINADO, UM_MINUTO, CINCO_MINUTOS, QUINZE_MINUTOS }

/** Punicao de abandono (§18.4). */
@Serializable
enum class Punicao { SEM_PUNICAO, PERDE_APOSTA }

/** Visibilidade (§18.2): so PRIVADA e aceita nesta versao. */
@Serializable
enum class Visibilidade { PRIVADA, PUBLICA }

@Serializable
enum class TableState { ABERTA, EM_JOGO, ENCERRADA }

@Serializable
enum class SeatKind { VAGO, HUMANO, ROBO }

/** Convidado anonimo: id e token opaco (o token so aparece nesta resposta). */
@Serializable
data class GuestIdentity(val id: String, val name: String, val token: String)

@Serializable
data class CreateGuestRequest(val name: String)

/**
 * Regras e criterios da mesa (§18.2, §18.4); imutaveis depois de iniciar.
 * [rulesJson] e opaco: o lobby so limita o tamanho; o game-service valida com o motor.
 */
@Serializable
data class TableRules(
    val mode: TableMode,
    val rulesJson: String,
    val targetScore: Int = 3000,
    val bet: Int = 0,
    val skillBoostersAllowed: Boolean = true,
    val tempoDeJogada: TempoDeJogada = TempoDeJogada.INDETERMINADO,
    val punicao: Punicao = Punicao.SEM_PUNICAO,
    val visibilidade: Visibilidade = Visibilidade.PRIVADA,
    /** Nivel dos robos da mesa (§14.4, §14.5): Facil = Iniciante, Medio = Maduro, Dificil = Senior. */
    val robotLevel: BotLevel = BotLevel.FACIL,
)

@Serializable
data class SeatView(
    val index: Int,
    val kind: SeatKind,
    val guestId: String? = null,
    val name: String? = null,
    /**
     * Foto do humano (§18.2): caminho para baixa-la (`/api/lobby/guests/{id}/photo?v=N`); muda quando a foto muda, entao
     * serve de chave de cache. `null` = sem foto.
     */
    val photoUrl: String? = null,
    /** Robo: personagem e nivel (§14.5), conhecidos depois do inicio; antes, so o nivel da mesa. */
    val profile: BotProfile? = null,
    val level: BotLevel? = null,
)

/**
 * Uma mesa (§18.2). [hostId]/[hostName] vazios = mesa sem anfitriao (vazia, ou ninguem conectado pode assumir).
 * Assentos de duplas (§16.2): 0 e 2 = Dupla 1, 1 e 3 = Dupla 2.
 */
@Serializable
data class TableView(
    val id: String,
    val hostId: String,
    val hostName: String,
    val state: TableState,
    val rules: TableRules,
    val seats: List<SeatView>,
    val protocolVersion: Int = ONLINE_PROTOCOL_VERSION,
    /** Nome amigável sorteado pelo servidor (§18.2), o que o jogador vê; vazio em mesas antigas. */
    val name: String = "",
)

/** §18.2 (09/12/2026): o jogador cria a própria mesa com as próprias [TableRules]; valida contra [LobbyLimits]. */
@Serializable
data class CreateTableRequest(val rules: TableRules)

/** GET /api/lobby/tables (§18.2): jogadores online no servidor e todas as mesas (abertas primeiro, depois em jogo). */
@Serializable
data class TableListView(
    val onlinePlayers: Int,
    val tables: List<TableView>,
)

/** A foto do jogador (§18.2): JPEG pequeno em Base64; `null` tira a foto. */
@Serializable
data class GuestPhoto(val photoBase64: String? = null)

/** Entregar a mesa (§18.2, §16.10): o anfitriao passa o cargo ao humano deste assento. */
@Serializable
data class PassHostRequest(val seat: Int)

/** Trocar dois lugares antes do jogo (§18.2, telas-app 3.23): so o anfitriao; humano, robo ou VAGO. */
@Serializable
data class SwapSeatsRequest(val from: Int, val to: Int)

/**
 * Colocar um robo ESPECIFICO, ainda nao sentado, num lugar VAGO (§18.2, telas-app 3.23, pedido 20/12/2026): ao
 * contrario do sorteio cego ("Sortear robos"), o anfitriao escolhe o personagem — como a Lista de robos da
 * Selecao local (3.3) — mantendo o sorteio para quem nao se importa e permitindo trocar um robo ja sorteado por
 * outro que nao veio nele.
 */
@Serializable
data class PlaceRobotRequest(val seat: Int, val profile: BotProfile)

/** [seat] opcional: sem ele, ocupa o primeiro lugar vago. */
@Serializable
data class JoinRequest(val seat: Int? = null)

@Serializable
enum class ErrorCode {
    MESA_INEXISTENTE,
    MESA_CHEIA,
    MESA_JA_INICIADA,
    VERSAO_INCOMPATIVEL,
    SEM_PERMISSAO,
    NAO_AUTENTICADO,
    /** §18.2: saldo menor que a aposta da mesa ao sentar. */
    SALDO_INSUFICIENTE,
    LUGARES_VAGOS,
    LUGAR_INVALIDO,
    REQUISICAO_INVALIDA,
    CORPO_GRANDE_DEMAIS,
    LIMITE_DE_TAXA,

    /** A partida nao pode ser criada/alcancada agora (game-service fora do ar ou recusou). A mesa segue ABERTA. */
    PARTIDA_INDISPONIVEL,
    MENSAGEM_INVALIDA,

    /** O assento foi assumido por um robo (desistencia): nao ha como voltar a ele. */
    ASSENTO_ABANDONADO,

    /** Pedido sem assinatura valida do aplicativo (§18.2 "So o aplicativo oficial"). */
    APP_NAO_RECONHECIDO,

    /** Login Google desligado ou sem acesso ao Google/economia agora (so na rota de login, plano 2.6). */
    LOGIN_INDISPONIVEL,

    /** §18.1: e-mail ja cadastrado (cadastro por e-mail e senha). */
    EMAIL_JA_CADASTRADO,

    /** §18.1: muitas tentativas erradas de login com o mesmo e-mail; aguarde antes de tentar de novo. */
    LOGIN_BLOQUEADO,

    /**
     * §18.7: a conta foi bloqueada pelo console de gerenciamento (não loga de novo, não entra em mesa nova; não
     * ejeta de uma partida em andamento). Nunca confundir com [LOGIN_BLOQUEADO] (força bruta, temporário, por
     * tentativas erradas) nem com [SEM_PERMISSAO] (ação que exige ser outra pessoa, não uma conta banida).
     *
     * ATENÇÃO (quem for consumir este valor em `app/src/main/kotlin/com/gtranca/ui/online/OnlineProblem.kt`): o
     * `when (code)` de `toProblem()` ali é EXHAUSTIVO sobre este enum, sem `else`; qualquer valor novo quebra a
     * compilação do app até ganhar um `ErrorCode.CONTA_BLOQUEADA -> OnlineProblem.<algo novo>` ali. Fora do
     * mandato deste agente (`online-backend-dev`) mudar arquivos de `app/`; ver relatório da etapa.
     */
    CONTA_BLOQUEADA,

    /**
     * §18.7: servidor (ou outro serviço que ele depende) indisponível agora, por um motivo genérico que não é
     * versão (ver [VERSAO_INCOMPATIVEL]) nem autenticação (ver [NAO_AUTENTICADO]/[LOGIN_INDISPONIVEL]). Antes
     * desta etapa, o admin-api tinha que reaproveitar [PARTIDA_INDISPONIVEL] (do domínio do lobby/jogo) para os
     * próprios 503 por falta de opção; este valor é o certo para isso a partir de agora.
     *
     * Mesmo aviso de [CONTA_BLOQUEADA]: valor novo no enum, quebra o `when` exaustivo de `OnlineProblem.kt` no
     * app até ganhar um braço lá.
     */
    SERVICO_INDISPONIVEL,

    /** §18.8: o robo escolhido nao existe no app de alguem sentado na mesa. So chega a quem conhece os robos novos. */
    ROBO_INDISPONIVEL,

    /** §18.1: codigo do e-mail errado, vencido, ja usado ou com as tentativas gastas (sem dizer qual). */
    CODIGO_INVALIDO,

    /** §18.1 "Trocar a senha": a senha atual nao confere (a sessao continua aberta). */
    SENHA_INCORRETA,

    /** §18.9: pedido de amizade para quem a propria conta bloqueou. */
    JOGADOR_BLOQUEADO,
}

@Serializable
data class ApiError(val code: ErrorCode, val message: String)
