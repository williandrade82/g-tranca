package com.gtranca.ui.online

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.zIndex
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Seat
import com.gtranca.game.Persona
import com.gtranca.game.SeatRole
import com.gtranca.ui.selection.PersonaStandee
import com.gtranca.ui.selection.RobotPhoto
import com.gtranca.ui.selection.RobotStandee
import com.gtranca.ui.selection.SealedAvatar
import com.gtranca.ui.selection.VacantAvatar
import com.gtranca.R
import com.gtranca.data.OnlineDefaults
import com.gtranca.game.BotCharacter
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.Punicao
import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.SeatView
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableState
import com.gtranca.online.contracts.TableView
import com.gtranca.online.contracts.TempoDeJogada
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.FitText
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GMessage
import com.gtranca.ui.theme.GPanel
import com.gtranca.ui.theme.GSubPanel
import com.gtranca.ui.theme.MessageIllustration
import com.gtranca.ui.theme.MessageTone
import com.gtranca.ui.theme.Spacing

@StringRes
fun OnlineProblem.textRes(): Int = when (this) {
    OnlineProblem.NETWORK -> R.string.online_problem_network
    OnlineProblem.UPDATE_APP -> R.string.online_problem_update_app
    OnlineProblem.MAINTENANCE -> R.string.online_problem_maintenance
    OnlineProblem.UNAUTHENTICATED -> R.string.online_problem_unauthenticated
    OnlineProblem.TABLE_NOT_FOUND -> R.string.online_problem_table_not_found
    OnlineProblem.TABLE_FULL -> R.string.online_problem_table_full
    OnlineProblem.SEAT_TAKEN -> R.string.online_problem_seat_taken
    OnlineProblem.ALREADY_STARTED -> R.string.online_problem_already_started
    OnlineProblem.NOT_HOST -> R.string.online_problem_not_host
    OnlineProblem.EMPTY_SEATS -> R.string.online_problem_empty_seats
    OnlineProblem.INVALID_SEAT -> R.string.online_problem_invalid_seat
    OnlineProblem.ROBOT_UNAVAILABLE -> R.string.online_problem_robot_unavailable
    OnlineProblem.INVALID_REQUEST -> R.string.online_problem_invalid_request
    OnlineProblem.RATE_LIMIT -> R.string.online_problem_rate_limit
    OnlineProblem.GAME_UNAVAILABLE -> R.string.online_problem_game_unavailable
    OnlineProblem.INSUFFICIENT_BALANCE -> R.string.online_problem_insufficient_balance
    OnlineProblem.APP_NOT_RECOGNIZED -> R.string.online_problem_app_not_recognized
    OnlineProblem.INVALID_ID -> R.string.online_problem_invalid_id
    OnlineProblem.INVALID_TARGET -> R.string.online_problem_invalid_target
    OnlineProblem.EMAIL_ALREADY_REGISTERED -> R.string.online_problem_email_already_registered
    OnlineProblem.LOGIN_LOCKED -> R.string.online_problem_login_locked
    OnlineProblem.ACCOUNT_BLOCKED -> R.string.online_problem_account_blocked
    OnlineProblem.WALLET_NOT_YOURS -> R.string.online_problem_wallet_not_yours
    OnlineProblem.SHOP_INVALID_REQUEST -> R.string.online_problem_shop_invalid
    OnlineProblem.PLAYER_BLOCKED -> R.string.online_problem_player_blocked
    OnlineProblem.REPORT_NOT_MET -> R.string.report_problem_not_met
    OnlineProblem.REPORT_TOO_MANY -> R.string.report_problem_too_many
    OnlineProblem.UNEXPECTED -> R.string.online_problem_unexpected
}

@Composable
internal fun ProblemText(problem: OnlineProblem, tag: String, modifier: Modifier = Modifier) {
    Text(
        stringResource(problem.textRes()),
        modifier.fillMaxWidth().testTag(tag),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Bold,
        color = GColors.Ruby,
        textAlign = TextAlign.Center,
    )
}

// ---------- 3.21 Jogar online ----------

