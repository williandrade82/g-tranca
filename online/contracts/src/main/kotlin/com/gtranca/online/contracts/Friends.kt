package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/**
 * Codigo de amigo (§18.9): mesmo alfabeto e tamanho do id da mesa ([TableId]), mas identifica uma CONTA por
 * e-mail, nunca uma mesa. So existe reaproveitando [TableId] para nao duplicar o alfabeto/tamanho em dois lugares.
 */
object FriendCode {
    const val LENGTH = TableId.LENGTH
    const val ALPHABET = TableId.ALPHABET

    /** Forma canonica (maiusculas, sem espacos nas pontas) ou null se invalido. */
    fun normalize(input: String): String? = TableId.normalize(input)
}

/** GET /api/lobby/friends/code (§18.9, telas-app 6f): o codigo da PROPRIA conta, para mostrar no Perfil. */
@Serializable
data class FriendCodeView(val code: String)

/** POST /api/lobby/friends/requests (§18.9): pede amizade pelo codigo de outra conta. */
@Serializable
data class AddFriendRequest(val code: String)

/** Um pedido de amizade pendente (§18.9); [id] identifica o pedido (para aceitar/recusar). */
@Serializable
data class FriendRequestView(val id: String, val accountId: String, val name: String)

/** Um amigo ja aceito (§18.9); [online] = sessao ativa agora (lobby ou partida). */
@Serializable
data class FriendView(val accountId: String, val name: String, val photoUrl: String? = null, val online: Boolean = false)

/**
 * Convite de mesa pendente recebido (§18.9): [seat] e o lugar reservado naquela mesa especifica. Some da lista de
 * quem recebeu se a mesa deixar de existir ou o lugar for ocupado por outro antes de aceitar.
 */
@Serializable
data class TableInviteView(
    val id: String,
    val tableId: String,
    val tableName: String,
    val seat: Int,
    val fromAccountId: String,
    val fromName: String,
)

/** GET /api/lobby/friends (§18.9, telas-app 3.21a): tudo que a tela de Amigos mostra. */
@Serializable
data class FriendsOverview(
    val received: List<FriendRequestView> = emptyList(),
    val sent: List<FriendRequestView> = emptyList(),
    val friends: List<FriendView> = emptyList(),
    val invites: List<TableInviteView> = emptyList(),
)

/**
 * POST /api/lobby/tables/{id}/invites (§18.9): convida a conta [toAccountId] (precisa ser amiga) para o lugar
 * [seat] desta mesa, que precisa estar VAGO agora. Quem convida precisa estar sentado na mesma mesa.
 */
@Serializable
data class TableInviteRequest(val seat: Int, val toAccountId: String)