/** Porta do online (docs/telas.md 3.21): jogadores online e a lista de mesas do servidor (§18.2). */
@Composable
fun OnlineHomeScreen(
    viewModel: OnlineHomeViewModel,
    /** O próprio jogador (nome e foto do Perfil), para o lugar dele na mesa. */
    self: Persona,
    onJoined: (String) -> Unit,
    onProfile: () -> Unit,
    onBack: () -> Unit,
    /** Abre 3.22 (§18.1): "Entrar / Criar conta" para o convidado, "Minha conta" para quem já entrou. */
    onLogin: () -> Unit = {},
    /** Abre **Excluir minha conta** em 3.22 (§18.1); só com conta, o convidado vai ao site. */
    onDeleteAccount: () -> Unit = {},
    /** Abre *Amigos* (3.21a, §18.9); só aparece com conta por e-mail. */
    onFriends: () -> Unit = {},
    /** Abre *Criar mesa* (3.21d, §18.2, 09/12/2026), acima da lista. */
    onCreateTable: () -> Unit = {},
    /** Abre *Meus jogos online* (3.21e, §18.10); só aparece com conta. */
    onHistory: () -> Unit = {},
    /** Abre *Missões* (3.21g, §18.12); só aparece com conta. */
    onMissions: () -> Unit = {},
    /** Aviso de volta de uma sala (mesa encerrada, removido...). */
    notice: OnlineRoomEnd? = null,
    /** §18.13: o convite para ativar os avisos no celular (3.21h); só aparece com conta. */
    notices: @Composable () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    LaunchedEffect(state.joinedId) {
        state.joinedId?.let {
            viewModel.onJoinedHandled()
            onJoined(it)
        }
    }
    TableFrame(
        stringResource(R.string.online_title),
        "online-home",
        bottom = { BottomButton(stringResource(R.string.back), "online-back", GButtonKind.Secondary, onClick = onBack) },
        online = true,
    ) {
        notice?.let { GSubPanel { Text(stringResource(it.textRes()), Modifier.testTag("online-notice"), style = MaterialTheme.typography.bodyLarge, color = GColors.Champagne) } }
        if (state.showGuestHint) {
            GMessage(
                modifier = Modifier.testTag("online-guest-hint"),
                title = stringResource(R.string.online_guest_warning),
                text = stringResource(R.string.online_guest_hint_text),
                illustration = MessageIllustration.Info,
                tone = MessageTone.Info,
                confirmText = stringResource(R.string.online_account_signup_button),
                confirmTag = "online-guest-hint-signup",
                onConfirm = {
                    viewModel.onGuestHintSeen()
                    onLogin()
                },
                dismissText = stringResource(R.string.mp_access_not_now),
                dismissTag = "online-guest-hint-later",
                onDismissRequest = viewModel::onGuestHintSeen,
            )
        }
        when (state.status) {
            OnlineHomeStatus.LOADING -> Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GColors.Gold, modifier = Modifier.testTag("online-loading"))
            }
            OnlineHomeStatus.NO_SERVER -> GPanel(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.online_no_server), Modifier.testTag("online-no-server"), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                GButton(onProfile, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("online-go-profile")) {
                    Text(stringResource(R.string.online_go_profile), style = MaterialTheme.typography.titleMedium)
                }
            }
            OnlineHomeStatus.ERROR -> GPanel(Modifier.fillMaxWidth()) {
                ProblemText(state.problem ?: OnlineProblem.UNEXPECTED, "online-error")
                GButton(viewModel::retry, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("online-retry")) {
                    Text(stringResource(R.string.online_retry), style = MaterialTheme.typography.titleMedium)
                }
                GButton(onProfile, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-go-profile"), kind = GButtonKind.Secondary) {
                    Text(stringResource(R.string.online_go_profile))
                }
            }
            OnlineHomeStatus.READY -> {
                // §18.1: enquanto a conta é só o convidado deste aparelho, o botão para entrar ou criar conta (3.22)
                // aparece acima do nome; a conta tem id com o prefixo E_ (e-mail) ou G_ (Google, backlog).
                if (!AccountLimits.isAccountId(state.myId)) {
                    GButton(onLogin, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-login"), kind = GButtonKind.Secondary) {
                        Text(stringResource(R.string.online_login_button), style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    // §18.9 (fase 4): só conta por e-mail tem amigos; selo com os pedidos recebidos pendentes.
                    GButton(onFriends, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-friends"), kind = GButtonKind.Secondary) {
                        LabelWithBadge(stringResource(R.string.online_friends), state.friendRequests, "online-friends-badge")
                    }
                    // §18.12: missões; selo com as recompensas prontas para receber.
                    GButton(onMissions, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-missions"), kind = GButtonKind.Secondary) {
                        LabelWithBadge(
                            stringResource(R.string.online_missions_title), state.missionsReady, "online-missions-badge",
                            pluralStringResource(R.plurals.online_missions_badge, state.missionsReady, state.missionsReady),
                        )
                    }
                    notices()
                }
                GPanel(Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.online_playing_as, state.name),
                        Modifier.testTag("online-guest-name"),
                        style = MaterialTheme.typography.titleMedium,
                        color = GColors.Gold,
                    )
                    // §18.14: a equipe apagou o nome ou a foto, e o Perfil ainda tem o que foi apagado.
                    if (state.conduct.nameRemoved || state.conduct.photoRemoved) {
                        Text(
                            stringResource(
                                when {
                                    !state.conduct.photoRemoved -> R.string.online_removed_name
                                    !state.conduct.nameRemoved -> R.string.online_removed_photo
                                    else -> R.string.online_removed_both
                                },
                            ),
                            Modifier.testTag("online-removed"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = GColors.Champagne,
                        )
                        GButton(onProfile, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-removed-profile"), kind = GButtonKind.Secondary) {
                            Text(stringResource(R.string.online_removed_profile), style = MaterialTheme.typography.titleSmall)
                        }
                    }
                    // §18.1: a carteira do convidado se perde com 24 h sem uso.
                    if (!state.isAccount) {
                        Text(
                            stringResource(R.string.online_guest_warning),
                            Modifier.testTag("online-guest-warning"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = GColors.Champagne,
                        )
                    }
                    Text(
                        pluralStringResource(R.plurals.online_players_count, state.onlinePlayers, state.onlinePlayers),
                        Modifier.testTag("online-players-count"),
                        style = MaterialTheme.typography.bodyLarge,
                        color = GColors.Champagne,
                    )
                    // §14.6/§18.5 saldo online e o ganho diário (um resgate por dia), sempre no topo da tela (3.21).
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                        state.balance?.let {
                            Text(
                                stringResource(R.string.coins_balance, it),
                                Modifier.testTag("online-balance"),
                                style = MaterialTheme.typography.titleMedium,
                                color = GColors.Gold,
                            )
                        }
                        if (state.canClaimDaily) {
                            GButton(
                                viewModel::onClaimDaily,
                                Modifier.heightIn(min = 48.dp).testTag("online-daily-claim"),
                                enabled = !state.claimingDaily,
                                kind = GButtonKind.Secondary,
                            ) {
                                Text(stringResource(R.string.home_daily_claim, state.dailyGain), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    if (state.isAccount) {
                        AccountLink(stringResource(R.string.online_history_title), "online-history", enabled = !state.signingOut, onClick = onHistory)
                        // §18.1: confirmar o e-mail e trocar a senha (3.22).
                        AccountLink(stringResource(R.string.online_manage_account), "online-manage-account", enabled = !state.signingOut, onClick = onLogin)
                    }
                    // Exigência do Google Play (docs/telas-app.md 3.21): a conta se exclui no app (3.22); o convidado, que não tem
                    // senha nem Google, pede pelo site, e o ID vai no e-mail de exclusão.
                    val uriHandler = LocalUriHandler.current
                    Text(
                        stringResource(R.string.online_delete_account),
                        Modifier
                            .heightIn(min = 48.dp)
                            .clickable(enabled = !state.signingOut) {
                                if (state.isAccount) onDeleteAccount() else uriHandler.openUri(OnlineDefaults.ACCOUNT_DELETION_URL)
                            }
                            .wrapContentHeight()
                            .testTag("online-delete-account"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = GColors.Champagne,
                        textDecoration = TextDecoration.Underline,
                    )
                    if (state.isAccount) SignOutLink(enabled = !state.signingOut, onSignOut = viewModel::onSignOut)
                    if (state.myId.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                stringResource(R.string.online_account_id, state.myId),
                                Modifier.testTag("online-account-id"),
                                style = MaterialTheme.typography.bodySmall,
                                color = GColors.Steel,
                            )
                        }
                    }
                }
                state.problem?.let { ProblemText(it, "online-error") }
                Text(stringResource(R.string.online_seat_tap_hint), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = GColors.Steel, textAlign = TextAlign.Center)
                state.listProblem?.let {
                    Text(stringResource(R.string.online_list_problem), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne, textAlign = TextAlign.Center)
                }
                // §18.2 (09/12/2026, docs/telas-app.md 3.21d): acima da lista, pra quem prefere escolher as próprias
                // opções em vez de entrar numa mesa padrão do servidor.
                GButton(onCreateTable, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-create"), kind = GButtonKind.Secondary) {
                    Text(stringResource(R.string.online_create), style = MaterialTheme.typography.titleMedium)
                }
                Text(stringResource(R.string.online_tables_title), style = MaterialTheme.typography.titleLarge, color = GColors.Champagne)
                val tables = state.tables
                when {
                    tables == null -> Box(Modifier.fillMaxWidth().padding(Spacing.lg), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = GColors.Gold)
                    }
                    tables.isEmpty() -> Text(stringResource(R.string.online_tables_opening), Modifier.testTag("online-tables-empty"), style = MaterialTheme.typography.bodyLarge)
                    else -> Column(Modifier.fillMaxWidth().testTag("online-tables"), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        tables.forEach { table ->
                            TableCard(table, state.myId, self, photos, joiningSeat = state.joining?.takeIf { it.first == table.id }?.second,
                                onSeatTap = { seat -> viewModel.onSeatTap(table, seat) }, onBackToRoom = { viewModel.onBackToRoom(table) })
                        }
                    }
                }
            }
        }
    }
}

/** Uma mesa da lista: id, estado, a mesa de lugares (tocar num VAGO senta ali, §18.2) e as opções fixas. */
@Composable
private fun TableCard(table: TableView, myId: String, self: Persona, photos: Map<String, ByteArray>, joiningSeat: Int?, onSeatTap: (Int) -> Unit, onBackToRoom: () -> Unit) {
    val mine = table.seats.any { it.guestId == myId }
    GPanel(Modifier.fillMaxWidth().testTag("online-table-row-${table.id}")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Column(Modifier.weight(1f)) {
                Text(table.displayName(), style = MaterialTheme.typography.titleLarge, color = GColors.Gold, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(table.id, Modifier.semantics { contentDescription = table.id.toList().joinToString(" ") }, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = GColors.Steel)
            }
            val label = when {
                table.state == TableState.EM_JOGO -> R.string.online_table_playing
                mine -> R.string.online_table_mine
                else -> R.string.online_table_open
            }
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = if (table.state == TableState.EM_JOGO) GColors.Steel else GColors.Champagne)
        }
        OnlineSeatTable(
            table, myId, self, photos,
            modifier = Modifier.fillMaxWidth(0.85f).align(Alignment.CenterHorizontally),
            tagPrefix = "online-seat-${table.id}",
            busySeat = joiningSeat,
            // Fora da mesa: tocar senta; já nela: tocar troca de lugar (§18.2).
            onSeatTap = if (table.state == TableState.ABERTA) onSeatTap else null,
        )
        if (mine) {
            GButton(onBackToRoom, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-table-enter-${table.id}")) {
                Text(stringResource(if (table.state == TableState.EM_JOGO) R.string.online_table_back_to_game else R.string.online_table_back_to_room), style = MaterialTheme.typography.titleMedium)
            }
        }
        TableSummary(table)
    }
}

/**
 * A Lista de robôs da mesa online (pedido 20/12/2026, telas-app 3.23, como `com.gtranca.ui.selection.RobotRow`
 * local 3.3): mantém o sorteio cego ("Sortear robôs"), mas deixa o anfitrião escolher um personagem específico —
 * esmaecido quando já sentado — e tocar a seguir num lugar VAGO ([OnlineRoomViewModel.onSeatTap]) para colocá-lo.
 */
@Composable
private fun OnlineRobotRow(seated: Set<BotProfile>, picked: BotProfile?, level: BotLevel, onTap: (BotProfile) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(stringResource(R.string.selection_robots), style = MaterialTheme.typography.titleSmall, color = GColors.Champagne)
        com.gtranca.ui.persona.RobotGrid {
            BotProfile.entries.forEach { profile ->
                val isSeated = profile in seated
                val character = robotCharacter(profile, level)
                val description = stringResource(if (isSeated) R.string.a11y_robot_seated else R.string.a11y_robot_available, character.profile.botName)
                Column(
                    Modifier
                        .width(72.dp)
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) { contentDescription = description }
                        .clickable { onTap(profile) }
                        .testTag("online-robot-${profile.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SealedAvatar(56.dp, null, dim = isSeated, highlighted = picked == profile) { RobotPhoto(character.profile, character.level, 56.dp) }
                    Text(character.profile.botName, style = MaterialTheme.typography.bodySmall, color = GColors.Champagne, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * A mesa de lugares online (19/11/2026, pedido do usuário: mesmo estilo da seleção de jogadores offline/nearby —
 * `com.gtranca.ui.selection.SeatTable` —, no lugar do desenho redondo de feltro anterior): a imagem de madeira
 * `home_table` com os lugares **acima** dela (em duplas, adversário esquerda / parceiro / adversário direita; no
 * individual, só o adversário) e quem olha ([myId]) sempre **embaixo**, do mesmo jeito que a mesa local. Cada lugar
 * mostra a foto/boneco inteiro (ou o robô, ou o quadrado VAGO) e o nome; [onSeatTap] (nulo = só leitura) recebe o
 * toque num lugar; [busySeat] marca o lugar pedido ao servidor.
 */
@Composable
fun OnlineSeatTable(
    table: TableView,
    myId: String,
    self: Persona,
    /** Fotos dos jogadores (§18.2), por id do convidado; sem foto, o medalhão com a inicial. */
    photos: Map<String, ByteArray>,
    modifier: Modifier = Modifier,
    tagPrefix: String = "online-seat",
    busySeat: Int? = null,
    onSeatTap: ((Int) -> Unit)? = null,
    /** Também aceita toque nos lugares ocupados (humanos, robôs e o próprio): sala do anfitrião, para trocar e remover (3.23). */
    tapsFilled: Boolean = false,
    /** Lugar escolhido pelo anfitrião para a troca (3.23): destacado com borda dourada. */
    selectedSeat: Int? = null,
) {
    val gameMode = if (table.rules.mode == TableMode.DUPLAS) GameMode.DUPLAS else GameMode.INDIVIDUAL
    val viewer = table.seats.indexOfFirst { it.guestId == myId }.takeIf { it >= 0 } ?: 0

    @Composable
    fun SeatItem(seat: SeatView, avatarSize: Dp, itemModifier: Modifier = Modifier) {
        val isMine = seat.guestId != null && seat.guestId == myId
        val isHost = seat.guestId != null && seat.guestId == table.hostId
        val highlighted = isMine || isHost
        val name = when (seat.kind) {
            SeatKind.VAGO -> stringResource(R.string.selection_seat_vacant)
            SeatKind.ROBO -> seat.profile?.let { robotCharacter(it, seat.level).profile.botName } ?: stringResource(R.string.online_seat_robot)
            SeatKind.HUMANO -> if (isMine) self.firstName else seat.name.orEmpty()
        }
        val (dupla, pos) = duplaPosition(seat.index)
        val where = stringResource(R.string.online_dupla_seat, dupla, pos)
        val tappable = onSeatTap != null && busySeat == null &&
            (seat.kind == SeatKind.VAGO || tapsFilled)
        val selected = selectedSeat == seat.index
        Column(
            itemModifier
                .widthIn(max = avatarSize + 24.dp)
                .semantics(mergeDescendants = true) { contentDescription = "$where: $name" }
                .testTag("$tagPrefix-${seat.index}")
                .then(if (selected) Modifier.border(2.dp, GColors.Gold, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).semantics { this.selected = true } else Modifier)
                .then(if (tappable) Modifier.clickable { onSeatTap?.invoke(seat.index) } else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // O nome fica acima da imagem (mesma ordem da mesa local), alinhado com ela.
            Text(name, color = GColors.Champagne, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
            when {
                busySeat == seat.index -> Box(Modifier.size(avatarSize), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = GColors.Gold, modifier = Modifier.size(avatarSize * 0.4f))
                }
                seat.kind == SeatKind.VAGO -> VacantAvatar(avatarSize, highlighted, Modifier.testTag("$tagPrefix-${seat.index}-vacant"))
                seat.kind == SeatKind.ROBO && seat.profile != null -> {
                    val c = robotCharacter(seat.profile!!, seat.level)
                    RobotStandee(c.profile, c.level, avatarSize, highlighted, Modifier.testTag("$tagPrefix-${seat.index}-filled"))
                }
                isMine -> PersonaStandee(self, avatarSize, highlighted, Modifier.testTag("$tagPrefix-${seat.index}-filled"))
                else -> PersonaStandee(
                    Persona(name.ifBlank { "?" }, color = (seat.guestId ?: name).hashCode().mod(Persona.COLORS), photoBytes = seat.guestId?.let(photos::get)),
                    avatarSize, highlighted, Modifier.testTag("$tagPrefix-${seat.index}-filled"),
                )
            }
            // Identidade que a posição sozinha não entrega (ao contrário da mesa local, o anfitrião online pode
            // estar em qualquer lugar): anfitrião e/ou "Você"; nos demais, a posição Dupla N - M (docs/telas-app.md).
            val tag = when {
                isHost && isMine -> stringResource(R.string.online_seat_host) + " · " + stringResource(R.string.online_seat_you)
                isHost -> stringResource(R.string.online_seat_host)
                isMine -> stringResource(R.string.online_seat_you)
                else -> where
            }
            Text(tag, color = if (isHost || isMine) GColors.Gold else GColors.Steel, maxLines = 1, style = MaterialTheme.typography.labelSmall)
        }
    }

    val roleOf = table.seats.indices.associateWith { SeatRole.of(gameMode, Seat(it), Seat(viewer)) }
    val partnerIndex = roleOf.entries.firstOrNull { it.value == SeatRole.PARTNER }?.key
    val leftIndex = roleOf.entries.firstOrNull { it.value == SeatRole.LEFT_OPPONENT }?.key
    val rightIndex = roleOf.entries.firstOrNull { it.value == SeatRole.RIGHT_OPPONENT }?.key
    val soleOpponentIndex = roleOf.entries.firstOrNull { it.value == SeatRole.OPPONENT }?.key
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (partnerIndex != null) {
            Box(Modifier.fillMaxWidth().zIndex(1f)) {
                leftIndex?.let { SeatItem(table.seats[it], OnlineOpponentAvatar, Modifier.align(Alignment.TopStart).offset(x = -OnlineOpponentShift, y = OnlineOpponentDrop)) }
                rightIndex?.let { SeatItem(table.seats[it], OnlineOpponentAvatar, Modifier.align(Alignment.TopEnd).offset(x = OnlineOpponentShift, y = OnlineOpponentDrop)) }
                SeatItem(table.seats[partnerIndex], OnlinePartnerAvatar, Modifier.align(Alignment.TopCenter))
            }
        } else if (soleOpponentIndex != null) {
            Box(Modifier.fillMaxWidth()) {
                SeatItem(table.seats[soleOpponentIndex], OnlinePartnerAvatar, Modifier.align(Alignment.Center))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Image(
                painterResource(R.drawable.home_table),
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.Center)
                    .requiredWidth(maxWidth * OnlineTableWidthFraction)
                    .aspectRatio(1080f / 316f)
                    .offset(y = -OnlineTableRise)
                    .padding(bottom = 4.dp),
                contentScale = ContentScale.FillWidth,
            )
        }
        SeatItem(table.seats[viewer], OnlineSeatAvatar)
    }
}

// §18.2 (19/11/2026): mesmos tamanhos/deslocamentos de com.gtranca.ui.selection.SeatTable, pelo mesmo estilo.
/** Altura do próprio jogador, embaixo da mesa. */
private val OnlineSeatAvatar = 56.dp

/** Altura do parceiro (duplas) ou do único adversário (individual): maior, à frente dos demais. */
private val OnlinePartnerAvatar = 140.dp

/** Altura dos adversários em duplas: um pouco menor que a do parceiro. */
private val OnlineOpponentAvatar = 104.dp

/** Fração da largura da coluna que a mesa ocupa; pode passar de 100 %. */
private const val OnlineTableWidthFraction = 1.2f

/** Quanto os adversários descem em relação ao parceiro, quase encostando na mesa. */
private val OnlineOpponentDrop = 18.dp

/** Quanto os adversários deslocam para a própria borda (esquerda foge mais à esquerda, direita mais à direita). */
private val OnlineOpponentShift = OnlineOpponentAvatar * 0.4f

/** Quanto a mesa sobe por cima dos perfis: precisa sobrepor pelo menos um pouco. */
private val OnlineTableRise = 14.dp

/** Personagem do app para o robô do servidor (mesmos perfis; Fácil = Iniciante, Médio = Maduro, Difícil = Sênior). */
private fun robotCharacter(profile: BotProfile, level: BotLevel?): BotCharacter = BotCharacter(
    com.gtranca.game.BotProfile.valueOf(profile.name),
    when (level) {
        BotLevel.MEDIO -> com.gtranca.game.BotLevel.MADURO
        BotLevel.DIFICIL -> com.gtranca.game.BotLevel.SENIOR
        else -> com.gtranca.game.BotLevel.INICIANTE
    },
)

/** Nome amigável da mesa (§18.2); mesas antigas sem nome mostram o id. */
/** Texto de um botão com o selo de pendências ao lado; sem nenhuma, sem selo. */
@Composable
private fun LabelWithBadge(text: String, count: Int, tag: String, spoken: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
        if (count > 0) {
            Box(
                Modifier.size(22.dp).background(GColors.Ruby, androidx.compose.foundation.shape.CircleShape).testTag(tag),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    count.coerceAtMost(9).toString(),
                    if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken },
                    color = GColors.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

private fun TableView.displayName(): String = name.ifBlank { id }

@StringRes
private fun OnlineRoomEnd.textRes(): Int = when (this) {
    OnlineRoomEnd.CLOSED -> R.string.online_ended_closed
    OnlineRoomEnd.NOT_FOUND -> R.string.online_ended_not_found
    OnlineRoomEnd.REMOVED -> R.string.online_ended_removed
    OnlineRoomEnd.LEFT -> R.string.online_ended_left
}

// internal (não private): reaproveitado também por OnlineCreateTableScreen.kt (outro arquivo do mesmo módulo, 3.21d).
@StringRes
internal fun BotLevel.textRes(): Int = when (this) {
    BotLevel.FACIL -> R.string.difficulty_facil
    BotLevel.MEDIO -> R.string.difficulty_medio
    BotLevel.DIFICIL -> R.string.difficulty_dificil
}

@StringRes
internal fun TempoDeJogada.textRes(): Int = when (this) {
    TempoDeJogada.INDETERMINADO -> R.string.online_time_indefinite
    TempoDeJogada.UM_MINUTO -> R.string.online_time_1
    TempoDeJogada.CINCO_MINUTOS -> R.string.online_time_5
    TempoDeJogada.QUINZE_MINUTOS -> R.string.online_time_15
}

@StringRes
internal fun Punicao.textRes(): Int = when (this) {
    Punicao.SEM_PUNICAO -> R.string.online_penalty_none
    Punicao.PERDE_APOSTA -> R.string.online_penalty_bet
}

/** Resumo da mesa (opções fixas do servidor, §18.2), igual na lista e na sala. */
@Composable
private fun TableSummary(table: TableView, modifier: Modifier = Modifier) {
    val rules = table.rules
    GSubPanel(modifier.testTag("online-table-summary")) {
        SummaryLines(table)
    }
}

@Composable
private fun SummaryLines(table: TableView) {
    val rules = table.rules
    run {
        val mode = stringResource(if (rules.mode == TableMode.DUPLAS) R.string.mode_duplas_short else R.string.mode_individual)
        Text(stringResource(R.string.online_summary_mode, mode, rules.targetScore), style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne)
        Text(
            if (rules.bet > 0) stringResource(R.string.online_bet_value, rules.bet) else stringResource(R.string.online_bet_none),
            style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne,
        )
        Text(stringResource(R.string.online_summary_time, stringResource(rules.tempoDeJogada.textRes())), style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne)
        Text(stringResource(R.string.online_summary_penalty, stringResource(rules.punicao.textRes())), style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne)
        Text(stringResource(R.string.online_summary_robots, stringResource(rules.robotLevel.textRes())), style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne)
        Text(
            stringResource(if (rules.skillBoostersAllowed) R.string.online_summary_skill_on else R.string.online_summary_skill_off),
            style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne,
        )
    }
}

// ---------- 3.22 Conta online ----------

/** Link discreto **Sair da conta**, com confirmação (3.21 e 3.22, §18.1). */
@Composable
internal fun SignOutLink(enabled: Boolean, onSignOut: () -> Unit, modifier: Modifier = Modifier) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Text(
        stringResource(R.string.online_sign_out),
        modifier
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled) { asking = true }
            .wrapContentHeight()
            .testTag("online-sign-out"),
        style = MaterialTheme.typography.bodyMedium,
        color = GColors.Champagne,
        textDecoration = TextDecoration.Underline,
    )
    if (asking) {
        SignOutDialog(
            onConfirm = {
                asking = false
                onSignOut()
            },
            onDismiss = { asking = false },
        )
    }
}

// ---------- 3.23 Mesa online (a sala) ----------

/** Sala da mesa online (docs/telas.md 3.23): id, posições ao vivo e os botões do anfitrião (§18.2). */
@Composable
fun OnlineRoomScreen(
    viewModel: OnlineRoomViewModel,
    self: Persona,
    onEnded: (OnlineRoomEnd) -> Unit,
    onBack: () -> Unit,
    /** O jogo começou (§18.3): a tela vai à mesa de jogo. */
    onStarted: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    LaunchedEffect(state.ended) { state.ended?.let(onEnded) }
    LaunchedEffect(state.started) { if (state.started) onStarted() }
    val table = state.table
    // §18.14: as outras pessoas da mesa (nunca robôs).
    val others = table?.seats.orEmpty().filter { it.kind == SeatKind.HUMANO && it.guestId != null && it.guestId != state.myId }
    var pickingReport by remember { mutableStateOf(false) }
    TableFrame(
        stringResource(R.string.online_room_title),
        "online-table",
        bottom = {
            when {
                state.started -> BottomButton(stringResource(R.string.back), "online-table-back", GButtonKind.Secondary, onClick = onBack)
                state.isHost -> {
                    BottomButton(stringResource(R.string.online_leave), "online-table-leave", GButtonKind.Secondary, enabled = !state.busy, weight = 0.8f, onClick = viewModel::onLeave)
                        // 3.23: em 2 passos como a Seleção (3.3): com lugar livre, só sorteia os robôs; cheia, inicia.
                    val startLabel = if (state.hasVacant) stringResource(R.string.online_fill_robots) else stringResource(R.string.online_start)
                    BottomButton(startLabel, "online-table-start", GButtonKind.Primary, enabled = state.canStart, weight = 1.2f, onClick = viewModel::onStart)
                }
                else -> {
                    BottomButton(stringResource(R.string.online_leave), "online-table-leave", GButtonKind.Secondary, enabled = !state.busy && table != null, weight = 0.8f, onClick = viewModel::onLeave)
                    // Quem não é o anfitrião espera o início (o botão não faz nada).
                    GButton({}, Modifier.weight(1.2f).heightIn(min = 56.dp).testTag("online-table-waiting"), enabled = false) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = GColors.OnGold, strokeWidth = 2.dp)
                        androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                        FitText(stringResource(R.string.online_waiting_host), MaterialTheme.typography.titleSmall, minFontSp = 10)
                    }
                }
            }
        },
        online = true,
    ) {
        if (state.connectionLost) {
            Text(stringResource(R.string.online_connection_lost), Modifier.fillMaxWidth().testTag("online-connection-lost"), style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne, textAlign = TextAlign.Center)
        }
        if (table == null) {
            Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = GColors.Gold) }
            return@TableFrame
        }
        GPanel(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                FitText(
                    table.displayName(),
                    MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, color = GColors.Gold),
                    Modifier.testTag("online-table-name"),
                )
            }
            Text(
                stringResource(R.string.online_table_id_small, table.id),
                Modifier.align(Alignment.CenterHorizontally).semantics { contentDescription = table.id.toList().joinToString(" ") }.testTag("online-table-id"),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = GColors.Steel,
            )
        }
        if (state.started) {
            GPanel(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.online_started), Modifier.testTag("online-started"), style = MaterialTheme.typography.titleLarge, color = GColors.Gold, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.online_started_hint), style = MaterialTheme.typography.bodyMedium)
            }
        }
        GPanel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.online_seats_title), style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
            OnlineSeatTable(
                table, state.myId, self, photos,
                modifier = Modifier.fillMaxWidth(0.85f).align(Alignment.CenterHorizontally),
                // Antes do jogo: tocar num VAGO troca de lugar; o anfitrião escolhe um lugar e toca em outro para trocar,
                // ou de novo no mesmo para remover (3.23).
                onSeatTap = if (!state.busy && !state.started) viewModel::onSeatTap else null,
                tapsFilled = state.isHost,
                selectedSeat = state.selectedSeat,
            )
            if (state.isHost && state.selectedSeat != null) {
                Text(stringResource(R.string.online_hint_swap), Modifier.fillMaxWidth().testTag("online-table-swap-hint"), style = MaterialTheme.typography.bodySmall, color = GColors.Steel, textAlign = TextAlign.Center)
            }
            if (state.isHost && state.selectedRobot != null) {
                Text(stringResource(R.string.online_hint_robot_picked), Modifier.fillMaxWidth().testTag("online-table-robot-hint"), style = MaterialTheme.typography.bodySmall, color = GColors.Steel, textAlign = TextAlign.Center)
            }
            // 3.23 (pedido 20/12/2026): mantém o sorteio cego (botão acima), mas deixa o anfitrião escolher o
            // personagem para um lugar vago, como a Lista de robôs da Seleção local (3.3).
            if (state.isHost && !state.started) {
                OnlineRobotRow(state.seatedRobots, state.selectedRobot, table.rules.robotLevel, viewModel::onRobotTap)
            }
            if (state.isHost && state.passCandidates.isNotEmpty()) {
                GButton(viewModel::onAskPass, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-table-pass"), kind = GButtonKind.Secondary, enabled = !state.busy) {
                    Text(stringResource(R.string.online_pass_host), style = MaterialTheme.typography.titleSmall)
                }
            }
            // §18.9 (fase 4): com lugar livre e conta por e-mail, qualquer um sentado pode convidar um amigo online agora.
            if (state.canInviteFriend) {
                GButton(viewModel::onInviteTap, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-table-invite"), kind = GButtonKind.Secondary, enabled = !state.busy) {
                    Text(stringResource(R.string.online_table_invite), style = MaterialTheme.typography.titleSmall)
                }
            }
            state.inviteSent?.takeIf { !state.started }?.let {
                Text(
                    stringResource(R.string.online_invite_sent, it),
                    Modifier.fillMaxWidth().testTag("online-invite-sent"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = GColors.Gold,
                    textAlign = TextAlign.Center,
                )
            }
        }
        TableSummary(table)
        state.problem?.let { ProblemText(it, "online-table-error") }
        if (others.isNotEmpty()) {
            GButton(
                { others.singleOrNull()?.let { viewModel.report.open(it.guestId!!, it.name.orEmpty()) } ?: run { pickingReport = true } },
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-table-report"),
                kind = GButtonKind.Text,
            ) { Text(stringResource(R.string.report_from_room), style = MaterialTheme.typography.labelLarge) }
        }
    }
    if (pickingReport) {
        GMessage(
            modifier = Modifier.testTag("report-pick-dialog"),
            title = stringResource(R.string.report_pick_title),
            illustration = MessageIllustration.Question,
            confirmText = stringResource(R.string.cancel),
            onConfirm = { pickingReport = false },
            onDismissRequest = { pickingReport = false },
        ) {
            others.forEach { seat ->
                GButton(
                    { pickingReport = false; viewModel.report.open(seat.guestId!!, seat.name.orEmpty()) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("report-pick-${seat.index}"),
                    kind = GButtonKind.Secondary,
                ) { Text(seat.name.orEmpty(), style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
    ReportDialog(viewModel.report)
    val removing = state.askRemove?.let { table?.seats?.getOrNull(it) }
    if (removing != null) {
        GMessage(
            modifier = Modifier.testTag("online-remove-dialog"),
            title = stringResource(R.string.online_remove_title, removing.name.orEmpty()),
            illustration = MessageIllustration.Exit,
            tone = MessageTone.Danger,
            confirmText = stringResource(R.string.online_seat_remove),
            onConfirm = { viewModel.onRemove(removing.index) },
            confirmTag = "online-seat-remove-${removing.index}",
            dismissText = stringResource(R.string.cancel),
            onDismiss = viewModel::onDismissRemove,
            onDismissRequest = viewModel::onDismissRemove,
        )
    }
    if (state.choosingHost && table != null) {
        GMessage(
            modifier = Modifier.testTag("online-pass-dialog"),
            title = stringResource(R.string.online_pass_title),
            text = stringResource(R.string.online_pass_text),
            illustration = MessageIllustration.Question,
            tone = MessageTone.Info,
            confirmText = stringResource(R.string.cancel),
            onConfirm = viewModel::onDismissPass,
            confirmTag = "online-pass-cancel",
            onDismissRequest = viewModel::onDismissPass,
        ) {
            state.passCandidates.forEach { i ->
                val seat = table.seats[i]
                GButton({ viewModel.onPassTo(i) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-pass-to-$i"), kind = GButtonKind.Secondary) {
                    Text(seat.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    // §18.9 (fase 4): "Convidar amigo" — escolhe o amigo online agora e, com mais de um lugar livre, o lugar.
    val inviteFriends = state.inviteFriends
    if (inviteFriends != null) {
        GMessage(
            modifier = Modifier.testTag("online-invite-dialog"),
            title = stringResource(if (state.inviteTarget == null) R.string.online_invite_friend_title else R.string.online_invite_friend_pick_seat),
            illustration = MessageIllustration.Question,
            tone = MessageTone.Info,
            confirmText = stringResource(R.string.cancel),
            onConfirm = viewModel::onInviteDismiss,
            confirmTag = "online-invite-cancel",
            onDismissRequest = viewModel::onInviteDismiss,
        ) {
            state.inviteError?.let { ProblemText(it, "online-invite-error") }
            when {
                state.inviteTarget == null -> if (inviteFriends.isEmpty()) {
                    Text(stringResource(R.string.online_invite_friend_empty), Modifier.testTag("online-invite-empty"), style = MaterialTheme.typography.bodyMedium)
                } else {
                    inviteFriends.forEach { friend ->
                        GButton(
                            { viewModel.onInviteFriendTap(friend.accountId) },
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-invite-friend-${friend.accountId}"),
                            kind = GButtonKind.Secondary,
                            enabled = !state.inviteBusy,
                        ) {
                            Text(
                                if (friend.playing) stringResource(R.string.online_invite_friend_playing, friend.name) else friend.name,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
                else -> state.vacantSeats.forEach { seat ->
                    GButton(
                        { viewModel.onInviteSeatTap(seat) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-invite-seat-$seat"),
                        kind = GButtonKind.Secondary,
                        enabled = !state.inviteBusy,
                    ) {
                        val (dupla, pos) = duplaPosition(seat)
                        Text(stringResource(R.string.online_dupla_seat, dupla, pos), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            if (state.inviteBusy) {
                Box(Modifier.fillMaxWidth().padding(Spacing.sm), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = GColors.Gold)
                }
            }
        }
    }
}
